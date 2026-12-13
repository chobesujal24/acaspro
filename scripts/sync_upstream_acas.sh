#!/usr/bin/env bash
# Reproducible vendor step for the upstream Psyyke/A.C.A.S web app, userscript,
# userscript components and WASM engines.
#
# The upstream repository is ~900 MB of assets. Small source files are committed
# to this repository; the large engine blobs are fetched from this exact pinned
# commit at build time (GitHub Actions runs this script before Gradle). The
# generated UPSTREAM_MANIFEST.sha256 always describes the FULL upstream tree,
# so a local checkout and CI produce byte-identical APK assets.
#
# Usage:
#   ./scripts/sync_upstream_acas.sh                     # full sync (download + verify)
#   ./scripts/sync_upstream_acas.sh --max-asset-bytes 3000000
#   ./scripts/sync_upstream_acas.sh --source /path/to/A.C.A.S
#   ./scripts/sync_upstream_acas.sh --check --full
#
# Environment:
#   ACAS_UPSTREAM_CACHE   directory for the downloaded tarball (default .cache/acas-upstream)
#   ACAS_MAX_ASSET_BYTES  skip copying files larger than this (0 = copy everything)
#
# Requirements: bash, curl, tar, python3, sha256sum.

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="$ROOT/app/src/main/assets/acas"
CACHE_DIR="${ACAS_UPSTREAM_CACHE:-$ROOT/.cache/acas-upstream}"
UPSTREAM_REPO="Psyyke/A.C.A.S"
UPSTREAM_COMMIT="a645854815f07e8fe7f31243916b3415f7bf48fa"
TARBALL_SHA256="ba24f9d4ca9b661b0b3fe588a4d079101177851d4929ce896d2b9eced93203c9"
TARBALL_URL="https://codeload.github.com/${UPSTREAM_REPO}/tar.gz/${UPSTREAM_COMMIT}"
MAX_BYTES="${ACAS_MAX_ASSET_BYTES:-0}"
SOURCE_DIR=""
CHECK_ONLY=0
REQUIRE_FULL=0

usage() {
    sed -n '2,25p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --source) SOURCE_DIR="$2"; shift 2 ;;
        --max-asset-bytes) MAX_BYTES="$2"; shift 2 ;;
        --check) CHECK_ONLY=1; shift ;;
        --full) REQUIRE_FULL=1; shift ;;
        --cache-dir) CACHE_DIR="$2"; shift 2 ;;
        -h|--help) usage; exit 0 ;;
        *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
    esac
done

command -v python3 >/dev/null || { echo "python3 is required" >&2; exit 1; }

if [[ -z "$SOURCE_DIR" ]]; then
    mkdir -p "$CACHE_DIR"
    TARBALL="$CACHE_DIR/${UPSTREAM_COMMIT}.tar.gz"
    if [[ ! -f "$TARBALL" ]]; then
        echo "Downloading ${UPSTREAM_REPO}@${UPSTREAM_COMMIT} ..." >&2
        curl --fail --location --silent --show-error --retry 3 \
            --max-time 900 "$TARBALL_URL" -o "$TARBALL.partial"
        mv "$TARBALL.partial" "$TARBALL"
    fi
    echo "Verifying tarball checksum ..." >&2
    echo "${TARBALL_SHA256}  ${TARBALL}" | sha256sum --check --status || {
        echo "Checksum mismatch for $TARBALL (expected $TARBALL_SHA256)" >&2
        exit 1
    }
    SOURCE_DIR="$CACHE_DIR/src"
    rm -rf "$SOURCE_DIR"
    mkdir -p "$SOURCE_DIR"
    tar --extract --gzip --file "$TARBALL" --strip-components=1 -C "$SOURCE_DIR"
fi

[[ -f "$SOURCE_DIR/acas.user.js" && -f "$SOURCE_DIR/app/index.html" ]] || {
    echo "--source does not look like an A.C.A.S checkout: $SOURCE_DIR" >&2
    exit 1
}

mkdir -p "$DEST"
python3 - "$SOURCE_DIR" "$DEST" "$MAX_BYTES" "$CHECK_ONLY" "$REQUIRE_FULL" "$UPSTREAM_COMMIT" <<'PY'
import hashlib
import json
import os
import shutil
import sys

source, dest, max_bytes, check_only, require_full, commit = sys.argv[1:]
max_bytes = int(max_bytes)
check_only = check_only == "1"
require_full = require_full == "1"
LARGE_ASSET_THRESHOLD = 3_000_000

# Repository metadata and non-web tooling are not needed inside the APK.
EXCLUDED_PREFIXES = (
    ".git/", ".github/", "tests/", "appServer/",
)
EXCLUDED_FILES = {
    ".gitignore", ".nojekyll", "CNAME", "ads.txt",
}

# Two minified upstream vendor workers bundle 32-character hash literals from
# transformers.js that GitHub's secret scanner mistakes for a Mistral API key.
# They are still copied into the APK by this sync step, but are fetched at build
# time rather than stored in Git (see THIRD_PARTY_NOTICES.md).
SECURITY_IGNORED = {
    "app/assets/engines/pena-v2/vendor/recognition-worker.js",
    "app/assets/engines/pena-v2/vendor/zonos3/worker.js",
}


def digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


entries = []
for base, dirs, files in os.walk(source):
    dirs[:] = sorted(d for d in dirs if not d.startswith("."))
    for name in sorted(files):
        if name.startswith(".") and name != ".htaccess":
            continue
        abs_path = os.path.join(base, name)
        rel = os.path.relpath(abs_path, source).replace(os.sep, "/")
        if rel.startswith(EXCLUDED_PREFIXES) or rel in EXCLUDED_FILES:
            continue
        if "/.git/" in "/" + rel or rel.endswith(".gitignore"):
            continue
        if os.path.islink(abs_path):
            continue
        size = os.path.getsize(abs_path)
        entries.append((rel, abs_path, size))

entries.sort(key=lambda e: e[0])
if not entries:
    raise SystemExit("No upstream files found")

manifest_path = os.path.join(dest, "UPSTREAM_MANIFEST.sha256")
meta_path = os.path.join(dest, "UPSTREAM_META.json")
ignore_path = os.path.join(dest, ".gitignore")

if check_only:
    ignored = set()
    with open(ignore_path, encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if line.startswith("/"):
                ignored.add(line[1:])
    expected = {}
    with open(manifest_path, encoding="utf-8") as fh:
        for line in fh:
            line = line.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            sha, size, rel = line.split("  ", 2)
            expected[rel] = (sha, int(size))
    missing = []
    mismatched = []
    for rel, (sha, size) in expected.items():
        path = os.path.join(dest, rel)
        if not os.path.isfile(path):
            if require_full or (size <= LARGE_ASSET_THRESHOLD and rel not in ignored):
                missing.append(rel)
            continue
        actual_size = os.path.getsize(path)
        actual_sha = digest(path)
        if actual_size != size or actual_sha != sha:
            mismatched.append(rel)
    if missing or mismatched:
        print(f"missing={len(missing)} mismatched={len(mismatched)}", file=sys.stderr)
        for rel in missing[:20]:
            print(f"  missing: {rel}", file=sys.stderr)
        for rel in mismatched[:20]:
            print(f"  mismatched: {rel}", file=sys.stderr)
        raise SystemExit(1)
    print(f"verified {len(expected)} upstream files against {manifest_path}")
    raise SystemExit(0)

# Full manifest (includes large engine blobs fetched at build time).
with open(manifest_path, "w", encoding="utf-8", newline="\n") as fh:
    fh.write("# sha256  size-bytes  path (generated by scripts/sync_upstream_acas.sh)\n")
    for rel, abs_path, size in entries:
        fh.write(f"{digest(abs_path)}  {size}  {rel}\n")

large = [rel for rel, _, size in entries if size > LARGE_ASSET_THRESHOLD]
with open(ignore_path, "w", encoding="utf-8", newline="\n") as fh:
    fh.write("# Generated by scripts/sync_upstream_acas.sh -- DO NOT EDIT BY HAND.\n")
    fh.write("# Large upstream engine/network blobs are downloaded from the pinned commit\n")
    fh.write("# during the reproducible sync step instead of being stored in Git.\n")
    for rel in large:
        fh.write("/" + rel + "\n")
    fh.write("# Minified vendor workers containing hash-like literals that GitHub secret\n")
    fh.write("# scanning mistakes for API keys; also restored by the sync step.\n")
    for rel in sorted(SECURITY_IGNORED):
        fh.write("/" + rel + "\n")

meta = {
    "repository": "https://github.com/Psyyke/A.C.A.S",
    "commit": commit,
    "tarball": "https://codeload.github.com/Psyyke/A.C.A.S/tar.gz/" + commit,
    "tarballSha256": "ba24f9d4ca9b661b0b3fe588a4d079101177851d4929ce896d2b9eced93203c9",
    "license": "GPL-3.0-or-later",
    "fileCount": len(entries),
    "totalBytes": sum(size for _, _, size in entries),
    "largeAssetThresholdBytes": LARGE_ASSET_THRESHOLD,
    "largeAssetCount": len(large),
    "securityIgnoredCount": len(SECURITY_IGNORED),
}
with open(meta_path, "w", encoding="utf-8", newline="\n") as fh:
    json.dump(meta, fh, indent=2, sort_keys=True)
    fh.write("\n")

if max_bytes == 0:
    copied = 0
    for rel, abs_path, _ in entries:
        target = os.path.join(dest, rel)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        shutil.copyfile(abs_path, target)
        copied += 1
    print(f"synced {copied} upstream files ({meta['totalBytes'] / 1e6:.1f} MB) into {dest}")
else:
    copied = 0
    skipped = 0
    for rel, abs_path, size in entries:
        if size > max_bytes:
            skipped += 1
            continue
        target = os.path.join(dest, rel)
        os.makedirs(os.path.dirname(target), exist_ok=True)
        shutil.copyfile(abs_path, target)
        copied += 1
    print(f"synced {copied} upstream files into {dest} (skipped {skipped} larger than {max_bytes} bytes)")
PY

if [[ "$CHECK_ONLY" -eq 0 ]]; then
    echo "Upstream assets ready: $DEST" >&2
fi
