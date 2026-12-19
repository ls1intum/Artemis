// Bootstrap scripts of index.html, run before Angular starts. They are an external file rather than inline scripts
// because the Content Security Policy of the server (SecurityConfiguration) allows no inline scripts. The file is
// loaded as a classic script in the head so that the first one can still run before the first paint.

// Preload the spotlight LCP poster so the browser can start fetching it before Angular
// bootstraps (eliminates ~6.9 s resource-load delay flagged by Lighthouse).
// Video preload is omitted here because index.html is served for every route and the
// video is only used on the landing page. The poster is only used there as well, so every other
// route skips it: on a slow connection a high-priority image competes with the scripts of the page.
(function () {
    if (location.pathname !== '/') {
        return;
    }
    var poster = document.createElement('link');
    poster.rel = 'preload';
    poster.as = 'image';
    poster.href = '/content/images/landing/demo-videos/interactive-exercise-poster.webp';
    poster.type = 'image/webp';
    poster.fetchPriority = 'high';
    document.head.appendChild(poster);
})();

// Sets the theme before the first paint, so a page in the dark theme does not start in the light one. The theme
// service (theme.service.ts) reads the same two sources once the application runs: the stored choice of the user
// (key `artemisapp.theme.preference`, value "LIGHT" or "DARK") and otherwise the colour scheme of the system.
(function () {
    var theme;
    try {
        var stored = JSON.parse(localStorage.getItem('artemisapp.theme.preference'));
        if (stored === 'DARK') theme = 'dark';
        if (stored === 'LIGHT') theme = 'light';
    } catch {
        // no usable preference: follow the system
    }
    if (!theme) {
        theme = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
    }
    document.documentElement.setAttribute('data-theme', theme);
})();

// Fallback error surface: show the troubleshooting block if the app hasn't rendered after 8s.
window.addEventListener('load', function () {
    setTimeout(function () {
        var root = document.querySelector('jhi-app');
        var alreadyRendered = root && root.querySelector(':scope > :not(.app-boot):not(#loading-error)');
        if (!alreadyRendered) {
            var err = document.getElementById('loading-error');
            if (err) err.hidden = false;
        }
    }, 8000);
});
