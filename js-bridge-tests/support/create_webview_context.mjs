import fs from 'node:fs';
import vm from 'node:vm';
import crypto from 'node:crypto';

/** Creates an isolated JS world that looks like an Android WebView page world. */
export function createWebViewContext({ relay, id, scripts, hostname = 'www.chess.com' }) {
    const createdStyles = [];
    const overlays = [];
    const documentElementAttributes = {};
    const documentElement = {
        dataset: {},
        style: {},
        setAttribute(name, value) { documentElementAttributes[name] = value; },
        getAttribute(name) { return documentElementAttributes[name]; }
    };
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
        AcasNative: relay.bridgeFor(id),
        addEventListener() {},
        removeEventListener() {},
        __createdStyles: createdStyles,
        __overlays: overlays
    };
    sandbox.window = sandbox;
    sandbox.self = sandbox;
    sandbox.top = sandbox;
    sandbox.document = {
        documentElement,
        head: { appendChild(node) { createdStyles.push(node); } },
        createElement(tagName) {
            const element = {
                tagName: String(tagName).toUpperCase(),
                style: {},
                textContent: '',
                id: '',
                dataset: {},
                setAttribute() {},
                appendChild() {}
            };
            return element;
        },
        getElementById(id) { return createdStyles.find((node) => node.id === id) || null; },
        querySelectorAll(selector) {
            return String(selector).includes('data-acas-pure-overlay') ? overlays : [];
        },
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
        run(script) { return vm.runInContext(script, context); },
        createdStyles,
        overlays,
        documentElementAttributes
    };
}

export const PROJECT_ROOT = new URL('../../', import.meta.url).pathname;
export const POLYFILL = new URL('../../app/src/main/assets/native/gm_polyfill.js', import.meta.url).pathname;
export const SITE_SHIM = new URL('../../app/src/main/assets/native/site_shim.js', import.meta.url).pathname;
export const COMM_LINK = new URL('../../app/src/main/assets/acas/userscript-components/CommLink.js', import.meta.url).pathname;
export const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
