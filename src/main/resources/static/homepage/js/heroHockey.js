/**
 * Hero Winter Freeze & Interactive Hockey Easter Egg
 * - Desktop & Mobile optimized (respects prefers-reduced-motion)
 * - Strictly scoped inside .hero
 * - Trigger:
 *   - Desktop: snowflake button attached right next to profile/login button
 *   - Mobile: frosted corner snowflake badge inside .hero
 *   -> tap/click -> hero freezes & hockey match starts immediately
 * - Playable (#7 Captain) toggle with keyboard/mouse (desktop) or drag & flick (mobile)
 */
export function initHeroHockey(options = {}) {
    const heroSection = document.querySelector('.hero');
    if (!heroSection || heroSection.querySelector('.hero-hockey-canvas')) return;

    // Reduced-motion guard
    const motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)');
    const desktopPointer = window.matchMedia('(hover: hover) and (pointer: fine)');
    if (motionQuery.matches) {
        return;
    }

    const isMobileLayout = () => window.innerWidth < 960 || !desktopPointer.matches;
    const getFreezeDuration = () => (isMobileLayout() ? 3.2 : 4.2);
    const WIN_SCORE = 3;

    // --- Read Theme Primary RGB (matches heroSnow.js) ---
    function readPrimaryRgb() {
        const raw = getComputedStyle(document.documentElement)
            .getPropertyValue('--primary-rgb')
            .trim();
        if (/^\d+\s*,\s*\d+\s*,\s*\d+$/.test(raw)) return raw;
        const isBl = window.location.hostname.toLowerCase().includes('bldizi') || window.location.port === '8082';
        return isBl ? '255, 64, 129' : '30, 215, 96';
    }
    let primaryRgb = readPrimaryRgb();

    // --- Synthesized Web Audio SFX ---
    let audioCtx = null;
    let soundEnabled = true;

    function ensureAudio() {
        if (!soundEnabled) return null;
        if (!audioCtx) {
            const AC = window.AudioContext || window.webkitAudioContext;
            if (AC) audioCtx = new AC();
        }
        if (audioCtx && audioCtx.state === 'suspended') {
            audioCtx.resume().catch(() => {});
        }
        return audioCtx;
    }

    function playThawChime() {
        const ac = ensureAudio();
        if (!ac) return;
        const now = ac.currentTime;
        [659.25, 880, 1318.5, 1760].forEach((freq, i) => {
            const osc = ac.createOscillator();
            const gain = ac.createGain();
            osc.type = 'sine';
            osc.frequency.setValueAtTime(freq, now + i * 0.055);
            gain.gain.setValueAtTime(0.045, now + i * 0.055);
            gain.gain.exponentialRampToValueAtTime(0.0008, now + i * 0.055 + 0.5);
            osc.connect(gain);
            gain.connect(ac.destination);
            osc.start(now + i * 0.055);
            osc.stop(now + i * 0.055 + 0.55);
        });
    }

    function playHitSound(power = 0.6) {
        const ac = ensureAudio();
        if (!ac) return;
        const now = ac.currentTime;
        const osc = ac.createOscillator();
        const gain = ac.createGain();
        osc.type = 'triangle';
        osc.frequency.setValueAtTime(160 + power * 140, now);
        osc.frequency.exponentialRampToValueAtTime(48, now + 0.08);
        gain.gain.setValueAtTime(0.14 * power, now);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.09);
        osc.connect(gain);
        gain.connect(ac.destination);
        osc.start(now);
        osc.stop(now + 0.095);
    }

    function playBoardBounce() {
        const ac = ensureAudio();
        if (!ac) return;
        const now = ac.currentTime;
        const osc = ac.createOscillator();
        const gain = ac.createGain();
        osc.type = 'sine';
        osc.frequency.setValueAtTime(112, now);
        osc.frequency.exponentialRampToValueAtTime(52, now + 0.06);
        gain.gain.setValueAtTime(0.065, now);
        gain.gain.exponentialRampToValueAtTime(0.001, now + 0.065);
        osc.connect(gain);
        gain.connect(ac.destination);
        osc.start(now);
        osc.stop(now + 0.07);
    }

    function playGoalHorn(isVictory = false) {
        const ac = ensureAudio();
        if (!ac) return;
        const now = ac.currentTime;
        const dur = isVictory ? 1.55 : 0.95;
        [146.8, 185.0, 220.0].forEach((freq) => {
            const osc = ac.createOscillator();
            const filter = ac.createBiquadFilter();
            const gain = ac.createGain();
            osc.type = 'sawtooth';
            osc.frequency.setValueAtTime(freq, now);
            filter.type = 'lowpass';
            filter.frequency.setValueAtTime(isVictory ? 780 : 620, now);
            gain.gain.setValueAtTime(0.001, now);
            gain.gain.linearRampToValueAtTime(0.07, now + 0.05);
            gain.gain.setValueAtTime(0.07, now + dur * 0.72);
            gain.gain.exponentialRampToValueAtTime(0.001, now + dur);
            osc.connect(filter);
            filter.connect(gain);
            gain.connect(ac.destination);
            osc.start(now);
            osc.stop(now + dur + 0.05);
        });
    }

    // --- 1. Build Hero-Scoped DOM Layers ---
    const scrimEl = document.createElement('div');
    scrimEl.className = 'hero-hockey-scrim';
    scrimEl.setAttribute('aria-hidden', 'true');

    const frostEl = document.createElement('div');
    frostEl.className = 'hero-hockey-frost';
    frostEl.setAttribute('aria-hidden', 'true');

    const canvas = document.createElement('canvas');
    canvas.className = 'hero-hockey-canvas';
    canvas.setAttribute('aria-label', 'Buz hokeyi animasyonu');
    const ctx = canvas.getContext('2d', { alpha: true });
    if (!ctx) return;

    const hudEl = document.createElement('div');
    hudEl.className = 'hero-hockey-hud';
    hudEl.innerHTML = `
        <div class="hero-hockey-score" title="İlk 3 gol kazanır">
            <span class="hero-hockey-dot team-a"></span>
            <span class="wdi-score-a">0</span>
            <span style="opacity:.45">:</span>
            <span class="wdi-score-b">0</span>
            <span class="hero-hockey-dot team-b"></span>
        </div>
        <button type="button" class="hero-hockey-btn play-cta wdi-play-btn">Oyna (#7)</button>
        <button type="button" class="hero-hockey-btn icon-btn wdi-sound-btn" title="Sesi Aç/Kapat" aria-label="Sesi Aç/Kapat">🔊</button>
        <button type="button" class="hero-hockey-btn close-cta wdi-close-btn">Oyunu Kapat</button>
    `;

    const toastEl = document.createElement('div');
    toastEl.className = 'hero-hockey-toast';
    toastEl.textContent = 'GOL!';

    const victoryEl = document.createElement('div');
    victoryEl.className = 'hero-hockey-victory';
    victoryEl.innerHTML = `
        <div class="hero-hockey-victory-kicker">Maç Sona Erdi · 3 Gol</div>
        <div class="hero-hockey-victory-title wdi-victory-title">YEŞİL TAKIM KAZANDI!</div>
        <div class="hero-hockey-victory-actions">
            <button type="button" class="hero-hockey-btn play-cta wdi-again-btn">Tekrar Oyna</button>
            <button type="button" class="hero-hockey-btn close-cta wdi-victory-close-btn">Oyunu Kapat</button>
        </div>
    `;

    const hintEl = document.createElement('div');
    hintEl.className = 'hero-hockey-hint';
    hintEl.innerHTML = `
        <span><kbd>W A S D</kbd> / <kbd>↑ ↓ ← →</kbd> Kay</span>
        <span>·</span>
        <span><kbd>Boşluk</kbd> / <kbd>Tık</kbd> Şut &amp; Müdahale</span>
        <span>·</span>
        <span><kbd>Shift</kbd> Sprint</span>
    `;

    heroSection.appendChild(scrimEl);
    heroSection.appendChild(frostEl);
    heroSection.appendChild(canvas);
    heroSection.appendChild(hudEl);
    heroSection.appendChild(toastEl);
    heroSection.appendChild(victoryEl);
    heroSection.appendChild(hintEl);

    const scoreAEl = hudEl.querySelector('.wdi-score-a');
    const scoreBEl = hudEl.querySelector('.wdi-score-b');
    const btnPlayToggle = hudEl.querySelector('.wdi-play-btn');
    const btnSound = hudEl.querySelector('.wdi-sound-btn');
    const btnClose = hudEl.querySelector('.wdi-close-btn');
    const victoryTitleEl = victoryEl.querySelector('.wdi-victory-title');
    const btnAgain = victoryEl.querySelector('.wdi-again-btn');
    const btnVictoryClose = victoryEl.querySelector('.wdi-victory-close-btn');

    // --- 2. Trigger Buttons (Desktop Attached Tab + Mobile Corner Badge) ---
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

    function syncSnowTriggerState() {
        const active = phase !== 'idle' && phase !== 'closing';
        snowTriggerBtn.classList.toggle('is-active', active);
        snowTriggerBtn.setAttribute('aria-pressed', active ? 'true' : 'false');
        snowTriggerBtn.title = active ? 'Hokey maçını kapat' : "Hero'yu dondur ve hokey maçını başlat";

        mobileSnowBtn.classList.toggle('is-hidden', active);
        mobileSnowBtn.setAttribute('aria-pressed', active ? 'true' : 'false');
    }

    function onSnowTriggerClick(e) {
        e.preventDefault();
        e.stopPropagation();
        ensureAudio();
        if (phase === 'idle' || phase === 'closing') {
            playThawChime();
            startHeroFreezeSequence();
        } else {
            closeEverything();
        }
    }

    function mountSnowTrigger() {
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

    snowTriggerBtn.addEventListener('click', onSnowTriggerClick);
    mobileSnowBtn.addEventListener('click', onSnowTriggerClick);

    // Keep the desktop snowflake button docked right after .profile-section / #login-btn when login.js swaps them
    const userControlsEl = document.querySelector('.user-controls');
    if (userControlsEl) {
        const userObserver = new MutationObserver(() => {
            mountSnowTrigger();
        });
        userObserver.observe(userControlsEl, { childList: true });
    }

    // --- 3. Hero Freeze & Hockey Engine ---
    // Phases: 'idle' | 'freezing' | 'hockey' | 'celebration' | 'closing'
    let phase = 'idle';
    let phaseTimer = 0;
    let freezeProgress = 0;
    let playersAlpha = 0;
    let flashWave = 0;
    let playerMode = false;
    let scoreA = 0;
    let scoreB = 0;
    let matchWinner = null;
    let goalPauseTimer = 0;
    let goalBannerTimer = 0;
    let goalLightTimer = 0;
    let goalLightSide = null;
    let celebratingTeam = null;
    let celebrationFireworkTimer = 0;
    let shakeIntensity = 0;

    let width = 0;
    let height = 0;
    let dpr = 1;
    let lastTime = 0;
    let rafId = null;
    let isHeroVisible = true;

    const keys = { up: false, down: false, left: false, right: false, sprint: false };
    let mouseX = 0;
    let mouseY = 0;
    let mouseActive = false;
    let chargingShot = false;
    let shotCharge = 0;
    let dashCooldown = 0;
    let userStamina = 1;

    // Touch / drag air-hockey state (mobile)
    let touchPointerId = null;
    let touchActive = false;
    let touchTargetX = 0;
    let touchTargetY = 0;
    let touchLastX = 0;
    let touchLastY = 0;
    let touchLastTs = 0;
    let touchVx = 0;
    let touchVy = 0;
    let touchDownTs = 0;

    function getRinkBounds() {
        const mobile = isMobileLayout();
        const padX = mobile ? 12 : Math.max(32, width * 0.042);
        const top = mobile ? 114 : Math.max(84, height * 0.12);
        const bottom = height - (mobile ? 44 : Math.max(38, height * 0.06));
        const h = Math.max(180, bottom - top);
        const w = Math.max(240, width - padX * 2);
        return {
            left: padX,
            right: width - padX,
            top,
            bottom,
            height: h,
            width: w,
            centerX: width / 2,
            centerY: top + h * 0.5
        };
    }

    let heroFerns = [];
    let heroCracks = [];
    let iceFacets = [];
    let mistBands = [];
    let iceSpray = [];
    let breathPuffs = [];
    let skateTrails = [];
    let goalSparkles = [];
    let puckTrail = [];

    function buildFernBranch(x, y, angle, length, depth, delay, out) {
        if (depth <= 0 || length < 10) return;
        const ex = x + Math.cos(angle) * length;
        const ey = y + Math.sin(angle) * length;
        out.push({ x1: x, y1: y, x2: ex, y2: ey, depth, delay });
        const branchCount = depth === 3 ? 3 : 2;
        for (let i = 1; i <= branchCount; i++) {
            const t = i / (branchCount + 0.5);
            const bx = x + (ex - x) * t;
            const by = y + (ey - y) * t;
            const subLen = length * (0.46 - t * 0.1);
            const spread = 0.48 + (Math.random() - 0.5) * 0.16;
            buildFernBranch(bx, by, angle + spread, subLen, depth - 1, delay + 0.07 + t * 0.08, out);
            buildFernBranch(bx, by, angle - spread, subLen, depth - 1, delay + 0.07 + t * 0.08, out);
        }
    }

    function generateFullHeroFrost() {
        heroFerns = [];
        heroCracks = [];
        iceFacets = [];
        mistBands = [];

        const diag = Math.hypot(width, height);
        const origins = [
            { x: 0, y: 0, a: Math.PI * 0.24, len: diag * 0.20 },
            { x: 0, y: 0, a: Math.PI * 0.40, len: diag * 0.14 },
            { x: width, y: 0, a: Math.PI * 0.76, len: diag * 0.22 },
            { x: width, y: 0, a: Math.PI * 0.60, len: diag * 0.15 },
            { x: 0, y: height, a: -Math.PI * 0.24, len: diag * 0.24 },
            { x: 0, y: height, a: -Math.PI * 0.10, len: diag * 0.16 },
            { x: width, y: height, a: -Math.PI * 0.76, len: diag * 0.24 },
            { x: width, y: height, a: -Math.PI * 0.90, len: diag * 0.17 },
            { x: width * 0.5, y: 0, a: Math.PI * 0.5 + (Math.random() - 0.5) * 0.28, len: height * 0.18 },
            { x: width * 0.28, y: height, a: -Math.PI * 0.5 + 0.2, len: height * 0.16 },
            { x: width * 0.72, y: height, a: -Math.PI * 0.5 - 0.2, len: height * 0.16 }
        ];
        origins.forEach((o, i) => {
            buildFernBranch(o.x, o.y, o.a, o.len, i < 8 ? 3 : 2, (i % 4) * 0.07, heroFerns);
        });

        for (let i = 0; i < 24; i++) {
            const edge = i % 4;
            let cx, cy, baseAng;
            if (edge === 0) { cx = Math.random() * width; cy = 0; baseAng = Math.PI * 0.5; }
            else if (edge === 1) { cx = width; cy = Math.random() * height; baseAng = Math.PI; }
            else if (edge === 2) { cx = Math.random() * width; cy = height; baseAng = -Math.PI * 0.5; }
            else { cx = 0; cy = Math.random() * height; baseAng = 0; }
            const pts = [{ x: cx, y: cy }];
            let ang = baseAng + (Math.random() - 0.5) * 0.7;
            const steps = 5 + Math.floor(Math.random() * 5);
            for (let s = 0; s < steps; s++) {
                const stepLen = 38 + Math.random() * 72;
                ang += (Math.random() - 0.5) * 0.65;
                cx += Math.cos(ang) * stepLen;
                cy += Math.sin(ang) * stepLen;
                pts.push({ x: cx, y: cy });
            }
            heroCracks.push({ pts, delay: Math.random() * 0.42, width: 0.7 + Math.random() * 1.15 });
        }

        for (let i = 0; i < 22; i++) {
            const cx = Math.random() * width;
            const cy = Math.random() * height;
            const r = 45 + Math.random() * 120;
            const sides = 5 + Math.floor(Math.random() * 3);
            const pts = [];
            for (let s = 0; s < sides; s++) {
                const a = (s / sides) * Math.PI * 2 + Math.random() * 0.35;
                const rr = r * (0.65 + Math.random() * 0.5);
                pts.push({ x: cx + Math.cos(a) * rr, y: cy + Math.sin(a) * rr });
            }
            const edgeDist = Math.min(cx, width - cx, cy, height - cy) / (Math.min(width, height) * 0.5);
            iceFacets.push({
                pts,
                alpha: 0.03 + (1 - Math.min(1, edgeDist)) * 0.075,
                delay: Math.min(0.65, edgeDist * 0.65 + Math.random() * 0.12)
            });
        }

        for (let i = 0; i < 6; i++) {
            mistBands.push({
                x: Math.random() * width,
                y: height * (0.15 + Math.random() * 0.75),
                w: 240 + Math.random() * 280,
                h: 55 + Math.random() * 85,
                speed: 14 + Math.random() * 20,
                alpha: 0.05 + Math.random() * 0.06
            });
        }
    }

    function spawnSpray(x, y, vx, vy, count = 5) {
        for (let i = 0; i < count; i++) {
            iceSpray.push({
                x, y,
                vx: -vx * 0.25 + (Math.random() - 0.5) * 62,
                vy: -Math.abs(vy) * 0.18 - 16 - Math.random() * 36,
                life: 0.38 + Math.random() * 0.28,
                maxLife: 0.66,
                r: 1.1 + Math.random() * 2.0
            });
        }
        if (iceSpray.length > 160) iceSpray.splice(0, iceSpray.length - 160);
    }

    function spawnBreath(x, y, facing) {
        breathPuffs.push({
            x: x + facing * 5, y: y - 16,
            vx: facing * (8 + Math.random() * 10),
            vy: -12 - Math.random() * 10,
            r: 2.2, life: 0.75, maxLife: 0.75
        });
        if (breathPuffs.length > 42) breathPuffs.shift();
    }

    function spawnCelebrationBurst(x, y, color, count = 38) {
        for (let i = 0; i < count; i++) {
            const ang = Math.random() * Math.PI * 2;
            const spd = 55 + Math.random() * 175;
            goalSparkles.push({
                x, y,
                vx: Math.cos(ang) * spd,
                vy: Math.sin(ang) * spd - 65,
                life: 1.0 + Math.random() * 0.85,
                maxLife: 1.85,
                color: i % 4 === 0 ? '#ffd54f' : (i % 3 === 0 ? '#7ce8ff' : (i % 2 === 0 ? color : '#ffffff')),
                size: 2.2 + Math.random() * 3.0
            });
        }
        if (goalSparkles.length > 260) goalSparkles.splice(0, goalSparkles.length - 260);
    }

    const puck = { x: 0, y: 0, vx: 0, vy: 0, owner: null, cooldown: 0, hot: 0 };
    let players = [];

    function createPlayers() {
        const r = getRinkBounds();
        const cy = r.centerY;
        const mobile = isMobileLayout();
        const leftG = r.left + (mobile ? 28 : 34);
        const rightG = r.right - (mobile ? 28 : 34);
        const spreadY = Math.min(mobile ? 64 : 76, r.height * 0.24);

        if (mobile) {
            // Compact 3v3 roster for clean mobile readability (keep user at players[1]!)
            players = [
                // Team A (Green)
                { id: 0, num: '1', team: 'A', role: 'goalie', x: leftG, y: cy, vx: 0, vy: 0, homeX: leftG, homeY: cy, stride: 0, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 1.4, jersey: '#16a34a', jerseyDark: '#0b5c28', accent: '#bbf7d0', pants: '#0f172a', helmet: '#f8fafc', visor: '#1ed760', skin: '#f6d5be', captain: false },
                { id: 1, num: '7', team: 'A', role: 'forward', x: r.centerX - r.width * 0.16, y: cy - spreadY * 0.4, vx: 0, vy: 0, homeX: r.centerX - r.width * 0.16, homeY: cy - spreadY * 0.4, stride: 1.1, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 0.9, jersey: '#1ed760', jerseyDark: '#15803d', accent: '#ffffff', pants: '#0f172a', helmet: '#0f172a', visor: '#7ce8ff', skin: '#f4ceb3', captain: true },
                { id: 2, num: '10', team: 'A', role: 'defender', x: r.left + r.width * 0.25, y: cy + spreadY * 0.65, vx: 0, vy: 0, homeX: r.left + r.width * 0.25, homeY: cy + spreadY * 0.65, stride: 2.3, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 2.0, jersey: '#1ed760', jerseyDark: '#15803d', accent: '#ffffff', pants: '#0f172a', helmet: '#f8fafc', visor: '#9be7ff', skin: '#e8b896', captain: false },
                // Team B (Pink)
                { id: 3, num: '30', team: 'B', role: 'goalie', x: rightG, y: cy, vx: 0, vy: 0, homeX: rightG, homeY: cy, stride: 0, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 1.2, jersey: '#e11d48', jerseyDark: '#9f1239', accent: '#ffe4ee', pants: '#111827', helmet: '#fff1f5', visor: '#ff4081', skin: '#f6d5be', captain: false },
                { id: 4, num: '9', team: 'B', role: 'forward', x: r.centerX + r.width * 0.16, y: cy + spreadY * 0.4, vx: 0, vy: 0, homeX: r.centerX + r.width * 0.16, homeY: cy + spreadY * 0.4, stride: 1.7, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 0.6, jersey: '#ff4081', jerseyDark: '#be123c', accent: '#ffffff', pants: '#111827', helmet: '#1f2937', visor: '#bae6fd', skin: '#f5cfb5', captain: true },
                { id: 5, num: '2', team: 'B', role: 'defender', x: r.right - r.width * 0.25, y: cy - spreadY * 0.65, vx: 0, vy: 0, homeX: r.right - r.width * 0.25, homeY: cy - spreadY * 0.65, stride: 0.8, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 2.3, jersey: '#ff4081', jerseyDark: '#be123c', accent: '#ffffff', pants: '#111827', helmet: '#fff1f5', visor: '#bae6fd', skin: '#d9a480', captain: false }
            ];
            resetFaceoff();
            return;
        }

        players = [
            // Team A (Green)
            { id: 0, num: '1', team: 'A', role: 'goalie', x: leftG, y: cy, vx: 0, vy: 0, homeX: leftG, homeY: cy, stride: 0, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 1.4, jersey: '#16a34a', jerseyDark: '#0b5c28', accent: '#bbf7d0', pants: '#0f172a', helmet: '#f8fafc', visor: '#1ed760', skin: '#f6d5be', captain: false },
            { id: 1, num: '7', team: 'A', role: 'forward', x: r.centerX - 115, y: cy - spreadY * 0.5, vx: 0, vy: 0, homeX: r.centerX - 105, homeY: cy - spreadY * 0.5, stride: 1.1, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 0.9, jersey: '#1ed760', jerseyDark: '#15803d', accent: '#ffffff', pants: '#0f172a', helmet: '#0f172a', visor: '#7ce8ff', skin: '#f4ceb3', captain: true },
            { id: 2, num: '10', team: 'A', role: 'forward', x: r.centerX - 70, y: cy + spreadY, vx: 0, vy: 0, homeX: r.centerX - 66, homeY: cy + spreadY, stride: 2.3, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 2.0, jersey: '#1ed760', jerseyDark: '#15803d', accent: '#ffffff', pants: '#0f172a', helmet: '#f8fafc', visor: '#9be7ff', skin: '#e8b896', captain: false },
            { id: 3, num: '4', team: 'A', role: 'defender', x: r.left + r.width * 0.23, y: cy + 8, vx: 0, vy: 0, homeX: r.left + r.width * 0.23, homeY: cy, stride: 0.4, facing: 1, stickSwing: 0, saveDive: 0, breathTimer: 1.7, jersey: '#16a34a', jerseyDark: '#0b5c28', accent: '#d1fae5', pants: '#0f172a', helmet: '#0f172a', visor: '#9be7ff', skin: '#f7d8c1', captain: false },
            // Team B (Pink)
            { id: 4, num: '30', team: 'B', role: 'goalie', x: rightG, y: cy, vx: 0, vy: 0, homeX: rightG, homeY: cy, stride: 0, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 1.2, jersey: '#e11d48', jerseyDark: '#9f1239', accent: '#ffe4ee', pants: '#111827', helmet: '#fff1f5', visor: '#ff4081', skin: '#f6d5be', captain: false },
            { id: 5, num: '9', team: 'B', role: 'forward', x: r.centerX + 115, y: cy + spreadY * 0.5, vx: 0, vy: 0, homeX: r.centerX + 105, homeY: cy + spreadY * 0.5, stride: 1.7, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 0.6, jersey: '#ff4081', jerseyDark: '#be123c', accent: '#ffffff', pants: '#111827', helmet: '#1f2937', visor: '#bae6fd', skin: '#f5cfb5', captain: true },
            { id: 6, num: '14', team: 'B', role: 'forward', x: r.centerX + 70, y: cy - spreadY, vx: 0, vy: 0, homeX: r.centerX + 66, homeY: cy - spreadY, stride: 0.8, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 2.3, jersey: '#ff4081', jerseyDark: '#be123c', accent: '#ffffff', pants: '#111827', helmet: '#fff1f5', visor: '#bae6fd', skin: '#d9a480', captain: false },
            { id: 7, num: '2', team: 'B', role: 'defender', x: r.right - r.width * 0.23, y: cy - 8, vx: 0, vy: 0, homeX: r.right - r.width * 0.23, homeY: cy, stride: 2.1, facing: -1, stickSwing: 0, saveDive: 0, breathTimer: 1.5, jersey: '#e11d48', jerseyDark: '#9f1239', accent: '#fce7f3', pants: '#111827', helmet: '#1f2937', visor: '#bae6fd', skin: '#f7d8c1', captain: false }
        ];
        resetFaceoff();
    }

    function getUserPlayer() {
        return players[1];
    }

    function resetFaceoff() {
        const r = getRinkBounds();
        puck.x = r.centerX;
        puck.y = r.centerY;
        puck.vx = (Math.random() > 0.5 ? 1 : -1) * (54 + Math.random() * 44);
        puck.vy = (Math.random() - 0.5) * 44;
        puck.owner = null;
        puck.cooldown = 0.24;
        puck.hot = 0;
        puckTrail = [];
        celebratingTeam = null;
        players.forEach((p) => {
            p.x = p.homeX; p.y = p.homeY;
            p.vx = 0; p.vy = 0;
            p.stickSwing = 0; p.saveDive = 0;
        });
    }

    function syncHeroVisualVars() {
        const p = freezeProgress;
        if (p > 0.004) {
            heroSection.classList.add('hero-hockey-active');
            heroSection.style.setProperty('--hero-media-brightness', (0.85 - p * 0.58).toFixed(3));
            heroSection.style.setProperty('--hero-media-saturate', (1 - p * 0.35).toFixed(3));
            heroSection.style.setProperty('--hero-text-blur', `${(p * (isMobileLayout() ? 3.5 : 6.0)).toFixed(2)}px`);
            heroSection.style.setProperty('--hero-text-opacity', Math.max(0.22, 1 - p * 0.76).toFixed(3));
            scrimEl.style.opacity = (p * 0.56).toFixed(3);
            frostEl.style.opacity = (p * 0.80).toFixed(3);
            if (isMobileLayout()) {
                frostEl.style.backdropFilter = 'none';
                frostEl.style.webkitBackdropFilter = 'none';
            } else {
                const glassBlur = (p * 2.4).toFixed(2);
                frostEl.style.backdropFilter = `blur(${glassBlur}px)`;
                frostEl.style.webkitBackdropFilter = `blur(${glassBlur}px)`;
            }
        } else {
            heroSection.classList.remove('hero-hockey-active');
            heroSection.style.removeProperty('--hero-media-brightness');
            heroSection.style.removeProperty('--hero-media-saturate');
            heroSection.style.removeProperty('--hero-text-blur');
            heroSection.style.removeProperty('--hero-text-opacity');
            scrimEl.style.opacity = '0';
            frostEl.style.opacity = '0';
            frostEl.style.backdropFilter = 'none';
            frostEl.style.webkitBackdropFilter = 'none';
        }
    }

    function updateHintText() {
        if (isMobileLayout()) {
            hintEl.innerHTML = '<span>Sürükle: Kay</span><span>·</span><span>Dokun / Hızlı Çek: Şut &amp; Müdahale</span>';
        } else {
            hintEl.innerHTML = `
                <span><kbd>W A S D</kbd> / <kbd>↑ ↓ ← →</kbd> Kay</span>
                <span>·</span>
                <span><kbd>Boşluk</kbd> / <kbd>Tık</kbd> Şut &amp; Müdahale</span>
                <span>·</span>
                <span><kbd>Shift</kbd> Sprint</span>
            `;
        }
    }

    function setPlayerMode(enabled) {
        playerMode = enabled;
        btnPlayToggle.textContent = playerMode ? 'Kontrol: Sen (#7)' : 'Oyna (#7)';
        btnPlayToggle.classList.toggle('active', playerMode);
        canvas.classList.toggle('playing', playerMode);
        updateHintText();
        hintEl.classList.toggle('show', playerMode && phase === 'hockey');
        if (!playerMode) {
            touchActive = false;
            touchPointerId = null;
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
        generateFullHeroFrost();
        createPlayers();
    }

    function startLoop() {
        if (rafId == null && isHeroVisible && !document.hidden && phase !== 'idle') {
            lastTime = 0;
            rafId = requestAnimationFrame(loop);
        }
    }

    function stopLoop() {
        if (rafId != null) {
            cancelAnimationFrame(rafId);
            rafId = null;
        }
    }

    function startHeroFreezeSequence() {
        resizeCanvas();
        scoreA = 0; scoreB = 0;
        scoreAEl.textContent = '0';
        scoreBEl.textContent = '0';
        matchWinner = null;
        celebratingTeam = null;
        goalPauseTimer = 0;
        goalLightTimer = 0;
        setPlayerMode(false);
        victoryEl.classList.remove('show');
        toastEl.classList.remove('show');
        phase = 'freezing';
        phaseTimer = 0;
        freezeProgress = 0.01;
        playersAlpha = 0;
        skateTrails = [];
        iceSpray = [];
        goalSparkles = [];
        resetFaceoff();
        hudEl.classList.add('visible');
        syncSnowTriggerState();
        syncHeroVisualVars();
        startLoop();
    }

    function restartMatchInIce() {
        scoreA = 0; scoreB = 0;
        scoreAEl.textContent = '0';
        scoreBEl.textContent = '0';
        matchWinner = null;
        celebratingTeam = null;
        goalPauseTimer = 0;
        goalLightTimer = 0;
        victoryEl.classList.remove('show');
        toastEl.classList.remove('show');
        phase = 'hockey';
        freezeProgress = 1;
        playersAlpha = 1;
        canvas.classList.add('interactive');
        resetFaceoff();
        hintEl.classList.toggle('show', playerMode);
    }

    function closeEverything() {
        phase = 'closing';
        setPlayerMode(false);
        victoryEl.classList.remove('show');
        toastEl.classList.remove('show');
        hudEl.classList.remove('visible');
        canvas.classList.remove('interactive');
        keys.up = keys.down = keys.left = keys.right = keys.sprint = false;
        chargingShot = false;
        shotCharge = 0;
        syncSnowTriggerState();
        startLoop();
    }

    function releaseUserAction() {
        const u = getUserPlayer();
        if (!u || !playerMode || phase !== 'hockey' || goalPauseTimer > 0) {
            chargingShot = false;
            shotCharge = 0;
            return;
        }
        const r = getRinkBounds();
        if (puck.owner === u) {
            let ang;
            if (mouseActive) {
                ang = Math.atan2(mouseY - u.y, mouseX - u.x);
            } else if (Math.hypot(u.vx, u.vy) > 18) {
                ang = Math.atan2(u.vy, u.vx);
            } else {
                ang = Math.atan2(r.centerY - u.y, r.right - 16 - u.x);
            }
            const power = 0.45 + shotCharge * 0.55;
            const speed = 260 + power * 235;
            puck.vx = Math.cos(ang) * speed;
            puck.vy = Math.sin(ang) * speed;
            puck.owner = null;
            puck.cooldown = 0.26;
            puck.hot = power;
            u.stickSwing = 1;
            u.facing = Math.cos(ang) >= 0 ? 1 : -1;
            shakeIntensity = Math.max(shakeIntensity, 2 + power * 4.5);
            spawnSpray(u.x + u.facing * 10, u.y + 6, -puck.vx * 0.5, -puck.vy * 0.5, 9);
            playHitSound(power);
        } else if (dashCooldown <= 0) {
            let dx = (keys.right ? 1 : 0) - (keys.left ? 1 : 0);
            let dy = (keys.down ? 1 : 0) - (keys.up ? 1 : 0);
            if (dx === 0 && dy === 0) { dx = puck.x - u.x; dy = puck.y - u.y; }
            const len = Math.hypot(dx, dy) || 1;
            u.vx += (dx / len) * 215;
            u.vy += (dy / len) * 215;
            u.stickSwing = 0.9;
            dashCooldown = 0.62;
            spawnSpray(u.x, u.y + 8, u.vx, u.vy, 8);
            playHitSound(0.45);
            if (Math.hypot(puck.x - u.x, puck.y - u.y) < 38) {
                puck.owner = u;
                puck.cooldown = 0.35;
                shakeIntensity = Math.max(shakeIntensity, 3);
            }
        }
        chargingShot = false;
        shotCharge = 0;
    }

    function handleGoalScored(team, goalX, goalY) {
        if (team === 'A') {
            scoreA++;
            scoreAEl.textContent = String(scoreA);
        } else {
            scoreB++;
            scoreBEl.textContent = String(scoreB);
        }

        celebratingTeam = team;
        goalLightSide = team === 'A' ? 'right' : 'left';
        shakeIntensity = 9;
        const col = team === 'A' ? '#1ed760' : '#ff4081';
        spawnCelebrationBurst(goalX, goalY, col, 48);

        if (scoreA >= WIN_SCORE || scoreB >= WIN_SCORE) {
            matchWinner = team;
            phase = 'celebration';
            goalLightTimer = 9999;
            hintEl.classList.remove('show');
            toastEl.classList.remove('show');
            victoryTitleEl.textContent = team === 'A'
                ? (playerMode ? `ŞAMPİYON SENSİN! (${scoreA} - ${scoreB})` : `YEŞİL TAKIM KAZANDI! (${scoreA} - ${scoreB})`)
                : `PEMBE TAKIM KAZANDI! (${scoreA} - ${scoreB})`;
            victoryTitleEl.style.color = team === 'A' ? '#69f0ae' : '#ff80ab';
            victoryEl.classList.add('show');
            playGoalHorn(true);
            return;
        }

        goalBannerTimer = 1.85;
        goalLightTimer = 1.95;
        goalPauseTimer = 1.7;
        toastEl.textContent = team === 'A' ? (playerMode ? 'GOL! SENİN TAKIMIN!' : 'GOL! YEŞİL TAKIM') : 'GOL! PEMBE TAKIM';
        toastEl.style.color = team === 'A' ? '#69f0ae' : '#ff80ab';
        toastEl.style.borderColor = team === 'A' ? 'rgba(30,215,96,0.75)' : 'rgba(255,64,129,0.75)';
        toastEl.classList.add('show');
        playGoalHorn(false);
    }

    function updateMist(dt) {
        for (const m of mistBands) {
            m.x += m.speed * dt;
            if (m.x - m.w > width) m.x = -m.w * 0.8;
        }
    }

    function updateCelebration(dt, elapsedSec) {
        const r = getRinkBounds();
        const winColor = matchWinner === 'A' ? '#1ed760' : '#ff4081';

        celebrationFireworkTimer -= dt;
        if (celebrationFireworkTimer <= 0) {
            const fx = r.left + 80 + Math.random() * Math.max(40, r.width - 160);
            const fy = r.top + 45 + Math.random() * Math.max(40, r.height * 0.55);
            spawnCelebrationBurst(fx, fy, winColor, 26);
            celebrationFireworkTimer = 0.72 + Math.random() * 0.65;
        }

        let winIdx = 0;
        for (const p of players) {
            if (p.team === matchWinner) {
                const ang = elapsedSec * 1.45 + winIdx * (Math.PI * 0.5);
                const rx = Math.min(130, r.width * 0.22);
                const ry = Math.min(72, r.height * 0.24);
                const tx = r.centerX + Math.cos(ang) * rx;
                const ty = r.centerY + Math.sin(ang) * ry;
                p.vx = (tx - p.x) * 3.8;
                p.vy = (ty - p.y) * 3.8;
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                p.facing = p.vx >= 0 ? 1 : -1;
                p.stride += dt * 11;
                if (Math.random() < 0.35) {
                    skateTrails.push({
                        x: p.x, y: p.y + 9, x2: p.x - p.vx * 0.03, y2: p.y + 9 - p.vy * 0.03,
                        life: 1.0, color: matchWinner === 'A' ? '120,255,175' : '255,140,185'
                    });
                    if (skateTrails.length > 260) skateTrails.shift();
                }
                winIdx++;
            } else {
                p.vx *= 0.92; p.vy *= 0.92;
                p.x += p.vx * dt; p.y += p.vy * dt;
            }
        }

        for (let i = goalSparkles.length - 1; i >= 0; i--) {
            const s = goalSparkles[i];
            s.x += s.vx * dt; s.y += s.vy * dt; s.vy += 145 * dt; s.life -= dt;
            if (s.life <= 0) goalSparkles.splice(i, 1);
        }
        for (let i = skateTrails.length - 1; i >= 0; i--) {
            skateTrails[i].life -= dt * 0.38;
            if (skateTrails[i].life <= 0) skateTrails.splice(i, 1);
        }
    }

    function updateHockey(dt, elapsedSec) {
        const r = getRinkBounds();
        const goalHalfH = isMobileLayout() ? Math.min(48, r.height * 0.22) : Math.min(44, r.height * 0.19);
        const goalYTop = r.centerY - goalHalfH;
        const goalYBot = r.centerY + goalHalfH;
        const goalLeftX = r.left + 16;
        const goalRightX = r.right - 16;

        if (goalBannerTimer > 0) {
            goalBannerTimer -= dt;
            if (goalBannerTimer <= 0) toastEl.classList.remove('show');
        }
        if (goalLightTimer > 0) goalLightTimer = Math.max(0, goalLightTimer - dt);
        if (dashCooldown > 0) dashCooldown = Math.max(0, dashCooldown - dt);
        if (chargingShot) shotCharge = Math.min(1, shotCharge + dt * 1.45);
        if (puck.hot > 0) puck.hot = Math.max(0, puck.hot - dt * 0.9);

        for (let i = goalSparkles.length - 1; i >= 0; i--) {
            const s = goalSparkles[i];
            s.x += s.vx * dt; s.y += s.vy * dt; s.vy += 175 * dt; s.life -= dt;
            if (s.life <= 0) goalSparkles.splice(i, 1);
        }
        for (let i = breathPuffs.length - 1; i >= 0; i--) {
            const b = breathPuffs[i];
            b.x += b.vx * dt; b.y += b.vy * dt; b.r += dt * 7.5; b.life -= dt;
            if (b.life <= 0) breathPuffs.splice(i, 1);
        }

        if (goalPauseTimer > 0) {
            goalPauseTimer -= dt;
            for (const p of players) {
                if (p.team === celebratingTeam) p.stride += dt * 11.5;
            }
            if (goalPauseTimer <= 0) resetFaceoff();
            return;
        }

        if (puck.cooldown > 0) puck.cooldown -= dt;

        const chaser = { A: null, B: null };
        const bestDist = { A: Infinity, B: Infinity };
        for (const p of players) {
            if (p.role === 'goalie') continue;
            if (playerMode && p.id === 1) continue;
            const d = Math.hypot(puck.x - p.x, puck.y - p.y);
            if (d < bestDist[p.team]) { bestDist[p.team] = d; chaser[p.team] = p; }
        }

        for (const p of players) {
            if (p.stickSwing > 0) p.stickSwing = Math.max(0, p.stickSwing - dt * 3.6);
            if (p.saveDive > 0) p.saveDive = Math.max(0, p.saveDive - dt * 2.8);

            p.breathTimer -= dt;
            if (p.breathTimer <= 0) {
                spawnBreath(p.x, p.y, p.facing);
                p.breathTimer = 1.6 + Math.random() * 2.2;
            }

            const isUser = playerMode && p.id === 1;
            const oldVx = p.vx;

            if (isUser) {
                if (touchActive) {
                    const dx = touchTargetX - p.x;
                    const dy = touchTargetY - p.y;
                    const dist = Math.hypot(dx, dy);
                    const maxSpd = 160;
                    const desiredVx = dist > 3 ? (dx / dist) * Math.min(maxSpd, dist * 3.8) : 0;
                    const desiredVy = dist > 3 ? (dy / dist) * Math.min(maxSpd, dist * 3.8) : 0;
                    p.vx += (desiredVx - p.vx) * Math.min(1, dt * 4.5);
                    p.vy += (desiredVy - p.vy) * Math.min(1, dt * 4.5);
                    userStamina = Math.min(1, userStamina + dt * 0.25);
                } else {
                    const ix = (keys.right ? 1 : 0) - (keys.left ? 1 : 0);
                    const iy = (keys.down ? 1 : 0) - (keys.up ? 1 : 0);
                    const isMoving = ix !== 0 || iy !== 0;
                    const sprinting = keys.sprint && userStamina > 0.08 && isMoving;
                    if (sprinting) userStamina = Math.max(0, userStamina - dt * 0.42);
                    else userStamina = Math.min(1, userStamina + dt * 0.25);

                    const maxSpd = sprinting ? 235 : 172;
                    if (isMoving) {
                        const len = Math.hypot(ix, iy);
                        p.vx += ((ix / len) * maxSpd - p.vx) * Math.min(1, dt * 6.2);
                        p.vy += ((iy / len) * maxSpd - p.vy) * Math.min(1, dt * 6.2);
                    } else {
                        const glide = Math.pow(0.16, dt);
                        p.vx *= glide; p.vy *= glide;
                    }
                }
            } else {
                let tx = p.homeX;
                let ty = p.homeY;
                let maxSpeed = p.role === 'forward' ? 142 : (p.role === 'defender' ? 112 : 102);

                if (p.role === 'goalie') {
                    tx = p.team === 'A' ? r.left + 34 : r.right - 34;
                    ty = Math.max(goalYTop + 6, Math.min(goalYBot - 6, puck.y));
                } else if (puck.owner === p) {
                    tx = p.team === 'A' ? goalRightX - 40 : goalLeftX + 40;
                    ty = r.centerY + Math.sin(elapsedSec * 2.3 + p.id) * Math.min(48, r.height * 0.22);
                    maxSpeed = 128;

                    const u = getUserPlayer();
                    if (playerMode && p.team === 'A' && u && Math.random() < dt * 2.2) {
                        const ang = Math.atan2(u.y - p.y, u.x - p.x);
                        puck.vx = Math.cos(ang) * 245; puck.vy = Math.sin(ang) * 245;
                        puck.owner = null; puck.cooldown = 0.25; p.stickSwing = 0.9;
                        playHitSound(0.45);
                    } else {
                        const distGoal = Math.abs(p.x - (p.team === 'A' ? goalRightX : goalLeftX));
                        if (distGoal < Math.min(310, r.width * 0.36) && Math.random() < dt * 1.9) {
                            const shootX = p.team === 'A' ? goalRightX : goalLeftX;
                            const shootY = r.centerY + (Math.random() - 0.5) * goalHalfH * 1.65;
                            const ang = Math.atan2(shootY - p.y, shootX - p.x);
                            const shotSpeed = 270 + Math.random() * 105;
                            puck.vx = Math.cos(ang) * shotSpeed; puck.vy = Math.sin(ang) * shotSpeed;
                            puck.owner = null; puck.cooldown = 0.28; puck.hot = 0.58; p.stickSwing = 1;
                            spawnSpray(p.x + p.facing * 10, p.y + 6, -p.vx, -p.vy, 7);
                            playHitSound(0.6);
                        } else if (Math.random() < dt * 0.55) {
                            const mates = players.filter(m => m.team === p.team && m.id !== p.id && m.role !== 'goalie');
                            if (mates.length) {
                                const mate = mates[Math.floor(Math.random() * mates.length)];
                                const ang = Math.atan2(mate.y - p.y, mate.x - p.x);
                                puck.vx = Math.cos(ang) * 215; puck.vy = Math.sin(ang) * 215;
                                puck.owner = null; puck.cooldown = 0.25; p.stickSwing = 0.85;
                                playHitSound(0.4);
                            }
                        }
                    }
                } else if (chaser[p.team] === p) {
                    tx = puck.x; ty = puck.y;
                } else {
                    const driftX = (puck.x - r.centerX) * (p.role === 'defender' ? 0.25 : 0.48);
                    const driftY = Math.sin(elapsedSec * 1.45 + p.id * 1.6) * 22;
                    tx = Math.max(r.left + 52, Math.min(r.right - 52, p.homeX + driftX));
                    ty = Math.max(r.top + 26, Math.min(r.bottom - 20, p.homeY + driftY));
                }

                const dx = tx - p.x;
                const dy = ty - p.y;
                const dist = Math.hypot(dx, dy);
                const desiredVx = dist > 2 ? (dx / dist) * Math.min(maxSpeed, dist * 3.1) : 0;
                const desiredVy = dist > 2 ? (dy / dist) * Math.min(maxSpeed, dist * 3.1) : 0;
                const steer = p.role === 'goalie' ? 6.5 : 3.2;
                p.vx += (desiredVx - p.vx) * Math.min(1, dt * steer);
                p.vy += (desiredVy - p.vy) * Math.min(1, dt * steer);
            }

            if (Math.abs(oldVx - p.vx) > 40 && Math.random() < 0.45) {
                spawnSpray(p.x, p.y + 8, oldVx, p.vy, 4);
            }

            p.x += p.vx * dt; p.y += p.vy * dt;
            p.x = Math.max(r.left + 22, Math.min(r.right - 22, p.x));
            p.y = Math.max(r.top + 22, Math.min(r.bottom - 18, p.y));

            const speed = Math.hypot(p.vx, p.vy);
            if (speed > 10) {
                p.stride += dt * (4.4 + speed * 0.06);
                p.facing = p.role === 'goalie' ? (p.team === 'A' ? 1 : -1) : (p.vx >= 0 ? 1 : -1);
                if (Math.random() < 0.48) {
                    skateTrails.push({
                        x: p.x, y: p.y + 9, x2: p.x - p.vx * 0.032, y2: p.y + 9 - p.vy * 0.032,
                        life: 1.0, color: isUser ? '124,232,255' : (p.team === 'A' ? '220,255,235' : '255,220,235')
                    });
                    if (skateTrails.length > 280) skateTrails.shift();
                }
            }
        }

        if (puck.owner) {
            const o = puck.owner;
            const dribble = Math.sin(elapsedSec * 9.5 + o.id) * 2.2;
            puck.x = o.x + o.facing * 15 + dribble;
            puck.y = o.y + 8;
            puck.vx = o.vx; puck.vy = o.vy;

            if (puck.cooldown <= 0) {
                for (const p of players) {
                    if (p.team !== o.team && p.role !== 'goalie' && Math.hypot(p.x - puck.x, p.y - puck.y) < 18) {
                        puck.owner = p; puck.cooldown = 0.38;
                        spawnSpray(puck.x, puck.y, p.vx, p.vy, 5);
                        playHitSound(0.35);
                        break;
                    }
                }
            }
        } else {
            puck.x += puck.vx * dt; puck.y += puck.vy * dt;
            const drag = Math.pow(0.58, dt);
            puck.vx *= drag; puck.vy *= drag;

            if (Math.hypot(puck.vx, puck.vy) > 90) {
                puckTrail.push({ x: puck.x, y: puck.y, life: 0.35, maxLife: 0.35, hot: puck.hot });
                if (puckTrail.length > 24) puckTrail.shift();
            }

            if (puck.y < r.top + 10) { puck.y = r.top + 10; puck.vy = Math.abs(puck.vy) * 0.84; playBoardBounce(); }
            else if (puck.y > r.bottom - 10) { puck.y = r.bottom - 10; puck.vy = -Math.abs(puck.vy) * 0.84; playBoardBounce(); }

            if (puck.x <= goalLeftX && puck.y >= goalYTop && puck.y <= goalYBot) {
                handleGoalScored('B', goalLeftX + 10, puck.y);
                return;
            } else if (puck.x >= goalRightX && puck.y >= goalYTop && puck.y <= goalYBot) {
                handleGoalScored('A', goalRightX - 10, puck.y);
                return;
            }

            if (puck.x < r.left + 10) { puck.x = r.left + 10; puck.vx = Math.abs(puck.vx) * 0.82; playBoardBounce(); }
            else if (puck.x > r.right - 10) { puck.x = r.right - 10; puck.vx = -Math.abs(puck.vx) * 0.82; playBoardBounce(); }

            if (puck.cooldown <= 0) {
                for (const p of players) {
                    const d = Math.hypot(p.x - puck.x, p.y - puck.y);
                    if (p.role === 'goalie' && d < 20) {
                        puck.vx = (p.team === 'A' ? 1 : -1) * (170 + Math.random() * 65);
                        puck.vy = (Math.random() - 0.5) * 95;
                        puck.cooldown = 0.3; p.saveDive = 1;
                        spawnSpray(puck.x, puck.y, -puck.vx, -puck.vy, 8);
                        playHitSound(0.65);
                        break;
                    } else if (d < (playerMode && p.id === 1 ? 24 : 19)) {
                        puck.owner = p; puck.cooldown = 0.26;
                        break;
                    }
                }
            }
        }

        for (let i = puckTrail.length - 1; i >= 0; i--) {
            puckTrail[i].life -= dt;
            if (puckTrail[i].life <= 0) puckTrail.splice(i, 1);
        }
        for (let i = skateTrails.length - 1; i >= 0; i--) {
            skateTrails[i].life -= dt * 0.42;
            if (skateTrails[i].life <= 0) skateTrails.splice(i, 1);
        }
        for (let i = iceSpray.length - 1; i >= 0; i--) {
            const sp = iceSpray[i];
            sp.x += sp.vx * dt; sp.y += sp.vy * dt; sp.vy += 95 * dt; sp.life -= dt;
            if (sp.life <= 0) iceSpray.splice(i, 1);
        }
    }

    // --- Drawing Layers ---
    function drawStadiumSpotlights(progress, elapsedSec) {
        if (progress <= 0.15) return;
        const a = Math.min(1, (progress - 0.15) / 0.85);
        const r = getRinkBounds();
        const isVictory = phase === 'celebration';
        const winRgb = matchWinner === 'B' ? '255, 64, 129' : '30, 215, 96';
        ctx.save();
        const beams = [
            { sx: width * 0.22, ex: r.centerX - r.width * 0.18 + Math.sin(elapsedSec * (isVictory ? 2.1 : 0.45)) * (isVictory ? 120 : 48), col: isVictory ? winRgb : primaryRgb },
            { sx: width * 0.78, ex: r.centerX + r.width * 0.18 + Math.cos(elapsedSec * (isVictory ? 1.8 : 0.38)) * (isVictory ? 120 : 48), col: isVictory ? winRgb : '124, 232, 255' }
        ];
        beams.forEach((b) => {
            const grad = ctx.createLinearGradient(b.sx, 0, b.ex, r.bottom);
            grad.addColorStop(0, `rgba(${b.col}, ${(isVictory ? 0.16 : 0.09) * a})`);
            grad.addColorStop(0.6, `rgba(${b.col}, ${(isVictory ? 0.07 : 0.04) * a})`);
            grad.addColorStop(1, `rgba(${b.col}, 0)`);
            ctx.fillStyle = grad;
            ctx.beginPath();
            ctx.moveTo(b.sx - 30, 0); ctx.lineTo(b.sx + 30, 0);
            ctx.lineTo(b.ex + 185, r.bottom); ctx.lineTo(b.ex - 185, r.bottom);
            ctx.closePath();
            ctx.fill();
        });
        ctx.restore();
    }

    function drawFullHeroFreeze(progress, elapsedSec) {
        if (progress <= 0.005) return;
        ctx.save();
        const edgeDepthX = width * 0.58 * progress;
        const edgeDepthY = height * 0.58 * progress;
        const edgeA = Math.min(0.42, 0.26 * progress);

        const topG = ctx.createLinearGradient(0, 0, 0, edgeDepthY);
        topG.addColorStop(0, `rgba(210, 243, 255, ${edgeA})`);
        topG.addColorStop(0.55, `rgba(145, 214, 250, ${edgeA * 0.36})`);
        topG.addColorStop(1, 'rgba(145, 214, 250, 0)');
        ctx.fillStyle = topG; ctx.fillRect(0, 0, width, edgeDepthY);

        const botG = ctx.createLinearGradient(0, height, 0, height - edgeDepthY * 1.15);
        botG.addColorStop(0, `rgba(215, 245, 255, ${edgeA * 1.15})`);
        botG.addColorStop(0.55, `rgba(150, 218, 252, ${edgeA * 0.45})`);
        botG.addColorStop(1, 'rgba(150, 218, 252, 0)');
        ctx.fillStyle = botG; ctx.fillRect(0, height - edgeDepthY * 1.15, width, edgeDepthY * 1.15);

        const leftG = ctx.createLinearGradient(0, 0, edgeDepthX, 0);
        leftG.addColorStop(0, `rgba(205, 240, 255, ${edgeA * 0.9})`);
        leftG.addColorStop(1, 'rgba(145, 214, 250, 0)');
        ctx.fillStyle = leftG; ctx.fillRect(0, 0, edgeDepthX, height);

        const rightG = ctx.createLinearGradient(width, 0, width - edgeDepthX, 0);
        rightG.addColorStop(0, `rgba(205, 240, 255, ${edgeA * 0.95})`);
        rightG.addColorStop(1, 'rgba(145, 214, 250, 0)');
        ctx.fillStyle = rightG; ctx.fillRect(width - edgeDepthX, 0, edgeDepthX, height);

        for (const f of iceFacets) {
            const local = Math.max(0, Math.min(1, (progress - f.delay) / 0.45));
            if (local <= 0) continue;
            ctx.fillStyle = `rgba(205, 242, 255, ${f.alpha * local})`;
            ctx.strokeStyle = `rgba(235, 252, 255, ${f.alpha * 0.85 * local})`;
            ctx.lineWidth = 0.7;
            ctx.beginPath();
            ctx.moveTo(f.pts[0].x, f.pts[0].y);
            for (let i = 1; i < f.pts.length; i++) ctx.lineTo(f.pts[i].x, f.pts[i].y);
            ctx.closePath(); ctx.fill(); ctx.stroke();
        }

        for (const m of mistBands) {
            const mg = ctx.createRadialGradient(m.x, m.y, 10, m.x, m.y, m.w * 0.5);
            mg.addColorStop(0, `rgba(220, 246, 255, ${m.alpha * progress})`);
            mg.addColorStop(1, 'rgba(220, 246, 255, 0)');
            ctx.fillStyle = mg;
            ctx.beginPath(); ctx.ellipse(m.x, m.y, m.w * 0.5, m.h * 0.5, 0, 0, Math.PI * 2); ctx.fill();
        }

        for (const c of heroCracks) {
            const local = Math.max(0, Math.min(1, (progress - c.delay) / 0.5));
            if (local <= 0) continue;
            ctx.strokeStyle = `rgba(235, 252, 255, ${0.34 * local})`;
            ctx.lineWidth = c.width;
            ctx.beginPath();
            const segCount = c.pts.length - 1;
            const exact = segCount * local;
            const fullSegs = Math.floor(exact);
            const frac = exact - fullSegs;
            ctx.moveTo(c.pts[0].x, c.pts[0].y);
            for (let i = 1; i <= fullSegs; i++) ctx.lineTo(c.pts[i].x, c.pts[i].y);
            if (fullSegs < segCount) {
                const p0 = c.pts[fullSegs], p1 = c.pts[fullSegs + 1];
                ctx.lineTo(p0.x + (p1.x - p0.x) * frac, p0.y + (p1.y - p0.y) * frac);
            }
            ctx.stroke();
        }

        for (const f of heroFerns) {
            const local = Math.max(0, Math.min(1, (progress - f.delay) / 0.48));
            if (local <= 0) continue;
            const a = (f.depth === 3 ? 0.56 : f.depth === 2 ? 0.4 : 0.28) * local;
            ctx.strokeStyle = `rgba(232, 250, 255, ${a})`;
            ctx.lineWidth = f.depth === 3 ? 1.5 : f.depth === 2 ? 1.0 : 0.65;
            ctx.beginPath();
            ctx.moveTo(f.x1, f.y1);
            ctx.lineTo(f.x1 + (f.x2 - f.x1) * local, f.y1 + (f.y2 - f.y1) * local);
            ctx.stroke();
        }

        if (flashWave > 0.01) {
            const sweepX = (1 - flashWave) * (width + 420) - 210;
            const fg = ctx.createLinearGradient(sweepX - 180, 0, sweepX + 180, 0);
            fg.addColorStop(0, 'rgba(255,255,255,0)');
            fg.addColorStop(0.5, `rgba(235, 252, 255, ${flashWave * 0.30})`);
            fg.addColorStop(1, 'rgba(255,255,255,0)');
            ctx.fillStyle = fg; ctx.fillRect(0, 0, width, height);
        }

        const sheenX = ((elapsedSec * 78) % (width + 320)) - 160;
        const sg = ctx.createLinearGradient(sheenX - 95, 0, sheenX + 95, 0);
        sg.addColorStop(0, 'rgba(255,255,255,0)');
        sg.addColorStop(0.5, `rgba(230,248,255,${0.055 * progress})`);
        sg.addColorStop(1, 'rgba(255,255,255,0)');
        ctx.fillStyle = sg; ctx.fillRect(0, 0, width, height);

        ctx.restore();
    }

    function drawRinkMarkings(progress, elapsedSec) {
        if (progress <= 0.3) return;
        const r = getRinkBounds();
        const radius = Math.min(44, r.height * 0.16);
        const lineAlpha = Math.max(0, (progress - 0.3) / 0.7);

        ctx.save();
        ctx.beginPath();
        ctx.roundRect(r.left, r.top, r.width, r.height, radius);
        ctx.clip();

        const rg = ctx.createLinearGradient(r.left, r.top, r.left, r.bottom);
        rg.addColorStop(0, `rgba(210, 242, 255, ${0.12 * lineAlpha})`);
        rg.addColorStop(0.45, `rgba(225, 247, 255, ${0.19 * lineAlpha})`);
        rg.addColorStop(1, `rgba(165, 222, 250, ${0.25 * lineAlpha})`);
        ctx.fillStyle = rg; ctx.fillRect(r.left, r.top, r.width, r.height);

        const poolL = ctx.createRadialGradient(r.centerX - r.width * 0.22, r.centerY, 8, r.centerX - r.width * 0.22, r.centerY, r.width * 0.24);
        poolL.addColorStop(0, `rgba(255,255,255,${0.11 * lineAlpha})`);
        poolL.addColorStop(1, 'rgba(255,255,255,0)');
        ctx.fillStyle = poolL; ctx.fillRect(r.left, r.top, r.width, r.height);

        const poolR = ctx.createRadialGradient(r.centerX + r.width * 0.22, r.centerY, 8, r.centerX + r.width * 0.22, r.centerY, r.width * 0.24);
        poolR.addColorStop(0, `rgba(255,255,255,${0.11 * lineAlpha})`);
        poolR.addColorStop(1, 'rgba(255,255,255,0)');
        ctx.fillStyle = poolR; ctx.fillRect(r.left, r.top, r.width, r.height);

        ctx.strokeStyle = `rgba(255, 76, 108, ${0.46 * lineAlpha})`;
        ctx.lineWidth = 2.8;
        ctx.beginPath(); ctx.moveTo(r.centerX, r.top); ctx.lineTo(r.centerX, r.bottom); ctx.stroke();

        ctx.strokeStyle = `rgba(82, 168, 255, ${0.42 * lineAlpha})`;
        ctx.lineWidth = 2.2;
        const blueOff = r.width * 0.21;
        ctx.beginPath();
        ctx.moveTo(r.centerX - blueOff, r.top); ctx.lineTo(r.centerX - blueOff, r.bottom);
        ctx.moveTo(r.centerX + blueOff, r.top); ctx.lineTo(r.centerX + blueOff, r.bottom);
        ctx.stroke();

        const fcRx = Math.min(72, r.width * 0.085);
        const fcRy = Math.min(54, r.height * 0.18);
        ctx.strokeStyle = `rgba(82, 168, 255, ${0.42 * lineAlpha})`;
        ctx.lineWidth = 1.8;
        ctx.beginPath(); ctx.ellipse(r.centerX, r.centerY, fcRx, fcRy, 0, 0, Math.PI * 2); ctx.stroke();

        ctx.fillStyle = `rgba(${primaryRgb}, ${0.13 * lineAlpha})`;
        ctx.beginPath(); ctx.ellipse(r.centerX, r.centerY, fcRx * 0.62, fcRy * 0.62, 0, 0, Math.PI * 2); ctx.fill();

        ctx.fillStyle = `rgba(255, 76, 108, ${0.65 * lineAlpha})`;
        ctx.beginPath(); ctx.ellipse(r.centerX, r.centerY, 5.4, 3.8, 0, 0, Math.PI * 2); ctx.fill();

        const creaseR = Math.min(44, r.height * 0.18);
        ctx.fillStyle = `rgba(82, 168, 255, ${0.22 * lineAlpha})`;
        ctx.strokeStyle = `rgba(255, 76, 108, ${0.45 * lineAlpha})`;
        ctx.lineWidth = 1.2;
        ctx.beginPath(); ctx.arc(r.left + 16, r.centerY, creaseR, -Math.PI / 2, Math.PI / 2); ctx.fill(); ctx.stroke();
        ctx.beginPath(); ctx.arc(r.right - 16, r.centerY, creaseR, Math.PI / 2, -Math.PI / 2); ctx.fill(); ctx.stroke();

        for (const t of skateTrails) {
            ctx.strokeStyle = `rgba(${t.color}, ${t.life * 0.42})`;
            ctx.lineWidth = 0.95;
            ctx.beginPath();
            ctx.moveTo(t.x, t.y - 1.5); ctx.lineTo(t.x2, t.y2 - 1.5);
            ctx.moveTo(t.x, t.y + 1.5); ctx.lineTo(t.x2, t.y2 + 1.5);
            ctx.stroke();
        }
        ctx.restore();

        ctx.save();
        const isLit = goalLightTimer > 0 || phase === 'celebration';
        const goalPulse = isLit ? 0.5 + 0.5 * Math.sin(elapsedSec * (phase === 'celebration' ? 10 : 24)) : 0;
        ctx.beginPath();
        ctx.roundRect(r.left, r.top, r.width, r.height, radius);
        ctx.strokeStyle = isLit
            ? (celebratingTeam === 'A' ? `rgba(30, 215, 96, ${0.55 + goalPulse * 0.45})` : `rgba(255, 64, 129, ${0.55 + goalPulse * 0.45})`)
            : `rgba(218, 246, 255, ${0.50 * lineAlpha})`;
        ctx.lineWidth = isLit ? 2.5 : 1.6;
        ctx.shadowColor = isLit
            ? (celebratingTeam === 'A' ? '#1ed760' : '#ff4081')
            : `rgba(${primaryRgb}, ${0.32 * lineAlpha})`;
        ctx.shadowBlur = isLit ? 24 : 16;
        ctx.stroke();
        ctx.restore();
    }

    function drawGoals(alpha, elapsedSec) {
        if (alpha <= 0.01) return;
        const r = getRinkBounds();
        const goalHalfH = isMobileLayout() ? Math.min(48, r.height * 0.22) : Math.min(44, r.height * 0.19);
        const top = r.centerY - goalHalfH;
        const bot = r.centerY + goalHalfH;

        ctx.save();
        ctx.globalAlpha = alpha;
        const drawNet = (x, dir, side) => {
            const depth = 15 * dir;
            ctx.fillStyle = 'rgba(255,255,255,0.16)';
            ctx.beginPath();
            ctx.moveTo(x, top); ctx.lineTo(x + depth, top + 5);
            ctx.lineTo(x + depth, bot - 5); ctx.lineTo(x, bot);
            ctx.closePath(); ctx.fill();

            ctx.strokeStyle = 'rgba(255,255,255,0.42)';
            ctx.lineWidth = 0.85;
            for (let y = top + 8; y < bot - 2; y += 8) {
                ctx.beginPath(); ctx.moveTo(x, y); ctx.lineTo(x + depth, y); ctx.stroke();
            }
            ctx.strokeStyle = '#ff4b5c';
            ctx.lineWidth = 2.8;
            ctx.beginPath();
            ctx.moveTo(x, top); ctx.lineTo(x + depth, top + 5);
            ctx.lineTo(x + depth, bot - 5); ctx.lineTo(x, bot);
            ctx.stroke();

            const lampX = x + depth + 7 * dir;
            const lampY = r.centerY;
            const isLit = (goalLightTimer > 0 && goalLightSide === side) || phase === 'celebration';
            if (isLit) {
                const pulse = 0.65 + 0.35 * Math.sin(elapsedSec * (phase === 'celebration' ? 12 : 28));
                const lg = ctx.createRadialGradient(lampX, lampY, 2, lampX, lampY, 48 * pulse);
                lg.addColorStop(0, 'rgba(255, 60, 80, 0.95)');
                lg.addColorStop(0.45, 'rgba(255, 45, 70, 0.35)');
                lg.addColorStop(1, 'rgba(255, 45, 70, 0)');
                ctx.fillStyle = lg;
                ctx.beginPath(); ctx.arc(lampX, lampY, 48 * pulse, 0, Math.PI * 2); ctx.fill();
            }
            ctx.fillStyle = isLit ? '#ff3b4e' : 'rgba(255, 75, 92, 0.35)';
            ctx.beginPath(); ctx.arc(lampX, lampY, isLit ? 4.4 : 2.6, 0, Math.PI * 2); ctx.fill();
        };
        drawNet(r.left + 16, -1, 'left');
        drawNet(r.right - 16, 1, 'right');
        ctx.restore();
    }

    function drawPlayerReflection(p, alpha) {
        ctx.save();
        ctx.globalAlpha = alpha * 0.16;
        ctx.translate(p.x, p.y + 18);
        ctx.scale(1.18, -0.52);
        ctx.fillStyle = p.jersey;
        ctx.beginPath(); ctx.roundRect(-5.5, -10, 11, 14, 4); ctx.fill();
        ctx.fillStyle = p.helmet;
        ctx.beginPath(); ctx.arc(0, -13, 4, 0, Math.PI * 2); ctx.fill();
        ctx.restore();
    }

    function drawPlayer(p, alpha, elapsedSec) {
        const isGoalie = p.role === 'goalie';
        const isUser = playerMode && p.id === 1 && phase === 'hockey';
        const isCelebrating = (celebratingTeam === p.team && goalPauseTimer > 0) || (phase === 'celebration' && matchWinner === p.team);
        const f = p.facing;
        const lean = isGoalie ? 0 : Math.max(-0.24, Math.min(0.24, p.vx / 460));
        const swing = isCelebrating ? Math.sin(p.stride * 1.4) * 0.45 : Math.sin(p.stride);
        const bob = isCelebrating ? Math.abs(Math.sin(p.stride)) * -6.2 : Math.abs(Math.sin(p.stride)) * -1.4;

        drawPlayerReflection(p, alpha);

        ctx.save();
        ctx.globalAlpha = alpha;
        ctx.translate(p.x, p.y);

        ctx.fillStyle = 'rgba(8, 20, 38, 0.45)';
        ctx.beginPath(); ctx.ellipse(0, 10.5, isGoalie ? 12.5 : 9.8, 3.7, 0, 0, Math.PI * 2); ctx.fill();

        if (isUser) {
            const pulse = 1 + Math.sin(elapsedSec * 7) * 0.08;
            ctx.save();
            ctx.strokeStyle = '#7ce8ff';
            ctx.lineWidth = 2.0;
            ctx.shadowColor = '#7ce8ff';
            ctx.shadowBlur = 12;
            ctx.beginPath(); ctx.ellipse(0, 10.5, 16 * pulse, 6.2 * pulse, 0, 0, Math.PI * 2); ctx.stroke();

            if (chargingShot && shotCharge > 0.02) {
                ctx.strokeStyle = shotCharge > 0.72 ? '#ff4081' : '#1ed760';
                ctx.lineWidth = 3.2;
                ctx.beginPath(); ctx.arc(0, 10.5, 20, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * shotCharge); ctx.stroke();
            }

            if (puck.owner === p) {
                const aimAng = mouseActive ? Math.atan2(mouseY - p.y, mouseX - p.x) : Math.atan2(p.vy, p.vx || p.facing);
                ctx.fillStyle = '#7ce8ff';
                ctx.beginPath(); ctx.arc(Math.cos(aimAng) * 26, Math.sin(aimAng) * 14 + 8, 3, 0, Math.PI * 2); ctx.fill();
            }

            ctx.shadowBlur = 0;
            ctx.fillStyle = '#7ce8ff';
            ctx.font = '800 9px sans-serif';
            ctx.textAlign = 'center';
            ctx.fillText('▼ SEN', 0, -26 + bob);
            ctx.restore();
        } else if (p.captain) {
            ctx.strokeStyle = p.jersey;
            ctx.globalAlpha = alpha * 0.34;
            ctx.lineWidth = 1.2;
            ctx.beginPath(); ctx.ellipse(0, 10.5, 13, 4.8, 0, 0, Math.PI * 2); ctx.stroke();
            ctx.globalAlpha = alpha;
        }

        ctx.translate(0, bob);
        ctx.rotate(lean);
        const s = isUser ? 1.28 : 1.22;
        ctx.scale(s, s);

        if (isGoalie) {
            ctx.rotate(p.saveDive * f * 0.26);
            ctx.fillStyle = '#f8fafc';
            ctx.strokeStyle = p.jersey;
            ctx.lineWidth = 0.8;
            ctx.beginPath();
            ctx.roundRect(-6.5, 0, 5.2, 8.8, 2);
            ctx.roundRect(1.3, 0, 5.2, 8.8, 2);
            ctx.fill(); ctx.stroke();

            ctx.fillStyle = p.jersey;
            ctx.fillRect(-6.2, 3, 4.6, 1.3); ctx.fillRect(1.6, 3, 4.6, 1.3);

            ctx.fillStyle = '#1e293b';
            ctx.fillRect(-7, 7.6, 6, 2); ctx.fillRect(1, 7.6, 6, 2);
            ctx.strokeStyle = '#e0f4ff'; ctx.lineWidth = 1;
            ctx.beginPath();
            ctx.moveTo(-7.5, 9.8); ctx.lineTo(-0.5, 9.8);
            ctx.moveTo(0.5, 9.8); ctx.lineTo(7.5, 9.8);
            ctx.stroke();

            ctx.fillStyle = p.jersey;
            ctx.beginPath(); ctx.roundRect(-7, -9, 14, 10.5, 4); ctx.fill();
            ctx.fillStyle = p.accent; ctx.fillRect(-6.8, -4.5, 13.6, 2.1);

            ctx.fillStyle = '#fff'; ctx.font = 'bold 4.4px sans-serif'; ctx.textAlign = 'center';
            ctx.fillText(p.num, 0, -5.6);

            ctx.fillStyle = '#f8fafc';
            ctx.beginPath(); ctx.roundRect(f * 6.2 - 2.3, -5, 4.6, 6, 1.6); ctx.fill();
            ctx.fillStyle = p.jerseyDark;
            ctx.beginPath(); ctx.arc(-f * 7.8, -3, 2.8, 0, Math.PI * 2); ctx.fill();

            ctx.strokeStyle = '#e6c89d'; ctx.lineWidth = 1.6;
            ctx.beginPath(); ctx.moveTo(f * 6.5, -2); ctx.lineTo(f * 10, 4); ctx.stroke();
            ctx.fillStyle = '#e6c89d';
            ctx.beginPath(); ctx.roundRect(f * 9.5 - 1.5, 3, 3.2, 6, 0.8); ctx.fill();
            ctx.fillStyle = '#0f172a'; ctx.fillRect(f * 9.5 - 1.5, 8.2, 6.2 * f, 1.4);

            ctx.fillStyle = p.helmet;
            ctx.beginPath(); ctx.arc(0, -12.6, 4.6, 0, Math.PI * 2); ctx.fill();
            ctx.strokeStyle = 'rgba(30,41,59,0.72)'; ctx.lineWidth = 0.65;
            ctx.beginPath();
            ctx.moveTo(f * 1, -14.2); ctx.lineTo(f * 4.1, -14.2);
            ctx.moveTo(f * 1, -12.6); ctx.lineTo(f * 4.3, -12.6);
            ctx.moveTo(f * 1, -11.0); ctx.lineTo(f * 3.8, -11.0);
            ctx.stroke();
            ctx.fillStyle = p.jersey;
            ctx.beginPath(); ctx.arc(-f * 0.6, -15.2, 1.8, Math.PI, 0); ctx.fill();
        } else {
            const legL = -swing * 3.8;
            const legR = swing * 3.8;

            ctx.strokeStyle = p.pants; ctx.lineWidth = 3.1; ctx.lineCap = 'round';
            ctx.beginPath(); ctx.moveTo(-2, 0.5); ctx.lineTo(-2 + legL * 0.55, 4.2); ctx.stroke();
            ctx.strokeStyle = p.accent; ctx.lineWidth = 2.4;
            ctx.beginPath(); ctx.moveTo(-2 + legL * 0.55, 4.2); ctx.lineTo(-2 + legL, 7.6); ctx.stroke();
            ctx.fillStyle = '#0f172a'; ctx.fillRect(-3.6 + legL, 7.1, 4.2, 2.0);
            ctx.strokeStyle = '#e8f7ff'; ctx.lineWidth = 1.0;
            ctx.beginPath(); ctx.moveTo(-4 + legL, 9.3); ctx.lineTo(1.2 + legL, 9.3); ctx.stroke();

            ctx.strokeStyle = p.pants; ctx.lineWidth = 3.2;
            ctx.beginPath(); ctx.moveTo(2, 0.5); ctx.lineTo(2 + legR * 0.55, 4.2); ctx.stroke();
            ctx.strokeStyle = p.jersey; ctx.lineWidth = 2.4;
            ctx.beginPath(); ctx.moveTo(2 + legR * 0.55, 4.2); ctx.lineTo(2 + legR, 7.6); ctx.stroke();
            ctx.fillStyle = '#0f172a'; ctx.fillRect(0.4 + legR, 7.1, 4.2, 2.0);
            ctx.strokeStyle = '#e8f7ff'; ctx.lineWidth = 1.0;
            ctx.beginPath(); ctx.moveTo(0 + legR, 9.3); ctx.lineTo(5.2 + legR, 9.3); ctx.stroke();

            ctx.fillStyle = p.pants;
            ctx.beginPath(); ctx.roundRect(-4.8, -1.5, 9.6, 3.6, 1.6); ctx.fill();

            ctx.fillStyle = p.jersey;
            ctx.beginPath(); ctx.roundRect(-5.6, -9.6, 11.2, 9.2, [4.2, 4.2, 2.0, 2.0]); ctx.fill();

            ctx.fillStyle = p.jerseyDark; ctx.globalAlpha = alpha * 0.35;
            ctx.beginPath(); ctx.roundRect(f > 0 ? -5.6 : 1.4, -9.2, 4.2, 8.6, 2); ctx.fill();
            ctx.globalAlpha = alpha;

            ctx.fillStyle = p.accent; ctx.fillRect(-5.4, -3.5, 10.8, 1.8);
            ctx.fillStyle = 'rgba(255,255,255,0.82)'; ctx.fillRect(-5.4, -1.2, 10.8, 0.9);

            ctx.fillStyle = '#ffffff'; ctx.font = 'bold 4.4px sans-serif'; ctx.textAlign = 'center';
            ctx.fillText(p.num, 0, -4.6);

            if (isCelebrating) {
                ctx.strokeStyle = p.jersey; ctx.lineWidth = 2.6;
                ctx.beginPath();
                ctx.moveTo(-4.8, -7.8); ctx.lineTo(-7.8, -14.2);
                ctx.moveTo(4.8, -7.8); ctx.lineTo(7.8, -14.2);
                ctx.stroke();
                ctx.fillStyle = p.pants;
                ctx.beginPath();
                ctx.arc(-8.1, -14.8, 1.9, 0, Math.PI * 2);
                ctx.arc(8.1, -14.8, 1.9, 0, Math.PI * 2);
                ctx.fill();
                ctx.strokeStyle = '#d6b48a'; ctx.lineWidth = 1.4;
                ctx.beginPath(); ctx.moveTo(8.1, -14.8); ctx.lineTo(13, -22); ctx.stroke();
            } else {
                const stickReach = 12 + p.stickSwing * 5.5;
                ctx.strokeStyle = '#d9b98b'; ctx.lineWidth = 1.5;
                ctx.beginPath(); ctx.moveTo(-f * 1.5, -5.8); ctx.lineTo(f * (stickReach - 1.5), 7.8); ctx.stroke();
                ctx.strokeStyle = '#111827'; ctx.lineWidth = 2.1;
                ctx.beginPath(); ctx.moveTo(f * (stickReach - 1.5), 7.8); ctx.lineTo(f * (stickReach + 4.6), 7.4); ctx.stroke();

                ctx.strokeStyle = p.jersey; ctx.lineWidth = 2.6;
                ctx.beginPath(); ctx.moveTo(f * 3.8, -7.4); ctx.lineTo(f * 5.6, -2.5); ctx.stroke();
                ctx.fillStyle = p.pants; ctx.beginPath(); ctx.arc(f * 5.8, -2.0, 1.75, 0, Math.PI * 2); ctx.fill();

                ctx.strokeStyle = p.jerseyDark; ctx.lineWidth = 2.4;
                ctx.beginPath(); ctx.moveTo(-f * 3.2, -7.4); ctx.lineTo(-f * 0.6, -4.6); ctx.stroke();
                ctx.fillStyle = p.pants; ctx.beginPath(); ctx.arc(-f * 0.2, -4.2, 1.65, 0, Math.PI * 2); ctx.fill();
            }

            ctx.fillStyle = p.skin;
            ctx.beginPath(); ctx.arc(f * 0.8, -12.4, 3.6, 0, Math.PI * 2); ctx.fill();

            ctx.fillStyle = p.helmet;
            ctx.beginPath();
            ctx.arc(0, -13.1, 4.3, Math.PI * 0.92, Math.PI * 2.08);
            ctx.lineTo(f * -1.8, -11.5); ctx.closePath(); ctx.fill();

            ctx.fillStyle = 'rgba(255,255,255,0.5)';
            ctx.beginPath(); ctx.ellipse(-f * 1.1, -15.6, 1.7, 0.7, -0.35, 0, Math.PI * 2); ctx.fill();

            ctx.fillStyle = p.visor; ctx.globalAlpha = alpha * 0.88;
            ctx.beginPath(); ctx.roundRect(f > 0 ? 0.5 : -4.2, -13.5, 3.7, 1.7, 0.8); ctx.fill();
            ctx.globalAlpha = alpha;
        }
        ctx.restore();
    }

    function drawEffects(alpha) {
        if (alpha <= 0.01) return;
        ctx.save();
        ctx.globalAlpha = alpha;

        for (let i = 0; i < puckTrail.length; i++) {
            const pt = puckTrail[i];
            const ratio = pt.life / pt.maxLife;
            ctx.fillStyle = pt.hot > 0.5
                ? `rgba(124, 232, 255, ${ratio * 0.55})`
                : `rgba(220, 245, 255, ${ratio * 0.35})`;
            ctx.beginPath(); ctx.arc(pt.x, pt.y, 1.6 + ratio * 2.6, 0, Math.PI * 2); ctx.fill();
        }

        for (const sp of iceSpray) {
            const a = Math.max(0, sp.life / sp.maxLife);
            ctx.fillStyle = `rgba(235, 252, 255, ${a * 0.9})`;
            ctx.beginPath(); ctx.arc(sp.x, sp.y, sp.r, 0, Math.PI * 2); ctx.fill();
        }

        for (const b of breathPuffs) {
            const a = Math.max(0, b.life / b.maxLife);
            ctx.fillStyle = `rgba(230, 246, 255, ${a * 0.34})`;
            ctx.beginPath(); ctx.arc(b.x, b.y, b.r, 0, Math.PI * 2); ctx.fill();
        }

        for (const s of goalSparkles) {
            const a = Math.max(0, s.life / s.maxLife);
            ctx.fillStyle = s.color;
            ctx.globalAlpha = alpha * a;
            ctx.beginPath(); ctx.arc(s.x, s.y, s.size * a, 0, Math.PI * 2); ctx.fill();
        }
        ctx.globalAlpha = alpha;

        if (phase === 'hockey') {
            ctx.fillStyle = 'rgba(0,0,0,0.48)';
            ctx.beginPath(); ctx.ellipse(puck.x, puck.y + 2, 4.6, 2.4, 0, 0, Math.PI * 2); ctx.fill();
            if (puck.hot > 0.25) { ctx.shadowColor = '#7ce8ff'; ctx.shadowBlur = 12 * puck.hot; }
            ctx.fillStyle = '#0c1016';
            ctx.strokeStyle = puck.hot > 0.25 ? '#7ce8ff' : 'rgba(255,255,255,0.8)';
            ctx.lineWidth = 1.0;
            ctx.beginPath(); ctx.ellipse(puck.x, puck.y, 4.0, 2.3, 0, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
        }
        ctx.restore();
    }

    function loop(timestamp) {
        if (!isHeroVisible || document.hidden || phase === 'idle') {
            rafId = null;
            return;
        }
        if (!lastTime) lastTime = timestamp;
        const dt = Math.min((timestamp - lastTime) / 1000, 0.05);
        lastTime = timestamp;
        const elapsedSec = timestamp / 1000;

        if (flashWave > 0) flashWave = Math.max(0, flashWave - dt * 0.9);
        if (shakeIntensity > 0) shakeIntensity = Math.max(0, shakeIntensity - dt * 24);

        if (phase === 'freezing') {
            phaseTimer += dt;
            freezeProgress = Math.min(1, phaseTimer / getFreezeDuration());
            if (freezeProgress >= 1) {
                phase = 'hockey';
                flashWave = 1;
                canvas.classList.add('interactive');
            }
        } else if (phase === 'hockey') {
            playersAlpha = Math.min(1, playersAlpha + dt * 1.4);
            updateHockey(dt, elapsedSec);
        } else if (phase === 'celebration') {
            playersAlpha = 1;
            freezeProgress = 1;
            updateCelebration(dt, elapsedSec);
        } else if (phase === 'closing') {
            playersAlpha = Math.max(0, playersAlpha - dt * 2.4);
            freezeProgress = Math.max(0, freezeProgress - dt * 1.5);
            if (freezeProgress <= 0.004 && playersAlpha <= 0.004) {
                freezeProgress = 0;
                playersAlpha = 0;
                phase = 'idle';
                ctx.clearRect(0, 0, width, height);
                syncSnowTriggerState();
                syncHeroVisualVars();
                rafId = null;
                return;
            }
        }

        updateMist(dt);
        syncHeroVisualVars();

        ctx.save();
        ctx.clearRect(0, 0, width, height);

        if (shakeIntensity > 0.2) {
            ctx.translate((Math.random() - 0.5) * shakeIntensity, (Math.random() - 0.5) * shakeIntensity);
        }

        drawFullHeroFreeze(freezeProgress, elapsedSec);
        drawStadiumSpotlights(freezeProgress, elapsedSec);
        drawRinkMarkings(freezeProgress, elapsedSec);

        if (playersAlpha > 0.01) {
            drawGoals(playersAlpha, elapsedSec);
            const sorted = [...players].sort((a, b) => a.y - b.y);
            for (const p of sorted) drawPlayer(p, playersAlpha, elapsedSec);
            drawEffects(playersAlpha);
        }

        ctx.restore();
        rafId = requestAnimationFrame(loop);
    }

    // --- 4. Input & Lifecycle Listeners ---
    function isTypingInField(target) {
        if (!target) return false;
        const tag = target.tagName;
        return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
    }

    function handleKey(e, isDown) {
        if (phase !== 'hockey' || isTypingInField(e.target)) return;
        const k = e.key.toLowerCase();
        if (['arrowup', 'arrowdown', 'arrowleft', 'arrowright', ' '].includes(k)) e.preventDefault();
        if (isDown && ['w', 'a', 's', 'd', 'arrowup', 'arrowdown', 'arrowleft', 'arrowright'].includes(k)) {
            if (!playerMode) setPlayerMode(true);
        }
        if (k === 'w' || k === 'arrowup') keys.up = isDown;
        if (k === 's' || k === 'arrowdown') keys.down = isDown;
        if (k === 'a' || k === 'arrowleft') keys.left = isDown;
        if (k === 'd' || k === 'arrowright') keys.right = isDown;
        if (k === 'shift') keys.sprint = isDown;
        if (k === ' ') {
            if (isDown) {
                if (!playerMode) setPlayerMode(true);
                if (!chargingShot) { chargingShot = true; shotCharge = 0.1; }
            } else if (chargingShot) {
                releaseUserAction();
            }
        }
    }

    window.addEventListener('keydown', (e) => handleKey(e, true));
    window.addEventListener('keyup', (e) => handleKey(e, false));

    canvas.addEventListener('pointermove', (e) => {
        const rect = canvas.getBoundingClientRect();
        const x = e.clientX - rect.left;
        const y = e.clientY - rect.top;

        if (e.pointerType === 'touch' && touchPointerId === e.pointerId && playerMode && phase === 'hockey') {
            const now = performance.now();
            const dtMs = Math.max(8, now - touchLastTs);
            const vx = ((x - touchLastX) / dtMs) * 1000;
            const vy = ((y - touchLastY) / dtMs) * 1000;
            touchVx = touchVx * 0.45 + vx * 0.55;
            touchVy = touchVy * 0.45 + vy * 0.55;
            touchLastX = x;
            touchLastY = y;
            touchLastTs = now;
            touchTargetX = x;
            touchTargetY = y;
            mouseX = x;
            mouseY = y;
            mouseActive = true;
            return;
        }

        if (e.pointerType !== 'touch') {
            mouseX = x;
            mouseY = y;
            mouseActive = true;
        }
    });
    canvas.addEventListener('pointerleave', (e) => {
        if (e.pointerType !== 'touch') mouseActive = false;
    });
    canvas.addEventListener('pointerdown', (e) => {
        if (phase !== 'hockey' || !playerMode) return;
        ensureAudio();
        const rect = canvas.getBoundingClientRect();
        const x = e.clientX - rect.left;
        const y = e.clientY - rect.top;
        mouseX = x;
        mouseY = y;
        mouseActive = true;

        if (e.pointerType === 'touch') {
            touchPointerId = e.pointerId;
            touchActive = true;
            touchTargetX = x;
            touchTargetY = y;
            touchLastX = x;
            touchLastY = y;
            touchLastTs = performance.now();
            touchDownTs = touchLastTs;
            touchVx = 0;
            touchVy = 0;
            return;
        }

        chargingShot = true;
        shotCharge = 0.15;
    });

    function handleTouchEnd(e) {
        if (touchPointerId === null || e.pointerId !== touchPointerId) return;
        const u = getUserPlayer();
        const heldMs = performance.now() - touchDownTs;
        const flickSpeed = Math.hypot(touchVx, touchVy);
        const r = getRinkBounds();

        if (u && playerMode && phase === 'hockey' && goalPauseTimer <= 0) {
            if (puck.owner === u && (flickSpeed > 180 || heldMs < 240)) {
                let ang;
                if (flickSpeed > 180) {
                    ang = Math.atan2(touchVy, touchVx);
                } else {
                    ang = Math.atan2(r.centerY - u.y, (r.right - 16) - u.x);
                }
                const power = Math.min(1, Math.max(0.45, flickSpeed / 950));
                const speed = 265 + power * 235;
                puck.vx = Math.cos(ang) * speed;
                puck.vy = Math.sin(ang) * speed;
                puck.owner = null;
                puck.cooldown = 0.26;
                puck.hot = power;
                u.stickSwing = 1;
                u.facing = Math.cos(ang) >= 0 ? 1 : -1;
                shakeIntensity = Math.max(shakeIntensity, 2 + power * 4);
                spawnSpray(u.x + u.facing * 10, u.y + 6, -puck.vx * 0.5, -puck.vy * 0.5, 8);
                playHitSound(power);
            } else if (puck.owner !== u && heldMs < 240 && dashCooldown <= 0) {
                let dx = touchTargetX - u.x;
                let dy = touchTargetY - u.y;
                if (Math.hypot(dx, dy) < 12) { dx = puck.x - u.x; dy = puck.y - u.y; }
                const len = Math.hypot(dx, dy) || 1;
                u.vx += (dx / len) * 215;
                u.vy += (dy / len) * 215;
                u.stickSwing = 0.9;
                dashCooldown = 0.58;
                spawnSpray(u.x, u.y + 8, u.vx, u.vy, 7);
                playHitSound(0.45);
                if (Math.hypot(puck.x - u.x, puck.y - u.y) < 42) {
                    puck.owner = u;
                    puck.cooldown = 0.35;
                    shakeIntensity = Math.max(shakeIntensity, 2.5);
                }
            }
        }

        touchPointerId = null;
        touchActive = false;
        touchVx = 0;
        touchVy = 0;
    }

    window.addEventListener('pointerup', (e) => {
        if (e.pointerType === 'touch') {
            handleTouchEnd(e);
        } else if (chargingShot) {
            releaseUserAction();
        }
    });
    window.addEventListener('pointercancel', handleTouchEnd);

    btnPlayToggle.addEventListener('click', () => {
        ensureAudio();
        if (phase === 'celebration') {
            restartMatchInIce();
            setPlayerMode(true);
        } else {
            setPlayerMode(!playerMode);
        }
    });

    btnSound.addEventListener('click', () => {
        soundEnabled = !soundEnabled;
        btnSound.textContent = soundEnabled ? '🔊' : '🔇';
        if (soundEnabled) ensureAudio();
    });

    btnClose.addEventListener('click', closeEverything);
    btnVictoryClose.addEventListener('click', closeEverything);
    btnAgain.addEventListener('click', () => {
        ensureAudio();
        restartMatchInIce();
    });

    document.addEventListener('visibilitychange', () => {
        if (document.hidden) stopLoop();
        else startLoop();
    });

    if ('IntersectionObserver' in window) {
        const io = new IntersectionObserver((entries) => {
            const entry = entries[0];
            isHeroVisible = !entry || entry.isIntersecting;
            if (isHeroVisible) startLoop();
            else stopLoop();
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
    });
    themeObserver.observe(document.documentElement, {
        attributes: true,
        attributeFilter: ['data-theme', 'style', 'class']
    });

    resizeCanvas();
    mountSnowTrigger();
    if (options && options.autoStart) {
        ensureAudio();
        playThawChime();
        startHeroFreezeSequence();
    }
}
