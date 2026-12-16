// BL Dizi Theme initialization - Pink default
(function () {
    var savedTheme = localStorage.getItem('bldizi-theme') || 'pink';
    document.documentElement.setAttribute('data-theme', savedTheme);

    var p = (window.location && window.location.pathname) || '';
    if (p.indexOf('/panel') !== 0 && p.indexOf('/login-admin') !== 0 && p.indexOf('/admin') !== 0) {
        var injectNotifier = function () {
            if (window.WdiBadgeNotifier || !document.head) return;
            var s = document.createElement('script');
            s.src = '/elements/badgeNotifier.js?v=20261216';
            s.defer = true;
            document.head.appendChild(s);
        };
        if (document.head) {
            injectNotifier();
        } else {
            document.addEventListener('DOMContentLoaded', injectNotifier);
        }
    }
})();
