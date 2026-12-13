import fs from 'node:fs';
import vm from 'node:vm';
import crypto from 'node:crypto';

/** Creates an isolated JS world that looks like an Android WebView page world. */
export function createWebViewContext({ relay, id, scripts, hostname = 'www.chess.com' }) {
    const sandbox = {
        console,
        setTimeout,
        clearTimeout,
        setInterval,
        clearInterval,
        queueMicrotask,
        Date,
        Math,
        JSON,
        Promise,
        Map,
        Set,
        Array,
        Object,
        String,
        Number,
        Boolean,
        Error,
        TypeError,
        Uint8Array,
        TextEncoder,
        TextDecoder,
        crypto: { getRandomValues: (array) => crypto.webcrypto.getRandomValues(array) },
        navigator: { userAgent: 'A.C.A.S Pure WebView', locks: undefined },
        location: { hostname, protocol: 'https:', origin: `https://${hostname}` },
        AcasNative: relay.bridgeFor(id)
    };
    sandbox.window = sandbox;
    sandbox.self = sandbox;
    sandbox.top = sandbox;
    sandbox.document = {
        documentElement: { dataset: {}, setAttribute() {}, style: {} },
        head: { appendChild() {} },
        createElement: () => ({ style: {}, setAttribute() {}, appendChild() {} }),
        getElementById: () => null,
        querySelectorAll: () => [],
        addEventListener() {}
    };

    const context = vm.createContext(sandbox);
    relay.registerWebView(id, (script) => vm.runInContext(script, context));
    for(const script of scripts) {
        vm.runInContext(fs.readFileSync(script, 'utf8'), context, { filename: script });
    }
    return {
        context,
        eval(expression) { return vm.runInContext(expression, context); },
        run(script) { return vm.runInContext(script, context); }
    };
}

export const PROJECT_ROOT = new URL('../../', import.meta.url).pathname;
export const POLYFILL = new URL('../../app/src/main/assets/native/gm_polyfill.js', import.meta.url).pathname;
export const COMM_LINK = new URL('../../app/src/main/assets/acas/userscript-components/CommLink.js', import.meta.url).pathname;
export const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
