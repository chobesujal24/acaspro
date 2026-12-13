/* A.C.A.S Pure -- WebView B (Chess.com / Lichess) integration shim.
 * Loaded after the vendored UniversalBoardDrawer.js and before acas.user.js.
 * Upstream files stay pristine: this shim only adds the native Hide/Show Arrows
 * control and redirects the upstream "open backend tab" flow to the always-
 * mounted in-app Control Panel.
 */
(function () {
    'use strict';

    var BACKEND_KEY = 'currentBackendURL';
    var localBackendUrl = globalThis.__ACAS_PURE_BACKEND_URL__ || null;
    var arrowsVisible = true;

    function isUpstreamBackendUrl(url) {
        if(!url) return false;
        if(localBackendUrl && (url === localBackendUrl || url.indexOf(localBackendUrl + '/') === 0)) return true;
        return /^https?:\/\/(?:www\.)?acaschess\.com\//i.test(url) ||
            /^http:\/\/(?:localhost|127\.0\.0\.1)(?::\d+)?\//i.test(url);
    }

    function installBackendShim() {
        if(!localBackendUrl) return;
        var nativeSetValue = globalThis.GM_setValue;
        var nativeGetValue = globalThis.GM_getValue;
        var nativeOpenInTab = globalThis.GM_openInTab;

        // The upstream userscript hardcodes acaschess.com / localhost as its
        // backend and overwrites this GM key at startup. Keep the value pointing
        // at our loopback GUI so "Open GUI" / backend-ready fallback stays in-app.
        if(typeof nativeSetValue === 'function') {
            globalThis.GM_setValue = function(key, value) {
                if(String(key) === BACKEND_KEY) return nativeSetValue(key, localBackendUrl);
                return nativeSetValue(key, value);
            };
        }
        if(typeof nativeGetValue === 'function') {
            globalThis.GM_getValue = function(key, defaultValue) {
                if(String(key) === BACKEND_KEY) return localBackendUrl;
                return nativeGetValue(key, defaultValue);
            };
        }
        if(typeof nativeOpenInTab === 'function') {
            globalThis.GM_openInTab = function(url, options) {
                var target = String(url || '');
                if(isUpstreamBackendUrl(target)) target = localBackendUrl;
                return nativeOpenInTab(target, options);
            };
        }
    }

    function installStyle() {
        if(typeof document === 'undefined') return;
        var styleId = 'acas-pure-arrow-visibility';
        if(document.getElementById && document.getElementById(styleId)) return;
        var style = document.createElement('style');
        style.id = styleId;
        // Upstream applyAssistanceConcealment() toggles inline `display`; this
        // rule and setVisible() below cooperate with it rather than fighting it.
        style.textContent = 'html[data-acas-pure-arrows="hidden"] svg[data-acas-pure-overlay="true"]' +
            '{display:none !important;visibility:hidden !important;}';
        (document.head || document.documentElement).appendChild(style);
    }

    function applyVisibilityTo(overlay) {
        if(!overlay || !overlay.style) return;
        if(arrowsVisible) {
            overlay.style.display = 'block';
            overlay.style.visibility = '';
        } else {
            overlay.style.display = 'none';
            overlay.style.visibility = 'hidden';
        }
    }

    function tagOverlay(overlay) {
        if(!overlay || typeof overlay.setAttribute !== 'function') return;
        if(String(overlay.tagName || '').toLowerCase() !== 'svg') return;
        overlay.setAttribute('data-acas-pure-overlay', 'true');
        applyVisibilityTo(overlay);
    }

    function setVisible(visible) {
        arrowsVisible = visible !== false;
        if(typeof document !== 'undefined' && document.documentElement &&
           typeof document.documentElement.setAttribute === 'function') {
            document.documentElement.setAttribute('data-acas-pure-arrows', arrowsVisible ? 'shown' : 'hidden');
        }
        if(typeof document !== 'undefined' && document.querySelectorAll) {
            var overlays = document.querySelectorAll('svg[data-acas-pure-overlay="true"]');
            for(var i = 0; i < overlays.length; i++) applyVisibilityTo(overlays[i]);
        }
        return arrowsVisible;
    }

    installBackendShim();

    if(typeof document !== 'undefined') {
        if(document.head) installStyle();
        else if(document.addEventListener) document.addEventListener('DOMContentLoaded', installStyle, { once: true });
    }

    var Drawer = globalThis.UniversalBoardDrawer;
    if(Drawer && Drawer.prototype) {
        // Tag the SVG as soon as it is created, before any arrow is drawn and
        // before upstream concealment code can touch its `display` style.
        var originalCreateOverlaySVG = Drawer.prototype.createOverlaySVG;
        if(typeof originalCreateOverlaySVG === 'function') {
            Drawer.prototype.createOverlaySVG = function() {
                var result = originalCreateOverlaySVG.apply(this, arguments);
                tagOverlay(this.boardContainerElem);
                return result;
            };
        }
        var originalCreateShape = Drawer.prototype.createShape;
        if(typeof originalCreateShape === 'function') {
            Drawer.prototype.createShape = function() {
                tagOverlay(this.boardContainerElem);
                return originalCreateShape.apply(this, arguments);
            };
        }
    }

    globalThis.__acasPureSetArrowsVisible = setVisible;
    if(typeof window !== 'undefined' && window.addEventListener) {
        window.addEventListener('acas-pure-arrows', function(event) {
            setVisible(Boolean(event.detail && event.detail.visible));
        });
    }
    setVisible(true);
})();
