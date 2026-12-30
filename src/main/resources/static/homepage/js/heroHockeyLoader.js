/**
 * Lightweight lazy loader for Hero Winter Freeze & Hockey Easter Egg.
 * Mounts only the snowflake trigger buttons on initial page load;
 * downloads and initializes the 82 KB heroHockey.js engine only when clicked.
 */
export function initHeroHockeyLoader() {
    const heroSection = document.querySelector('.hero');
    if (!heroSection || heroSection.querySelector('.hero-hockey-canvas')) return;

    const motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
    if (motionQuery.matches) return;

    let loaded = false;
    let loading = false;
    let userObserver = null;

    const snowTriggerBtn = document.createElement('button');
    snowTriggerBtn.type = 'button';
    snowTriggerBtn.className = 'wdi-snow-trigger-btn';
    snowTriggerBtn.setAttribute('aria-label', 'Buz hokeyi maçını başlat');
    snowTriggerBtn.setAttribute('aria-pressed', 'false');
    snowTriggerBtn.title = "Hero'yu dondur ve hokey maçını başlat";
    snowTriggerBtn.innerHTML = '<i class="fas fa-snowflake" aria-hidden="true"></i>';

    const mobileSnowBtn = document.createElement('button');
    mobileSnowBtn.type = 'button';
    mobileSnowBtn.className = 'wdi-mobile-snow-btn';
    mobileSnowBtn.setAttribute('aria-label', 'Buz hokeyi maçını başlat');
    mobileSnowBtn.setAttribute('aria-pressed', 'false');
    mobileSnowBtn.title = "Hero'yu dondur ve hokey maçını başlat";
    mobileSnowBtn.innerHTML = '<i class="fas fa-snowflake" aria-hidden="true"></i>';
    heroSection.appendChild(mobileSnowBtn);

    function mountSnowTrigger() {
        if (loaded) return;
        const userControls = document.querySelector('.user-controls');
        if (!userControls) return;
        const authEl = userControls.querySelector('.profile-section') || userControls.querySelector('#login-btn');
        if (!authEl || !authEl.parentNode) return;

        let group = userControls.querySelector('.wdi-auth-snow-group');
        if (!group) {
            group = document.createElement('div');
            group.className = 'wdi-auth-snow-group';
            authEl.parentNode.insertBefore(group, authEl);
            group.appendChild(authEl);
        } else if (authEl.parentNode !== group) {
            group.insertBefore(authEl, group.firstChild);
        }

        if (snowTriggerBtn.parentNode !== group || snowTriggerBtn.previousElementSibling !== authEl) {
            group.appendChild(snowTriggerBtn);
        }
    }

    async function activateHockey(e) {
        e.preventDefault();
        e.stopPropagation();
        if (loaded || loading) return;
        loading = true;
        snowTriggerBtn.disabled = true;
        mobileSnowBtn.disabled = true;
        try {
            const mod = await import('./heroHockey.js?v=5');
            loaded = true;
            if (userObserver) {
                userObserver.disconnect();
                userObserver = null;
            }
            snowTriggerBtn.remove();
            mobileSnowBtn.remove();
            if (typeof mod.initHeroHockey === 'function') {
                mod.initHeroHockey({ autoStart: true });
            }
        } catch (err) {
            console.warn('heroHockey lazy-load failed:', err);
            loading = false;
            snowTriggerBtn.disabled = false;
            mobileSnowBtn.disabled = false;
        }
    }

    snowTriggerBtn.addEventListener('click', activateHockey);
    mobileSnowBtn.addEventListener('click', activateHockey);

    const userControlsEl = document.querySelector('.user-controls');
    if (userControlsEl) {
        userObserver = new MutationObserver(() => mountSnowTrigger());
        userObserver.observe(userControlsEl, { childList: true });
    }

    mountSnowTrigger();
}
