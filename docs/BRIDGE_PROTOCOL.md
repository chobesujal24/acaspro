# Native `GM_*` / CommLink bridge protocol

Both WebViews receive the same `AcasNative` `@JavascriptInterface` object at
document-start. Kotlin owns the value store (SharedPreferences + in-memory
cache) and the listener registry; JavaScript owns the callbacks. This is the
desktop Tampermonkey model: a write in one tab is visible everywhere and wakes
listeners in the *other* tabs synchronously.

## JS -> Kotlin (`AcasNative`)

| Method | Returns | Notes |
| --- | --- | --- |
| `getValue(key)` | JSON text or `null` | `null` means the key is absent. |
| `setValue(key, valueJson)` | `void` | `valueJson` is `JSON.stringify(value)` or the literal `__ACAS_PURE_UNDEFINED__`. |
| `deleteValue(key)` | `void` | No-op when the key is absent. |
| `listValues()` | JSON array of keys | Sorted. |
| `addValueChangeListener(listenerId, key)` | `void` | `listenerId` is generated in JS and unique per document. |
| `removeValueChangeListener(listenerId)` | `boolean` | Only the owning WebView may remove it. |
| `resetListeners()` | `void` | Called at document-start; drops callbacks from the previous document. |
| `unsafeWindow()` | `"window"` | Confirms injection into the page world. |
| `openInTab(url)` / `setClipboard(text)` / `notify(message)` | `void` | Tampermonkey compatibility grants. |

`assets/native/gm_polyfill.js` turns these into `GM_getValue`, `GM_setValue`,
`GM_deleteValue`, `GM_listValues`, `GM_addValueChangeListener`,
`GM_removeValueChangeListener`, `GM_openInTab`, `GM_setClipboard`,
`GM_notification`, `GM_registerMenuCommand`, `unsafeWindow`, `GM.*`,
`GM_info` and `window.USERSCRIPT`.

## Kotlin -> JS (immediate relay)

On a write, Kotlin finds every listener whose `key` matches and whose
`webViewId` differs from the writer, then hands this script to that WebView's
dispatcher (posted to the main looper and run with `evaluateJavascript`):

```js
window.__acasGmDispatch && window.__acasGmDispatch("<payload JSON>");
```

The payload is a JSON object encoded as a JS string literal:

```json
{
  "listenerId": "acas-…",
  "key": "commlink-bell",
  "oldValue": null,
  "newValue": "{\"t\":1730000000000,\"r\":0.42}",
  "remote": true
}
```

`oldValue` / `newValue` are either `null` (deleted) or a JSON *string*
containing the stored JSON text. `__acasGmDispatch` parses the payload, decodes
both values and calls the JS callback as
`callback(key, oldValue, newValue, remote)`.

## Why this matters for A.C.A.S

`userscript-components/CommLink.js` stores each command in
`commlink-packet-<id>` and rings a shared `commlink-bell` key. The upstream
GUI (WebView A) and the userscript on Chess.com/Lichess (WebView B) both poll
their store, but the bell lets the receiver wake **in the same call** as the
write. No `setInterval` delay is added by the native port.

Both the Kotlin unit tests (`GmCommLinkRelayTest`) and the Node integration
tests (`js-bridge-tests/`) assert this exact script shape.

## Backend-tab compatibility shim

`acas.user.js` assumes the GUI lives at `acaschess.com` (or `localhost` without
a port) and calls `GM_openInTab(getCurrentBackendURL())` when it cannot ping the
backend. `site_shim.js` receives `__ACAS_PURE_BACKEND_URL__` (the loopback URL
of WebView A) from `AcasScriptProvider.buildSiteScript()` and:

* keeps the `currentBackendURL` GM key pointing at the in-app GUI;
* rewrites upstream `acaschess.com` / `localhost` backend URLs passed to
  `GM_openInTab`;
* `AcasRuntime` turns that call into a `controlPanelRequest`, and Compose
  reveals the already-mounted WebView A instead of launching a browser.

`gui_shim.js` also sets `window.coi.shouldRegister = () => false` before the
upstream `coi-serviceworker.js` runs: the loopback server already provides the
exact COOP/COEP headers, so no service worker reload is needed.
