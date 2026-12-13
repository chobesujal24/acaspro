/* A.C.A.S Pure -- WebView A (upstream GUI) integration shim. */
(function () {
    'use strict';
    globalThis.__ACAS_PURE_GUI__ = true;
    globalThis.__acasPureSetArrowsVisible = function() { /* no board overlays in the GUI view */ };

    // The loopback server already sets COOP/COEP, so the upstream GitHub Pages
    // service-worker fallback must not register (it would force a reload).
    globalThis.coi = {
        shouldRegister: function() { return false; },
        shouldDeregister: function() { return false; },
        coepCredentialless: function() { return false; }
    };

    // The upstream GUI is served from our loopback origin. Any absolute link to
    // the public A.C.A.S site is rewritten back to the bundled copy so the
    // control panel never leaves the app or needs an external browser.
    if(typeof document !== 'undefined') {
        document.addEventListener('click', function(event) {
            var anchor = event.target && event.target.closest ? event.target.closest('a[href]') : null;
            if(!anchor || anchor.dataset.acasPureRewritten === 'true') return;
            var href = anchor.getAttribute('href') || '';
            if(!/^https?:\/\/(www\.)?acaschess\.com\//i.test(href)) return;
            try {
                var url = new URL(href);
                var path = url.pathname.replace(/^\/A\.C\.A\.S/, '') || '/';
                if(!path.startsWith('/acas/')) path = '/acas' + (path.startsWith('/') ? path : '/' + path);
                var local = new URL(path, window.location.origin);
                local.search = url.search;
                local.hash = url.hash;
                anchor.dataset.acasPureRewritten = 'true';
                anchor.setAttribute('href', local.toString());
            } catch(error) { /* leave the link untouched */ }
        }, true);
    }
})();
