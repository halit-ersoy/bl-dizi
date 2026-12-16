(function () {
    if (window.WdiBadgeNotifier) return;

    let rankUpContext;
    let pendingAudioUnlock = false;
    const shownCodesSession = new Set();
    const queue = [];
    let isShowing = false;

    async function playRankUp({ volume = 0.65 } = {}) {
        const AudioCtx = window.AudioContext || window.webkitAudioContext;
        if (!AudioCtx) return;
        const ctx = rankUpContext ||= new AudioCtx();

        if (ctx.state === "suspended") {
            try {
                await ctx.resume();
            } catch {
                scheduleAudioOnFirstGesture(volume);
                return;
            }
        }
        if (ctx.state === "suspended") {
            scheduleAudioOnFirstGesture(volume);
            return;
        }

        const t = ctx.currentTime + 0.025;

        const mix = ctx.createGain();
        mix.gain.value = 0.72;

        const master = ctx.createGain();
        master.gain.value = Math.max(0, Math.min(1, volume));

        mix.connect(master);

        const compressor = ctx.createDynamicsCompressor();
        compressor.threshold.value = -12;
        compressor.ratio.value = 3;

        master.connect(compressor).connect(ctx.destination);

        // Stereo yankı efekti
        const length = Math.floor(ctx.sampleRate * 1.65);
        const impulse = ctx.createBuffer(2, length, ctx.sampleRate);

        let seed = 713;

        for (let c = 0; c < 2; c++) {
            const data = impulse.getChannelData(c);

            for (let i = 0; i < length; i++) {
                seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;

                data[i] =
                    (seed / 4294967296 * 2 - 1) *
                    Math.pow(1 - i / length, 3.1);
            }
        }

        const reverb = ctx.createConvolver();
        reverb.buffer = impulse;

        const wet = ctx.createGain();
        wet.gain.value = 0.30;

        mix.connect(reverb).connect(wet).connect(master);

        // MIDI notasını frekansa dönüştür
        const hz = n => 440 * 2 ** ((n - 69) / 12);

        // Trompet benzeri harmonik ses dalgası
        const wave = ctx.createPeriodicWave(
            new Float32Array(9),
            Float32Array.from([
                0, 1, 0.72, 0.44, 0.30,
                0.16, 0.12, 0.065, 0.04
            ])
        );

        function note(midi, start, duration, amp, pan = 0) {
            const a = t + start;
            const end = a + duration;

            const g = ctx.createGain();

            g.gain.setValueAtTime(0.0001, a);
            g.gain.exponentialRampToValueAtTime(amp, a + 0.014);
            g.gain.exponentialRampToValueAtTime(amp * 0.60, a + 0.085);

            g.gain.setValueAtTime(
                amp * 0.60,
                Math.max(a + 0.086, end - 0.055)
            );

            g.gain.exponentialRampToValueAtTime(0.0001, end + 0.14);

            const filter = ctx.createBiquadFilter();

            filter.type = "lowpass";
            filter.frequency.setValueAtTime(6200, a);
            filter.frequency.exponentialRampToValueAtTime(2400, a + 0.13);
            filter.Q.value = 0.35;

            const p = ctx.createStereoPanner();
            p.pan.value = pan;

            g.connect(filter).connect(p).connect(mix);

            for (const detune of [-4, 4]) {
                const osc = ctx.createOscillator();

                osc.setPeriodicWave(wave);
                osc.frequency.value = hz(midi);
                osc.detune.value = detune;

                const level = ctx.createGain();
                level.gain.value = 0.5;

                osc.connect(level).connect(g);

                osc.start(a);
                osc.stop(end + 0.16);
            }
        }

        // Si bemol Majör → Do Majör → Re Majör
        const chords = [
            {
                at: 0,
                len: 0.15,
                notes: [58, 62, 65, 70],
                gain: 0.075
            },
            {
                at: 0.18,
                len: 0.15,
                notes: [60, 64, 67, 72],
                gain: 0.085
            },
            {
                at: 0.36,
                len: 1.02,
                notes: [62, 66, 69, 74, 81],
                gain: 0.095
            }
        ];

        for (const chord of chords) {
            chord.notes.forEach((n, i) => {
                note(
                    n,
                    chord.at,
                    chord.len,
                    chord.gain *
                        (i === 0 ? 0.9 : 1) *
                        (i === 4 ? 0.32 : 1),
                    i % 2 ? 0.28 : -0.28
                );
            });
        }

        setTimeout(() => {
            try {
                mix.disconnect();
                reverb.disconnect();
                wet.disconnect();
                master.disconnect();
                compressor.disconnect();
            } catch (_) {}
        }, 3400);
    }

    function scheduleAudioOnFirstGesture(volume) {
        if (pendingAudioUnlock) return;
        pendingAudioUnlock = true;
        const unlock = () => {
            pendingAudioUnlock = false;
            document.removeEventListener('pointerdown', unlock, true);
            document.removeEventListener('keydown', unlock, true);
            playRankUp({ volume }).catch(() => {});
        };
        document.addEventListener('pointerdown', unlock, true);
        document.addEventListener('keydown', unlock, true);
    }

    function ensureToastStyles() {
        if (document.getElementById('wdi-badge-toast-styles')) return;
        const style = document.createElement('style');
        style.id = 'wdi-badge-toast-styles';
        style.textContent = `
            .wdi-achievement-toast {
                position: fixed;
                top: 84px;
                right: 24px;
                z-index: 99999;
                width: min(370px, calc(100vw - 32px));
                background: linear-gradient(145deg, rgba(20, 22, 34, 0.96) 0%, rgba(12, 13, 20, 0.98) 100%);
                border: 1px solid var(--badge-accent, var(--primary-color, #ff4081));
                border-radius: 18px;
                padding: 16px 18px;
                box-shadow: 0 20px 50px rgba(0, 0, 0, 0.72), 0 0 28px rgba(var(--primary-rgb, 255, 64, 129), 0.22);
                backdrop-filter: blur(18px);
                -webkit-backdrop-filter: blur(18px);
                display: flex;
                align-items: center;
                gap: 14px;
                color: #ffffff;
                font-family: 'Poppins', sans-serif;
                transform: translateX(120%);
                opacity: 0;
                transition: transform 0.45s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.35s ease;
                cursor: pointer;
                text-decoration: none;
            }
            .wdi-achievement-toast.visible {
                transform: translateX(0);
                opacity: 1;
            }
            .wdi-ach-icon {
                width: 52px;
                height: 52px;
                border-radius: 14px;
                display: flex;
                align-items: center;
                justify-content: center;
                font-size: 1.45rem;
                flex-shrink: 0;
                background: rgba(255, 255, 255, 0.06);
                border: 1px solid var(--badge-accent, var(--primary-color, #ff4081));
                color: var(--badge-accent, var(--primary-color, #ff4081));
                box-shadow: 0 0 18px rgba(var(--primary-rgb, 255, 64, 129), 0.25);
            }
            .wdi-ach-body {
                flex: 1;
                min-width: 0;
            }
            .wdi-ach-kicker {
                font-family: 'Montserrat', sans-serif;
                font-size: 0.68rem;
                font-weight: 800;
                letter-spacing: 1px;
                text-transform: uppercase;
                color: var(--badge-accent, var(--primary-color, #ff4081));
                margin-bottom: 2px;
            }
            .wdi-ach-title {
                font-family: 'Montserrat', sans-serif;
                font-size: 1rem;
                font-weight: 700;
                color: #ffffff;
                margin: 0 0 3px 0;
            }
            .wdi-ach-desc {
                font-size: 0.78rem;
                color: rgba(255, 255, 255, 0.72);
                margin: 0;
                line-height: 1.35;
            }
            @media (max-width: 600px) {
                .wdi-achievement-toast {
                    top: auto;
                    bottom: 20px;
                    right: 16px;
                    left: 16px;
                    width: auto;
                    transform: translateY(120%);
                }
                .wdi-achievement-toast.visible {
                    transform: translateY(0);
                }
            }
        `;
        document.head.appendChild(style);
    }

    function escapeText(str) {
        const div = document.createElement('div');
        div.textContent = str || '';
        return div.innerHTML;
    }

    async function acknowledgeCodes(codes) {
        if (!codes || !codes.length) return;
        try {
            await fetch('/api/badges/acknowledge', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'include',
                body: JSON.stringify({ codes })
            });
        } catch (_) {}
    }

    function processQueue() {
        if (isShowing || queue.length === 0) return;
        isShowing = true;
        ensureToastStyles();

        const badge = queue.shift();
        const toast = document.createElement('a');
        toast.href = '/profile';
        toast.className = 'wdi-achievement-toast';
        toast.style.setProperty('--badge-accent', badge.colorHex || '#ff4081');
        const xpText = badge.xp ? ` • +${badge.xp} XP` : '';
        const kickerText = (badge.tiered && badge.tier > 1)
            ? `Seviye ${badge.tier} Açıldı!${xpText}`
            : `Yeni Rozet Kazandın!${xpText}`;
        toast.innerHTML = `
            <div class="wdi-ach-icon">
                <i class="fas ${escapeText(badge.icon || 'fa-trophy')}"></i>
            </div>
            <div class="wdi-ach-body">
                <div class="wdi-ach-kicker">${escapeText(kickerText)}</div>
                <div class="wdi-ach-title">${escapeText(badge.name)}</div>
                <p class="wdi-ach-desc">${escapeText(badge.description)}</p>
            </div>
        `;
        document.body.appendChild(toast);

        requestAnimationFrame(() => {
            toast.classList.add('visible');
        });

        playRankUp({ volume: 0.65 }).catch(() => {});
        acknowledgeCodes([badge.code]);

        setTimeout(() => {
            toast.classList.remove('visible');
            setTimeout(() => {
                toast.remove();
                isShowing = false;
                processQueue();
            }, 400);
        }, 5200);
    }

    function notify(badges) {
        if (!Array.isArray(badges) || badges.length === 0) return;
        let added = false;
        badges.forEach(b => {
            const sessionKey = b && b.code ? `${b.code}_t${b.tier || 1}` : null;
            if (sessionKey && !shownCodesSession.has(sessionKey)) {
                shownCodesSession.add(sessionKey);
                queue.push(b);
                added = true;
            }
        });
        if (added) {
            processQueue();
        }
    }

    async function sendActivityPing() {
        if (!localStorage.getItem('wdiUserToken')) return;
        try {
            const res = await fetch('/api/badges/ping', {
                method: 'POST',
                credentials: 'include'
            });
            if (res.ok) {
                const data = await res.json();
                if (Array.isArray(data.newlyUnlocked) && data.newlyUnlocked.length) {
                    notify(data.newlyUnlocked);
                }
            }
        } catch (_) {}
    }

    async function checkPending() {
        if (!localStorage.getItem('wdiUserToken')) return;
        try {
            const res = await fetch('/api/badges/pending', { credentials: 'include' });
            if (res.ok) {
                const data = await res.json();
                if (Array.isArray(data.pending) && data.pending.length) {
                    notify(data.pending);
                }
            }
        } catch (_) {}
    }

    window.WdiBadgeNotifier = {
        notify,
        checkPending,
        sendActivityPing,
        playRankUp
    };

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', () => {
            setTimeout(sendActivityPing, 900);
            setInterval(checkPending, 60000);
        });
    } else {
        setTimeout(sendActivityPing, 900);
        setInterval(checkPending, 60000);
    }
})();
