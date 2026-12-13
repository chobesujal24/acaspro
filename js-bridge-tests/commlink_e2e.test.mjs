import test from 'node:test';
import assert from 'node:assert/strict';
import { FakeNativeRelay } from './support/fake_native_relay.mjs';
import { createWebViewContext, POLYFILL, COMM_LINK, delay } from './support/create_webview_context.mjs';

const START_FEN = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1';

function setup() {
    const relay = new FakeNativeRelay();
    const gui = createWebViewContext({
        relay, id: 'gui', hostname: '127.0.0.1', scripts: [POLYFILL, COMM_LINK]
    });
    const site = createWebViewContext({
        relay, id: 'site', hostname: 'www.chess.com', scripts: [POLYFILL, COMM_LINK]
    });
    return { relay, gui, site };
}

test('two simulated WebViews exchange CommLink packets end-to-end through GM_*', async (t) => {
    const { relay, gui, site } = setup();

    gui.run(`
        globalThis.__received = [];
        globalThis.__bellHits = 0;
        GM_addValueChangeListener('commlink-bell', () => { __bellHits++; });
        globalThis.__guiLink = new CommLinkHandler('mum', {
            singlePacketResponseWaitTime: 1500, maxSendAttempts: 3,
            statusCheckInterval: 1, silentMode: true
        });
        __guiLink.registerListener('frontend_test', packet => {
            __received.push(packet);
            return 'pong ' + packet.data.fen;
        });
    `);
    site.run(`
        globalThis.__siteLink = new CommLinkHandler('frontend_test', {
            singlePacketResponseWaitTime: 1500, maxSendAttempts: 3,
            statusCheckInterval: 1, silentMode: true
        });
    `);
    t.after(() => {
        gui.run('__guiLink.kill()');
        site.run('__siteLink.kill()');
    });

    // Let both receiver loops reach their wakeable sleep state.
    await delay(30);

    const result = await site.run(
        `__siteLink.send('frontend_test', 'ping', { fen: ${JSON.stringify(START_FEN)} })`
    );
    assert.equal(result, 'pong ' + START_FEN);
    assert.equal(gui.eval('__received.length'), 1);
    assert.equal(gui.eval('__received[0].command'), 'ping');
    assert.equal(gui.eval('__received[0].data.fen'), START_FEN);
    assert.equal(gui.eval('__received[0].sender'), 'frontend_test');
    assert.ok(gui.eval('__bellHits') >= 1, 'the native bell listener fired in the GUI WebView');
    assert.ok(relay.dispatched.some((event) => event.to === 'gui'), 'packets were pushed into the GUI WebView');
});

test('the GUI can send a command back to the site and await its reply', async (t) => {
    const { gui, site } = setup();

    site.run(`
        globalThis.__siteReceived = [];
        globalThis.__siteLink = new CommLinkHandler('frontend_test', {
            singlePacketResponseWaitTime: 1500, maxSendAttempts: 3,
            statusCheckInterval: 1, silentMode: true
        });
        __siteLink.registerListener('mum', packet => {
            __siteReceived.push(packet);
            return { fen: ${JSON.stringify(START_FEN)}, command: packet.command };
        });
    `);
    gui.run(`
        globalThis.__guiLink = new CommLinkHandler('mum', {
            singlePacketResponseWaitTime: 1500, maxSendAttempts: 3,
            statusCheckInterval: 1, silentMode: true
        });
    `);
    t.after(() => {
        gui.run('__guiLink.kill()');
        site.run('__siteLink.kill()');
    });

    await delay(30);
    const reply = await gui.run(`__guiLink.send('mum', 'getBoardState', { reason: 'test' })`);
    assert.equal(reply.fen, START_FEN);
    assert.equal(reply.command, 'getBoardState');
    assert.equal(site.eval('__siteReceived.length'), 1);
    assert.equal(site.eval('__siteReceived[0].data.reason'), 'test');
});

test('CommLink bell wake-up is synchronous, with no polling lag', () => {
    const { gui, site } = setup();
    gui.run(`
        globalThis.__guiLink = new CommLinkHandler('mum', { statusCheckInterval: 1, silentMode: true });
        globalThis.__bellBefore = __guiLink.bellConfirmed;
    `);
    assert.equal(gui.eval('__bellBefore'), false);

    site.run(`GM_setValue('commlink-bell', { t: Date.now(), r: 0.25 });`);

    assert.equal(gui.eval('__guiLink.bellConfirmed'), true);
    assert.equal(gui.eval('__guiLink.pendingWake'), true);
    assert.ok(gui.eval('__guiLink.lastBellAt') > 0);
    gui.run('__guiLink.kill()');
});
