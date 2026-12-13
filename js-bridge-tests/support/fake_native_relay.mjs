/* JS reference implementation of the Kotlin GmCommLinkRelay wire protocol.
 * It is deliberately kept in lockstep with
 * app/src/main/kotlin/com/acaspro/pure/bridge/GmCommLinkRelay.kt and
 * docs/BRIDGE_PROTOCOL.md, so the Node tests exercise the exact script the
 * Android bridge injects into the other WebView.
 */
export class FakeNativeRelay {
    constructor() {
        this.values = new Map();
        this.listeners = new Map();
        this.dispatchers = new Map();
        this.dispatched = [];
        this.openedTabs = [];
    }

    registerWebView(webViewId, dispatcher) {
        this.dispatchers.set(webViewId, dispatcher);
    }

    bridgeFor(webViewId) {
        return {
            getValue: (key) => this.values.has(key) ? this.values.get(key) : null,
            setValue: (key, valueJson) => this.setValue(webViewId, key, valueJson),
            deleteValue: (key) => this.deleteValue(webViewId, key),
            listValues: () => JSON.stringify([...this.values.keys()].sort()),
            addValueChangeListener: (listenerId, key) =>
                this.addValueChangeListener(webViewId, listenerId, key),
            removeValueChangeListener: (listenerId) =>
                this.removeValueChangeListener(webViewId, listenerId),
            resetListeners: () => this.clearListeners(webViewId),
            unsafeWindow: () => 'window',
            openInTab: (url) => { this.openedTabs.push(url); },
            setClipboard: () => {},
            notify: () => {}
        };
    }

    setValue(webViewId, key, valueJson) {
        const oldValue = this.values.has(key) ? this.values.get(key) : null;
        this.values.set(key, valueJson);
        this.#dispatch(webViewId, key, oldValue, valueJson);
    }

    deleteValue(webViewId, key) {
        const oldValue = this.values.has(key) ? this.values.get(key) : null;
        this.values.delete(key);
        this.#dispatch(webViewId, key, oldValue, null);
    }

    addValueChangeListener(webViewId, listenerId, key) {
        const existing = this.listeners.get(listenerId);
        if(existing && existing.webViewId !== webViewId) {
            throw new Error('listener id already belongs to another WebView');
        }
        this.listeners.set(listenerId, { webViewId, key });
    }

    removeValueChangeListener(webViewId, listenerId) {
        const existing = this.listeners.get(listenerId);
        if(!existing || existing.webViewId !== webViewId) return false;
        return this.listeners.delete(listenerId);
    }

    clearListeners(webViewId) {
        for(const [id, listener] of this.listeners) {
            if(listener.webViewId === webViewId) this.listeners.delete(id);
        }
    }

    #dispatch(originWebViewId, key, oldValue, newValue) {
        for(const [listenerId, listener] of this.listeners) {
            if(listener.webViewId === originWebViewId || listener.key !== key) continue;
            const dispatcher = this.dispatchers.get(listener.webViewId);
            if(!dispatcher) continue;
            const payload = JSON.stringify({
                listenerId,
                key,
                oldValue,
                newValue,
                remote: true
            });
            const script = `window.__acasGmDispatch && window.__acasGmDispatch(${JSON.stringify(payload)});`;
            this.dispatched.push({ from: originWebViewId, to: listener.webViewId, script });
            dispatcher(script);
        }
    }
}
