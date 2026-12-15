export function initHeroSnow() {
    const heroSection = document.querySelector('.hero');
    if (!heroSection || heroSection.querySelector('.hero-snow-canvas')) return;

    const canvas = document.createElement('canvas');
    canvas.className = 'hero-snow-canvas';
    canvas.setAttribute('aria-hidden', 'true');
    heroSection.appendChild(canvas);

    const ctx = canvas.getContext('2d', { alpha: true });
    if (!ctx) return;

    const motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
    let prefersReducedMotion = motionQuery.matches;

    let width = 0;
    let height = 0;
    let dpr = 1;
    let particles = [];
    let rafId = null;
    let lastTime = 0;
    let isHeroVisible = true;
    let targetWind = 0;
    let currentWind = 0;
    let primaryRgb = readPrimaryRgb();

    function readPrimaryRgb() {
        const raw = getComputedStyle(document.documentElement)
            .getPropertyValue('--primary-rgb')
            .trim();
        if (/^\d+\s*,\s*\d+\s*,\s*\d+$/.test(raw)) {
            return raw;
        }
        return '255, 64, 129';
    }

    function createParticle(randomY = false) {
        const layerRoll = Math.random();
        const layer = layerRoll < 0.48 ? 0 : (layerRoll < 0.86 ? 1 : 2);
        const radius = layer === 0
            ? 0.9 + Math.random() * 1.1
            : (layer === 1 ? 1.7 + Math.random() * 1.6 : 3.0 + Math.random() * 2.2);

        const speedY = layer === 0
            ? 16 + Math.random() * 18
            : (layer === 1 ? 28 + Math.random() * 26 : 42 + Math.random() * 28);

        const alpha = layer === 0
            ? 0.28 + Math.random() * 0.25
            : (layer === 1 ? 0.48 + Math.random() * 0.34 : 0.22 + Math.random() * 0.22);

        return {
            x: Math.random() * Math.max(width, 1),
            y: randomY ? Math.random() * Math.max(height, 1) : -radius * 3 - Math.random() * 40,
            radius,
            layer,
            speedY,
            driftFreq: 0.45 + Math.random() * 0.9,
            driftAmp: 10 + Math.random() * (layer === 2 ? 24 : 14),
            phase: Math.random() * Math.PI * 2,
            alpha,
            themed: Math.random() < 0.32
        };
    }

    function targetFlakeCount() {
        const area = Math.max(width * height, 320 * 480);
        const densityDivisor = width < 768 ? 16500 : 14500;
        const maxCount = width < 768 ? 55 : 105;
        const minCount = width < 768 ? 28 : 48;
        return Math.max(minCount, Math.min(maxCount, Math.round(area / densityDivisor)));
    }

    function syncParticleCount(initial = false) {
        const desired = prefersReducedMotion ? Math.min(28, targetFlakeCount()) : targetFlakeCount();
        while (particles.length < desired) {
            particles.push(createParticle(initial || particles.length < desired));
        }
        if (particles.length > desired) {
            particles.length = desired;
        }
    }

    function resizeCanvas() {
        const rect = heroSection.getBoundingClientRect();
        width = Math.max(1, Math.round(rect.width));
        height = Math.max(1, Math.round(rect.height));
        dpr = Math.min(window.devicePixelRatio || 1, 2);
        canvas.width = Math.round(width * dpr);
        canvas.height = Math.round(height * dpr);
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        syncParticleCount(particles.length === 0);
        if (prefersReducedMotion) {
            drawFrame();
        }
    }

    function drawParticle(p) {
        if (p.layer === 2 || p.themed) {
            const glowRadius = p.radius * (p.layer === 2 ? 3.1 : 2.3);
            const grad = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, glowRadius);
            grad.addColorStop(0, `rgba(255, 255, 255, ${Math.min(0.95, p.alpha * 1.15)})`);
            grad.addColorStop(0.42, `rgba(${primaryRgb}, ${p.alpha * (p.themed ? 0.42 : 0.2)})`);
            grad.addColorStop(1, `rgba(${primaryRgb}, 0)`);
            ctx.fillStyle = grad;
            ctx.beginPath();
            ctx.arc(p.x, p.y, glowRadius, 0, Math.PI * 2);
            ctx.fill();
            return;
        }

        ctx.fillStyle = `rgba(246, 251, 255, ${p.alpha})`;
        ctx.beginPath();
        ctx.arc(p.x, p.y, p.radius, 0, Math.PI * 2);
        ctx.fill();
    }

    function drawFrame() {
        ctx.clearRect(0, 0, width, height);
        for (let i = 0; i < particles.length; i++) {
            const p = particles[i];
            if (!prefersReducedMotion) {
                const bottomFade = p.y > height * 0.84
                    ? Math.max(0, 1 - (p.y - height * 0.84) / (height * 0.16))
                    : 1;
                if (bottomFade <= 0.02) continue;
                const savedAlpha = p.alpha;
                p.alpha = savedAlpha * bottomFade;
                drawParticle(p);
                p.alpha = savedAlpha;
            } else {
                drawParticle(p);
            }
        }
    }

    function step(timestamp) {
        if (!isHeroVisible || document.hidden || prefersReducedMotion) {
            rafId = null;
            return;
        }

        if (!lastTime) lastTime = timestamp;
        const dt = Math.min((timestamp - lastTime) / 1000, 0.05);
        lastTime = timestamp;
        const elapsedSec = timestamp / 1000;

        currentWind += (targetWind - currentWind) * Math.min(1, dt * 2.5);

        for (let i = 0; i < particles.length; i++) {
            const p = particles[i];
            const sway = Math.sin(elapsedSec * p.driftFreq + p.phase) * p.driftAmp;
            const depthMultiplier = p.layer === 0 ? 0.55 : (p.layer === 1 ? 1.0 : 1.35);

            p.y += p.speedY * dt;
            p.x += (sway * 0.35 + currentWind * depthMultiplier) * dt;

            if (p.x > width + 16) p.x = -16;
            else if (p.x < -16) p.x = width + 16;

            if (p.y > height + p.radius * 3) {
                particles[i] = createParticle(false);
            }
        }

        drawFrame();
        rafId = window.requestAnimationFrame(step);
    }

    function startAnimation() {
        if (prefersReducedMotion) {
            drawFrame();
            return;
        }
        if (rafId == null && isHeroVisible && !document.hidden) {
            lastTime = 0;
            rafId = window.requestAnimationFrame(step);
        }
    }

    function stopAnimation() {
        if (rafId != null) {
            window.cancelAnimationFrame(rafId);
            rafId = null;
        }
    }

    heroSection.addEventListener('mousemove', (e) => {
        const rect = heroSection.getBoundingClientRect();
        if (!rect.width) return;
        const relX = (e.clientX - rect.left) / rect.width - 0.5;
        targetWind = relX * 36;
    }, { passive: true });

    heroSection.addEventListener('mouseleave', () => {
        targetWind = 0;
    }, { passive: true });

    document.addEventListener('visibilitychange', () => {
        if (document.hidden) stopAnimation();
        else startAnimation();
    });

    if ('IntersectionObserver' in window) {
        const io = new IntersectionObserver((entries) => {
            const entry = entries[0];
            isHeroVisible = !entry || entry.isIntersecting;
            if (isHeroVisible) startAnimation();
            else stopAnimation();
        }, { threshold: 0.02 });
        io.observe(heroSection);
    }

    if ('ResizeObserver' in window) {
        const ro = new ResizeObserver(() => resizeCanvas());
        ro.observe(heroSection);
    } else {
        window.addEventListener('resize', resizeCanvas);
    }

    const themeObserver = new MutationObserver(() => {
        primaryRgb = readPrimaryRgb();
        if (prefersReducedMotion) drawFrame();
    });
    themeObserver.observe(document.documentElement, {
        attributes: true,
        attributeFilter: ['data-theme', 'style', 'class']
    });

    motionQuery.addEventListener?.('change', (e) => {
        prefersReducedMotion = e.matches;
        syncParticleCount(true);
        if (prefersReducedMotion) {
            stopAnimation();
            drawFrame();
        } else {
            startAnimation();
        }
    });

    resizeCanvas();
    startAnimation();
}
