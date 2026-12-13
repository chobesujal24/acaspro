#!/usr/bin/env node
/* Verifies the reproducible upstream vendor step:
 *  - every committed upstream file matches UPSTREAM_MANIFEST.sha256
 *  - large engine blobs are either present (--full) or listed in .gitignore
 *  - every static local asset reference resolves (no broken paths)
 *  - every injected JS source parses cleanly
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const projectRoot = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const acasRoot = path.join(projectRoot, 'app/src/main/assets/acas');
const nativeRoot = path.join(projectRoot, 'app/src/main/assets/native');
const requireFull = process.argv.includes('--full');
const errors = [];
let checkedHashes = 0;
let skippedLarge = 0;
let checkedReferences = 0;

const fail = (message) => errors.push(message);
const exists = (file) => fs.existsSync(file);
const sha256 = (file) => crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');

function listFiles(root, extensions) {
    const result = [];
    if(!exists(root)) return result;
    const walk = (dir) => {
        for(const entry of fs.readdirSync(dir, { withFileTypes: true })) {
            const full = path.join(dir, entry.name);
            if(entry.isDirectory()) walk(full);
            else if(!extensions || extensions.some((ext) => full.endsWith(ext))) result.push(full);
        }
    };
    walk(root);
    return result;
}

// ---- manifest / metadata -------------------------------------------------
const manifestPath = path.join(acasRoot, 'UPSTREAM_MANIFEST.sha256');
const metaPath = path.join(acasRoot, 'UPSTREAM_META.json');
if(!exists(manifestPath) || !exists(metaPath)) {
    fail('UPSTREAM_MANIFEST.sha256 / UPSTREAM_META.json missing -- run scripts/sync_upstream_acas.sh');
} else {
    const ignorePath = path.join(acasRoot, '.gitignore');
    const ignored = new Set(
        fs.readFileSync(ignorePath, 'utf8').split('\n')
            .filter((line) => line.startsWith('/'))
            .map((line) => line.slice(1))
    );
    const manifest = new Map();
    let totalBytes = 0;
    for(const line of fs.readFileSync(manifestPath, 'utf8').split('\n')) {
        if(!line || line.startsWith('#')) continue;
        const [sha, size, rel] = line.split('  ', 3);
        if(!sha || !size || !rel) {
            fail(`Malformed manifest line: ${line}`);
            continue;
        }
        const sizeNumber = Number(size);
        totalBytes += sizeNumber;
        manifest.set(rel, { sha, size: sizeNumber });
        const file = path.join(acasRoot, rel);
        if(!exists(file)) {
            if(requireFull || (sizeNumber <= 3_000_000 && !ignored.has(rel))) {
                fail(`Missing upstream asset: ${rel}`);
            } else {
                skippedLarge++;
            }
            continue;
        }
        const actualSize = fs.statSync(file).size;
        if(actualSize !== sizeNumber) fail(`Size mismatch for ${rel}: ${actualSize} != ${sizeNumber}`);
        if(sha256(file) !== sha) fail(`Checksum mismatch for ${rel}`);
        checkedHashes++;
    }
    const meta = JSON.parse(fs.readFileSync(metaPath, 'utf8'));
    if(meta.fileCount !== manifest.size) fail(`UPSTREAM_META.json fileCount ${meta.fileCount} != manifest ${manifest.size}`);
    if(meta.totalBytes !== totalBytes) fail(`UPSTREAM_META.json totalBytes ${meta.totalBytes} != manifest ${totalBytes}`);

    for(const [rel, info] of manifest) {
        if(info.size > 3_000_000 && !ignored.has(rel)) fail(`Large asset not listed in generated .gitignore: ${rel}`);
    }
    for(const rel of ignored) {
        if(!manifest.has(rel)) fail(`Generated .gitignore references unknown asset: ${rel}`);
    }
}

// ---- required injection sources -----------------------------------------
const requiredNative = ['gm_polyfill.js', 'gui_shim.js', 'site_shim.js'];
const requiredUpstream = [
    'acas.user.js',
    'app/index.html',
    'userscript-components/LegacyGM.js',
    'userscript-components/CommLink.js',
    'userscript-components/UniversalBoardDrawer.js',
    'userscript-components/DynamicSettings.js',
    'userscript-components/AutomaticMove.js',
    'userscript-components/BoardChangeParser.js'
];
for(const file of requiredNative) {
    if(!exists(path.join(nativeRoot, file))) fail(`Missing native injection source: native/${file}`);
}
for(const file of requiredUpstream) {
    if(!exists(path.join(acasRoot, file))) fail(`Missing vendored upstream source: ${file}`);
}

// ---- JS syntax -----------------------------------------------------------
const jsSources = [
    ...listFiles(nativeRoot, ['.js']),
    ...listFiles(path.join(acasRoot, 'userscript-components'), ['.js']),
    path.join(acasRoot, 'acas.user.js')
];
for(const file of jsSources) {
    if(!exists(file)) continue;
    try {
        new vm.Script(fs.readFileSync(file, 'utf8'), { filename: file });
    } catch(error) {
        fail(`JavaScript syntax error in ${path.relative(projectRoot, file)}: ${error.message}`);
    }
}

// ---- static local references --------------------------------------------
function localRef(raw) {
    const ref = raw.trim().replace(/^['"]|['"]$/g, '');
    if(!ref || ref.startsWith('#') || ref.startsWith('//')) return null;
    // Skip any URI scheme (http, data, monero, chrome, mailto, ...).
    const colon = ref.indexOf(':');
    const slash = ref.indexOf('/');
    if(colon !== -1 && (slash === -1 || colon < slash)) return null;
    // Upstream GitHub Pages prefix, irrelevant inside the loopback origin.
    if(ref.startsWith('/A.C.A.S/')) return null;
    return ref;
}

/** Upstream piece-theme CSS has a few case mismatches that GitHub Pages tolerates. */
function resolveCaseInsensitive(file) {
    if(exists(file)) return file;
    const dir = path.dirname(file);
    if(!exists(dir)) return file;
    const wanted = path.basename(file).toLowerCase();
    const match = fs.readdirSync(dir).find((name) => name.toLowerCase() === wanted);
    return match ? path.join(dir, match) : file;
}

function checkReference(fromFile, rawRef) {
    const ref = localRef(rawRef);
    if(!ref) return;
    const clean = ref.split('?')[0].split('#')[0];
    const resolved = resolveCaseInsensitive(clean.startsWith('/')
        ? path.join(acasRoot, clean.slice(1))
        : path.resolve(path.dirname(fromFile), clean));
    checkedReferences++;
    if(!exists(resolved)) {
        fail(`Broken asset path in ${path.relative(projectRoot, fromFile)} -> ${rawRef}`);
    }
}

// Only the runtime GUI entry graph is checked; upstream marketing/blog pages
// and tools/*/experiments reference files that are intentionally not shipped.
const htmlFiles = [
    ...listFiles(path.join(acasRoot, 'app'), ['.html']),
    path.join(acasRoot, 'index.html')
];
for(const file of htmlFiles) {
    const content = fs.readFileSync(file, 'utf8');
    for(const match of content.matchAll(/(?:src|href)\s*=\s*["']([^"']+)["']/gi)) {
        checkReference(file, match[1]);
    }
}
const cssFiles = [
    ...listFiles(path.join(acasRoot, 'app'), ['.css']),
    ...listFiles(path.join(acasRoot, 'assets/css'), ['.css'])
];
for(const file of cssFiles) {
    const content = fs.readFileSync(file, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '');
    for(const match of content.matchAll(/url\(\s*['"]?([^'")]+)['"]?\s*\)/gi)) {
        checkReference(file, match[1]);
    }
}
const jsScanRoots = [
    path.join(acasRoot, 'app/assets/js'),
    path.join(acasRoot, 'assets/js'),
    path.join(acasRoot, 'tools/eloeye'),
    path.join(acasRoot, 'userscript-components')
];
const importPattern = /(?:from\s*|import\s*\(?\s*|new URL\(\s*)["'](\.{1,2}\/[^"']+)["']/g;
for(const root of jsScanRoots) {
    for(const file of listFiles(root, ['.js', '.mjs'])) {
        const content = fs.readFileSync(file, 'utf8')
            .replace(/\/\*[\s\S]*?\*\//g, '')
            .replace(/^\s*\/\/.*$/gm, '');
        for(const match of content.matchAll(importPattern)) checkReference(file, match[1]);
    }
}

// ---- report --------------------------------------------------------------
if(errors.length) {
    console.error(`Asset verification FAILED (${errors.length} problems):`);
    for(const error of errors.slice(0, 60)) console.error('  - ' + error);
    if(errors.length > 60) console.error(`  ... and ${errors.length - 60} more`);
    process.exit(1);
}
console.log(
    `Asset verification OK: ${checkedHashes} hashes, ${checkedReferences} static references, ` +
    `${jsSources.length} JS sources parsed, ${skippedLarge} large engine blobs ${requireFull ? 'present' : 'deferred to sync'}`
);
