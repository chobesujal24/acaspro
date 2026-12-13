/* A.C.A.S Pure -- WebView B (Chess.com / Lichess) integration shim.
 * Loaded after the vendored UniversalBoardDrawer.js and before acas.user.js.
 * It only adds a native Hide/Show Arrows control; upstream files stay pristine.
 */
(function () {
    'use strict';
    if(typeof document === 'undefined' || typeof UniversalBoardDrawer === 'undefined') return;

    var STYLE_ID = 'acas-pure-arrow-visibility';
    function installStyle() {
        if(document.getElementById(STYLE_ID)) return;
        var style = document.createElement('style');
        style.id = STYLE_ID;
        style.textContent = 'html[data-acas-pure-arrows="hidden"] svg[data-acas-pure-overlay="true"]' +
            '{visibility:hidden !important;}';
        (document.head || document.documentElement).appendChild(style);
    }
    if(document.head) installStyle();
    else document.addEventListener('DOMContentLoaded', installStyle, { once: true });

    // Tag the SVG overlay that UniversalBoardDrawer creates. The CSS above then
    // hides every arrow/highlight/label without touching the chess site's DOM.
    var originalCreateShape = UniversalBoardDrawer.prototype.createShape;
    UniversalBoardDrawer.prototype.createShape = function(type, positions, config) {
        var overlay = this && this.boardContainerElem;
        if(overlay && typeof overlay.setAttribute === 'function' &&
           String(overlay.tagName).toLowerCase() === 'svg') {
            overlay.setAttribute('data-acas-pure-overlay', 'true');
        }
        return originalCreateShape.call(this, type, positions, config);
    };

    globalThis.__acasPureSetArrowsVisible = function(visible) {
        var show = visible !== false;
        document.documentElement.setAttribute('data-acas-pure-arrows', show ? 'shown' : 'hidden');
        var overlays = document.querySelectorAll('svg[data-acas-pure-overlay="true"]');
        for(var i = 0; i < overlays.length; i++) overlays[i].style.visibility = show ? '' : 'hidden';
        return show;
    };

    window.addEventListener('acas-pure-arrows', function(event) {
        globalThis.__acasPureSetArrowsVisible(Boolean(event.detail && event.detail.visible));
    });
    globalThis.__acasPureSetArrowsVisible(true);
})();
