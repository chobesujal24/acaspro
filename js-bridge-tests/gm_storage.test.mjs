import test from 'node:test';
import assert from 'node:assert/strict';
import { FakeNativeRelay } from './support/fake_native_relay.mjs';
import { createWebViewContext, POLYFILL } from './support/create_webview_context.mjs';

function twoWebViews() {
    const relay = new FakeNativeRelay();
    const gui = createWebViewContext({ relay, id: 'gui', scripts: [POLYFILL], hostname: '127.0.0.1' });
    const site = createWebViewContext({ relay, id: 'site', scripts: [POLYFILL], hostname: 'www.chess.com' });
    return { relay, gui, site };
}

const plain = (value) => JSON.parse(JSON.stringify(value));

test('polyfill exposes the full Tampermonkey surface in both WebViews', () => {
    const { gui, site } = twoWebViews();
    for(const view of [gui, site]) {
        assert.equal(view.eval('typeof GM_getValue'), 'function');
        assert.equal(view.eval('typeof GM_setValue'), 'function');
        assert.equal(view.eval('typeof GM_deleteValue'), 'function');
        assert.equal(view.eval('typeof GM_listValues'), 'function');
        assert.equal(view.eval('typeof GM_addValueChangeListener'), 'function');
        assert.equal(view.eval('typeof GM_removeValueChangeListener'), 'function');
        assert.equal(view.eval('typeof GM_openInTab'), 'function');
        assert.equal(view.eval('typeof GM_setClipboard'), 'function');
        assert.equal(view.eval('typeof GM_notification'), 'function');
        assert.equal(view.eval('typeof GM_registerMenuCommand'), 'function');
        assert.equal(view.eval('typeof GM.getValue'), 'function');
        assert.equal(view.eval('typeof GM.setValue'), 'function');
        assert.equal(view.eval('typeof GM.addValueChangeListener'), 'function');
        assert.equal(view.eval('unsafeWindow === window'), true);
        assert.equal(view.eval('isUserscriptActive'), true);
        assert.equal(view.eval('GM_info.script.version'), '2.6.1');
        assert.equal(view.eval('USERSCRIPT.getInfo().scriptHandler.includes("Tampermonkey")'), true);
        assert.equal(view.eval('GM_getValue("missing", "fallback")'), 'fallback');
    }
});

test('GM_setValue in WebView A synchronously rings WebView B listeners (zero polling)', () => {
    const { relay, gui, site } = twoWebViews();
    site.eval(`
        globalThis.__hits = [];
        GM_addValueChangeListener('commlink-bell', (key, oldValue, newValue, remote) => {
            __hits.push({ key, oldValue, newValue, remote });
        });
    `);
    gui.eval(`
        globalThis.__ownHits = 0;
        GM_addValueChangeListener('commlink-bell', () => { __ownHits++; });
    `);

    gui.eval('GM_setValue("commlink-bell", { t: 1234, r: 0.5 });');

    assert.equal(gui.eval('__ownHits'), 0, 'Tampermonkey never notifies the writing tab');
    assert.equal(site.eval('__hits.length'), 1, 'the other WebView is notified immediately');
    const hit = site.eval('__hits[0]');
    assert.equal(hit.key, 'commlink-bell');
    assert.equal(hit.oldValue, undefined);
    assert.equal(hit.newValue.t, 1234);
    assert.equal(hit.newValue.r, 0.5);
    assert.equal(hit.remote, true);
    assert.equal(relay.dispatched.length, 1);
    assert.equal(relay.dispatched[0].from, 'gui');
    assert.equal(relay.dispatched[0].to, 'site');
    assert.match(relay.dispatched[0].script, /window\.__acasGmDispatch && window\.__acasGmDispatch\(/);
});

test('GM_deleteValue relays a null new value and GM_removeValueChangeListener stops delivery', () => {
    const { gui, site } = twoWebViews();
    gui.eval('GM_setValue("AcasConfig", { global: { engine: "stockfish" } });');
    const listenerId = site.eval(`
        globalThis.__deletes = [];
        GM_addValueChangeListener("AcasConfig", (key, oldValue, newValue, remote) => {
            __deletes.push({ key, oldValue, newValue, remote });
        });
    `);
    assert.equal(typeof listenerId, 'string');

    gui.eval('GM_deleteValue("AcasConfig");');
    assert.equal(site.eval('__deletes.length'), 1);
    const deletion = site.eval('__deletes[0]');
    assert.equal(deletion.key, 'AcasConfig');
    assert.equal(deletion.oldValue.global.engine, 'stockfish');
    assert.equal(deletion.newValue, undefined);
    assert.equal(deletion.remote, true);

    assert.equal(site.eval(`GM_removeValueChangeListener(${JSON.stringify(listenerId)})`), true);
    gui.eval('GM_setValue("AcasConfig", { global: {} });');
    assert.equal(site.eval('__deletes.length'), 1);
});

test('GM_listValues and JSON object values are shared across contexts', () => {
    const { gui, site } = twoWebViews();
    gui.eval('GM_setValue("AcasConfig", { global: { profiles: { default: { multiPV: 3 } } } });');
    gui.eval('GM_setValue("isTosAccepted", true);');
    assert.deepEqual(Array.from(site.eval('GM_listValues()')), ['AcasConfig', 'isTosAccepted']);
    assert.equal(site.eval('GM_getValue("AcasConfig").global.profiles.default.multiPV'), 3);
    assert.equal(site.eval('GM_getValue("isTosAccepted")'), true);
});

test('modern async GM API and USERSCRIPT bridge work', async () => {
    const { gui, site } = twoWebViews();
    await gui.eval('GM.setValue("shared", { nested: [1, 2, 3] })');
    assert.deepEqual(plain(await site.eval('GM.getValue("shared")')), { nested: [1, 2, 3] });
    assert.deepEqual(Array.from(await site.eval('GM.listValues()')), ['shared']);
    assert.equal(site.eval('USERSCRIPT.getValue("shared").nested[2]'), 3);
    await site.eval('GM.deleteValue("shared")');
    assert.equal(await gui.eval('GM.getValue("shared", "gone")'), 'gone');
});

test('resetListeners on navigation drops stale callbacks from the reloaded WebView', () => {
    const { gui, site } = twoWebViews();
    site.eval('globalThis.__hits = 0; GM_addValueChangeListener("k", () => __hits++);');
    site.eval('AcasNative.resetListeners();');
    gui.eval('GM_setValue("k", 1);');
    assert.equal(site.eval('__hits'), 0);
});
