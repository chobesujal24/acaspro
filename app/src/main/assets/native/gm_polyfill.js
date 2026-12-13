/* A.C.A.S Pure -- native Tampermonkey GM_* polyfill.
 *
 * Injected at document-start into BOTH WebViews. All values live in the Kotlin
 * GmCommLinkRelay (SharedPreferences + in-memory cache); the Kotlin side owns
 * the listener registry and pushes changes into the *other* WebView without
 * polling. See docs/BRIDGE_PROTOCOL.md for the JSON wire format.
 *
 * Upstream files are never modified: this file plus the vendored
 * userscript-components/*.js reproduce the Tampermonkey @require environment.
 */
(function () {
    'use strict';

    var NATIVE = globalThis.AcasNative;
    if(!NATIVE || typeof NATIVE.getValue !== 'function') {
        if(typeof console !== 'undefined') console.error('[A.C.A.S Pure] AcasNative bridge is unavailable');
        return;
    }

    var UNDEFINED_SENTINEL = '__ACAS_PURE_UNDEFINED__';
    var listeners = new Map();
    var nextListenerId = 1;
    var pageWindow = (typeof window !== 'undefined') ? window : globalThis;
    // Listener ids must be unique across WebViews, not just within a document.
    var sessionToken = (function() {
        try {
            var bytes = new Uint8Array(8);
            (globalThis.crypto || {}).getRandomValues(bytes);
            return Array.from(bytes, function(byte) { return byte.toString(16).padStart(2, '0'); }).join('');
        } catch(error) {
            return Math.random().toString(36).slice(2) + Math.random().toString(36).slice(2);
        }
    })();

    // A new document means a new JS context. Drop listeners registered by the
    // previous document before anything in this document registers new ones.
    if(typeof NATIVE.resetListeners === 'function') NATIVE.resetListeners();

    // `unsafeWindow` is the page window in a document-start script. The Kotlin
    // bridge confirms that the injection runs in the page world (not an
    // isolated world) through unsafeWindow().
    var unsafeWindowSource = (typeof NATIVE.unsafeWindow === 'function') ? NATIVE.unsafeWindow() : 'window';
    globalThis.unsafeWindow = pageWindow;
    globalThis.__ACAS_PURE_UNSAFE_WINDOW_SOURCE__ = unsafeWindowSource;

    function encode(value) {
        if(value === undefined) return UNDEFINED_SENTINEL;
        try {
            return JSON.stringify(value);
        } catch(error) {
            throw new Error('[A.C.A.S Pure] GM values must be JSON serializable: ' + error.message);
        }
    }

    function decode(raw) {
        if(raw === null || raw === undefined || raw === UNDEFINED_SENTINEL) return undefined;
        return JSON.parse(raw);
    }

    function getValue(key, defaultValue) {
        var raw = NATIVE.getValue(String(key));
        if(raw === null || raw === undefined) return defaultValue;
        var value = decode(raw);
        return value === undefined ? defaultValue : value;
    }

    function setValue(key, value) {
        NATIVE.setValue(String(key), encode(value));
        return undefined;
    }

    function deleteValue(key) {
        NATIVE.deleteValue(String(key));
        return undefined;
    }

    function listValues() {
        try {
            return JSON.parse(NATIVE.listValues() || '[]');
        } catch(error) {
            console.warn('[A.C.A.S Pure] Invalid GM value list', error);
            return [];
        }
    }

    function addValueChangeListener(key, callback) {
        if(typeof callback !== 'function') return null;
        var id = 'acas-' + sessionToken + '-' + (nextListenerId++);
        listeners.set(id, { key: String(key), callback: callback });
        NATIVE.addValueChangeListener(id, String(key));
        return id;
    }

    function removeValueChangeListener(id) {
        if(!listeners.has(String(id))) return false;
        listeners.delete(String(id));
        NATIVE.removeValueChangeListener(String(id));
        return true;
    }

    // Called by Kotlin: window.__acasGmDispatch('<json payload>')
    globalThis.__acasGmDispatch = function(payloadJson) {
        var payload;
        try { payload = JSON.parse(payloadJson); } catch(error) { return; }
        var listener = listeners.get(payload.listenerId);
        if(!listener) return;
        try {
            listener.callback(payload.key, decode(payload.oldValue), decode(payload.newValue), payload.remote === true);
        } catch(error) {
            console.warn('[A.C.A.S Pure] GM listener threw', error);
        }
    };

    function openInTab(url, options) {
        if(typeof NATIVE.openInTab === 'function') NATIVE.openInTab(String(url));
        return { closed: false, close: function() {}, onclose: null, options: options || false };
    }

    function setClipboard(text) {
        if(typeof NATIVE.setClipboard === 'function') NATIVE.setClipboard(String(text));
    }

    function notify(text) {
        if(typeof NATIVE.notify !== 'function') return;
        var message = (text && typeof text === 'object') ? (text.text || text.title || '') : String(text);
        NATIVE.notify(message);
    }

    function registerMenuCommand() {
        return 'acas-menu-' + (nextListenerId++);
    }

    var GM_INFO = Object.freeze({
        scriptHandler: 'Tampermonkey (A.C.A.S Pure native bridge)',
        version: '5.0.0',
        platform: Object.freeze({ platform: 'Android WebView', arch: 'wasm' }),
        script: Object.freeze({
            name: 'A.C.A.S (Advanced Chess Assistance System)',
            namespace: 'HKR',
            author: 'HKR',
            version: '2.6.1',
            license: 'GPL-3.0',
            grant: Object.freeze([
                'GM_getValue', 'GM_setValue', 'GM_deleteValue', 'GM_listValues',
                'GM_addValueChangeListener', 'GM_removeValueChangeListener',
                'GM_openInTab', 'GM_registerMenuCommand', 'GM_setClipboard',
                'GM_notification', 'unsafeWindow', 'GM.getValue', 'GM.setValue',
                'GM.deleteValue', 'GM.listValues', 'GM.addValueChangeListener', 'GM.openInTab'
            ])
        })
    });

    var GM_OBJECT = {
        info: GM_INFO,
        getValue: function(key, defaultValue) { return Promise.resolve(getValue(key, defaultValue)); },
        setValue: function(key, value) { return Promise.resolve(setValue(key, value)); },
        deleteValue: function(key) { return Promise.resolve(deleteValue(key)); },
        listValues: function() { return Promise.resolve(listValues()); },
        addValueChangeListener: function(key, callback) { return Promise.resolve(addValueChangeListener(key, callback)); },
        removeValueChangeListener: function(id) { return Promise.resolve(removeValueChangeListener(id)); },
        openInTab: openInTab,
        setClipboard: function(text) { setClipboard(text); return Promise.resolve(); },
        notification: function(text) { notify(text); return Promise.resolve(); },
        registerMenuCommand: registerMenuCommand
    };

    // Legacy globals required by upstream CommLink.js / acas.user.js.
    globalThis.GM_getValue = getValue;
    globalThis.GM_setValue = setValue;
    globalThis.GM_deleteValue = deleteValue;
    globalThis.GM_listValues = listValues;
    globalThis.GM_addValueChangeListener = addValueChangeListener;
    globalThis.GM_removeValueChangeListener = removeValueChangeListener;
    globalThis.GM_openInTab = openInTab;
    globalThis.GM_setClipboard = setClipboard;
    globalThis.GM_notification = notify;
    globalThis.GM_registerMenuCommand = registerMenuCommand;
    globalThis.GM_info = GM_INFO;
    globalThis.GM = GM_OBJECT;

    // The upstream GUI (app/assets/js/misc/userscriptBridge.js) uses this object
    // directly when present; it otherwise falls back to postMessage round-trips.
    globalThis.USERSCRIPT = {
        getValue: function(key) { return getValue(key); },
        setValue: function(key, value) { return setValue(key, value); },
        deleteValue: function(key) { return deleteValue(key); },
        listValues: function() { return listValues(); },
        addValueChangeListener: function(key, callback) { return addValueChangeListener(key, callback); },
        getInfo: function() { return GM_INFO; },
        GM_setValue: setValue,
        GM_info: GM_INFO
    };

    globalThis.isUserscriptActive = true;
    if(pageWindow !== globalThis) pageWindow.isUserscriptActive = true;
    globalThis.__ACAS_PURE_NATIVE__ = Object.freeze({ polyfill: '1.0.0', unsafeWindowSource: unsafeWindowSource });
})();
