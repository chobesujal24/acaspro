# Third-party notices

**A.C.A.S Pure** is a native Android port of
[Psyyke/A.C.A.S](https://github.com/Psyyke/A.C.A.S) by HKR and contributors.

* Vendored commit: `a645854815f07e8fe7f31243916b3415f7bf48fa`
* Upstream license: **GNU General Public License v3.0 or later** (GPL-3.0-or-later)
* Upstream license text: [`LICENSE`](LICENSE) and `app/src/main/assets/acas/LICENSE`
* The complete upstream web app, GUI, `acas.user.js`, `userscript-components/*`
  and every WASM engine it ships (Stockfish 8/11/17/18/19, Lc0, Maia 2/3,
  Fairy-Stockfish, Lozza, Rodent V, Fusion, Pena, Zerofish, lila-stockfish,
  ONNX runtime, neural weights, opening books, fonts and icons) are copied
  **unmodified** by [`scripts/sync_upstream_acas.sh`](scripts/sync_upstream_acas.sh).
* `UPSTREAM_MANIFEST.sha256` records the SHA-256 and byte size of every file in
  the pinned upstream tree. Large engine blobs are fetched from the pinned
  commit at build time instead of being stored in Git; the APK still bundles
  all of them.
* Two minified upstream Pena vendor workers
  (`app/assets/engines/pena-v2/vendor/recognition-worker.js` and
  `.../zonos3/worker.js`) contain 32-character hash literals from the bundled
  `transformers.js`. GitHub secret scanning mistakes one of those hashes for a
  Mistral API key, so those two files are also restored by the sync step at
  build time rather than stored in Git. Their bytes in the APK are still exactly
  the upstream bytes, verified by the manifest.

This repository's native Kotlin/Compose code and JS shims are also released
under GPL-3.0-or-later to remain compatible with the upstream project.

## Libraries included by upstream A.C.A.S

The following list is taken from the upstream README and is preserved here for
attribution. Each project's own license applies to its files inside
`app/src/main/assets/acas/`.

| Library | License |
| --- | --- |
| Fairy Stockfish WASM | GPL-3.0 |
| Stockfish WASM (nmrugg/stockfish.js) | GPL-3.0 |
| lila-stockfish-web | GPL-3.0 |
| ZeroFish (Lc0 + Stockfish WASM port) | GPL-3.0 |
| Lc0 | GPL-3.0-or-later |
| Maia-Chess / Maia 3 | GPL-3.0 |
| Maia-Platform-Frontend (Maia 2) | MIT |
| Rodent V | GPL-3.0 |
| Fusion | GPL-3.0 |
| Lozza | MIT |
| Pena | GPL-3.0 |
| llama.cpp / Wllama / Whisper / ZONOS3-Mini | MIT |
| ONNX Runtime Web | MIT |
| coi-serviceworker | MIT |
| ChessgroundX | GPL-3.0 |
| FileSaver.js | MIT |
| lottie-web (bodymovin) | MIT |
| chess.js | BSD-2-Clause |
| Klaro! | BSD-3-Clause |
| SnapDOM | MIT |
| UniversalBoardDrawer | GPL-3.0 |
| CommLink | GPL-3.0 |
| Bootstrap Icons | MIT |
| Mona Sans, Rubik, IBM Plex Sans | SIL Open Font License |
| ws, electron-store, uiohook-napi, Electron | MIT / LGPL-3.0 |

A.C.A.S is a learning tool. Using it in rated online play may violate the
rules of Chess.com, Lichess or a tournament; the upstream warning applies
unchanged.
