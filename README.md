# A.C.A.S Pure

A clean, pure-native Android port of [Psyyke/A.C.A.S](https://github.com/Psyyke/A.C.A.S).
The upstream A.C.A.S GUI, userscript and **all** of its WebAssembly engines run
inside the app, and Chess.com / Lichess are built in. No external browser,
Tampermonkey extension, GreasyFork `@require` downloads or local desktop server
are needed.

> A.C.A.S is a real-time learning tool. Using it in rated games may break the
> rules of the chess site or tournament. Use it fairly.

## Architecture

```
┌────────────────────────────── A.C.A.S Pure ──────────────────────────────┐
│ Jetpack Compose (Material 3, dark/light)                                 │
│  slim bar: Chess.com · Lichess · A.C.A.S · Reload · Hide/Show Arrows      │
│                                                                          │
│  ┌──────────────────────────┐        ┌──────────────────────────────┐  │
│  │ WebView A (always mounted)│        │ WebView B (always mounted)    │  │
│  │ upstream A.C.A.S GUI      │        │ Chess.com / Lichess           │  │
│  │ engines stay hot          │        │ GM_* polyfill + acas.user.js  │  │
│  │ http://127.0.0.1:<port>  │        │ + UniversalBoardDrawer/CommLink│ │
│  └────────────┬─────────────┘        └──────────────┬───────────────┘  │
│               │  AcasNative @JavascriptInterface      │                  │
│               └───────────────┬───────────────────────┘                  │
│                               ▼                                          │
│              GmCommLinkRelay (thread-safe, in-memory +                    │
│              SharedPreferences). Writes instantly dispatch                │
│              GM_addValueChangeListener callbacks to the other WebView.    │
│                               ▲                                          │
│                               │ assets/acas/**                           │
│              AcasAssetServer: loopback HTTP/1.1, COOP same-origin,        │
│              COEP require-corp, CORP same-origin, application/wasm        │
└──────────────────────────────────────────────────────────────────────────┘
```

* **Upstream vendoring** — `scripts/sync_upstream_acas.sh` downloads the pinned
  upstream commit from `codeload.github.com`, verifies the tarball SHA-256 and
  copies the full web root (GUI, userscript, `userscript-components/`, assets,
  WASM engines and neural weights) into `app/src/main/assets/acas/`.
  `UPSTREAM_MANIFEST.sha256` + `UPSTREAM_META.json` make the result reproducible.
  Small files are committed; the 40 largest engine blobs (plus two minified
  vendor workers containing hash-like literals that trigger secret-scanning
  false positives) are fetched at build time. GitHub Actions runs the sync
  before Gradle, so the APK still ships
  Stockfish, Maia, Lc0, Fairy-Stockfish, Lozza, Rodent V, Fusion, Pena and
  Zerofish. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
* **Cross-origin isolation** — the in-app loopback server sets
  `Cross-Origin-Opener-Policy: same-origin`,
  `Cross-Origin-Embedder-Policy: require-corp` and
  `Cross-Origin-Resource-Policy: same-origin` on *every* response. WebView A is
  therefore `crossOriginIsolated`, so `SharedArrayBuffer` and multi-threaded
  WASM engines work natively. `.wasm` is served as `application/wasm`, `.js` /
  `.mjs` as `application/javascript`; unknown-length assets use chunked
  transfer encoding.
* **Tampermonkey replacement** — `AcasGmStorageBridge.kt` +
  `assets/native/gm_polyfill.js` provide the full `GM_*` / `GM.*` surface and
  `unsafeWindow` to both WebViews. The Kotlin relay owns the listener registry;
  a `GM_setValue` / `GM_deleteValue` in either WebView synchronously wakes the
  matching `GM_addValueChangeListener` callbacks in the other one. Upstream
  CommLink's `commlink-bell` therefore has zero polling lag. Protocol details:
  [docs/BRIDGE_PROTOCOL.md](docs/BRIDGE_PROTOCOL.md).
* **Built-in chess sites** — WebView B is scoped to `chess.com`,
  `www.chess.com`, `lichess.org` and `www.lichess.org`. The GM polyfill, the
  real upstream `acas.user.js` and its `userscript-components/*` dependencies
  are injected at document-start via `WebViewCompat.addDocumentStartJavaScript`
  (with an `onPageStarted` fallback). Cookies persist through `CookieManager`;
  OAuth / sign-in `window.open` popups are hosted in an in-app dialog. The site
  shim keeps upstream "open backend tab" calls inside the app: they simply
  reveal the always-mounted Control Panel, never an external browser.
* **Lifecycle** — both WebViews live in one Compose `Box`; switching views only
  toggles `View.VISIBLE` / `View.GONE`, so loaded engines are never destroyed.
  `android:configChanges` prevents Activity recreation on rotation.

## Build

Prerequisites: JDK 17, Android SDK 35 (platform + build-tools), Node.js 20+.

```bash
# 1. Reproducibly vendor upstream (full sync downloads ~900 MB of engines)
./scripts/sync_upstream_acas.sh

# 2. Verify assets, JS bridge and Kotlin unit tests
node scripts/verify_assets.mjs --full
npm test
./gradlew testDebugUnitTest

# 3. Build APKs
./gradlew assembleDebug assembleRelease
# app/build/outputs/apk/debug/app-debug.apk
# app/build/outputs/apk/release/app-release.apk
```

For a slim local checkout, `ACAS_MAX_ASSET_BYTES=3000000 ./scripts/sync_upstream_acas.sh`
skips the large blobs (CI always performs the full sync). Run
`node scripts/verify_assets.mjs` without `--full` in that case.

`assembleRelease` is signed with the debug key by default so CI artifacts are
installable. Set `ACAS_RELEASE_KEYSTORE`, `ACAS_RELEASE_STORE_PASSWORD`,
`ACAS_RELEASE_KEY_ALIAS` and `ACAS_RELEASE_KEY_PASSWORD` to sign with an upload
key.

## CI / CD

`.github/workflows/build.yml` runs on every push to `main`, every pull request
and every `v*` tag:

* Kotlin unit tests (`testDebugUnitTest`) and Node.js bridge/asset tests
  (`npm test`, `verify_assets.mjs --full`)
* `assembleDebug` + `assembleRelease`, uploaded as workflow artifacts
* a GitHub Release with both APKs is published automatically for `v*` tags

## Tests

| Suite | What it proves |
| --- | --- |
| `GmCommLinkRelayTest` | Shared GM storage, immediate cross-WebView listener relay, no self-notify, removal/reload cleanup, thread safety |
| `AcasAssetServerTest` | COOP/COEP/CORP on all responses, `.wasm`/`.js` MIME types, chunked fallback, HEAD, 404, path traversal and Host rejection |
| `SiteScopeTest` / `AcasScriptProviderTest` | Injection restricted to Chess.com + Lichess, lookalike domains rejected, upstream userscript component ordering |
| `js-bridge-tests/gm_storage.test.mjs` | Two simulated WebViews exchange GM values with zero polling |
| `js-bridge-tests/commlink_e2e.test.mjs` | Real upstream `CommLink.js` sends a packet and awaits a reply across the native polyfill |
| `js-bridge-tests/site_shim.test.mjs` | Overlay tagging / Hide-Show Arrows and in-app backend-tab redirection |
| `scripts/verify_assets.mjs` | Upstream checksums, generated ignore list, static asset references, JS syntax |

## License

GPL-3.0-or-later, matching upstream. See [LICENSE](LICENSE) and
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
