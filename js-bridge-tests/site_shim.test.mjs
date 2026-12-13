import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { FakeNativeRelay } from './support/fake_native_relay.mjs';
import { createWebViewContext, POLYFILL, SITE_SHIM } from './support/create_webview_context.mjs';

const LOCAL_BACKEND = 'http://127.0.0.1:41234/acas/app/index.html';
const SITE_SHIM_SOURCE = fs.readFileSync(SITE_SHIM, 'utf8');

function setup({ backendUrl = LOCAL_BACKEND } = {}) {
    const relay = new FakeNativeRelay();
    const view = createWebViewContext({ relay, id: 'site', scripts: [POLYFILL], hostname: 'www.chess.com' });
    view.run(`globalThis.__ACAS_PURE_BACKEND_URL__ = ${JSON.stringify(backendUrl)};`);
    view.run(`
        globalThis.UniversalBoardDrawer = class UniversalBoardDrawer {
            constructor() { this.createOverlaySVG(); }
            createOverlaySVG() {
                const attrs = {};
                const svg = {
                    tagName: 'svg',
                    style: {},
                    setAttribute(name, value) { attrs[name] = value; },
                    getAttribute(name) { return attrs[name]; }
                };
                this.boardContainerElem = svg;
                __overlays.push(svg);
                return svg;
            }
            createShape(type) { return type; }
        };
    `);
    view.run(SITE_SHIM_SOURCE);
    return { relay, view };
}

test('site shim tags the overlay at construction and toggles display/visibility', () => {
    const { view } = setup();
    const svg = view.run('new UniversalBoardDrawer().boardContainerElem');

    assert.equal(svg.getAttribute('data-acas-pure-overlay'), 'true');
    assert.equal(view.eval('typeof __acasPureSetArrowsVisible'), 'function');
    assert.equal(view.eval('__createdStyles.length'), 1);
    assert.match(view.createdStyles[0].textContent, /display:none !important/);
    assert.equal(view.eval('__acasPureSetArrowsVisible(false)'), false);
    assert.equal(svg.style.display, 'none');
    assert.equal(svg.style.visibility, 'hidden');
    assert.equal(view.documentElementAttributes['data-acas-pure-arrows'], 'hidden');

    assert.equal(view.eval('__acasPureSetArrowsVisible(true)'), true);
    assert.equal(svg.style.display, 'block');
    assert.equal(svg.style.visibility, '');
    assert.equal(view.documentElementAttributes['data-acas-pure-arrows'], 'shown');
});

test('site shim keeps upstream backend URL pointed at the in-app GUI', () => {
    const { relay, view } = setup();

    view.eval(`GM_setValue('currentBackendURL', 'https://acaschess.com/');`);
    assert.equal(view.eval(`GM_getValue('currentBackendURL')`), LOCAL_BACKEND);
    assert.equal(relay.values.get('currentBackendURL'), JSON.stringify(LOCAL_BACKEND));

    view.eval(`GM_setValue('AcasConfig', { global: { engine: 'stockfish' } });`);
    assert.equal(view.eval(`GM_getValue('AcasConfig').global.engine`), 'stockfish');

    view.eval(`GM_openInTab('https://acaschess.com/', true);`);
    view.eval(`GM_openInTab('http://localhost/A.C.A.S/', true);`);
    assert.deepEqual(relay.openedTabs, [LOCAL_BACKEND, LOCAL_BACKEND]);
});

test('site shim leaves unrelated external tabs and non-SVG overlays untouched', () => {
    const { relay, view } = setup();
    view.eval(`GM_openInTab('https://greasyfork.org/', true);`);
    assert.deepEqual(relay.openedTabs, ['https://greasyfork.org/']);

    view.run(`globalThis.__overlays.length = 0;`);
    view.run(`
        globalThis.UniversalBoardDrawer = class {
            constructor() { this.boardContainerElem = { tagName: 'div', style: {}, setAttribute() {} }; }
            createOverlaySVG() {}
            createShape() { return 'shape'; }
        };
    `);
    view.run(SITE_SHIM_SOURCE);
    assert.equal(view.eval(`new UniversalBoardDrawer().createShape('arrow')`), 'shape');
});

test('site shim is safe when no loopback backend URL is supplied', () => {
    const { view } = setup({ backendUrl: null });
    view.eval(`GM_setValue('currentBackendURL', 'https://acaschess.com/');`);
    assert.equal(view.eval(`GM_getValue('currentBackendURL')`), 'https://acaschess.com/');
    assert.equal(view.eval(`__acasPureSetArrowsVisible(false)`), false);
});
