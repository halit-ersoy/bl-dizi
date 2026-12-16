/* messagingManager.js */

import {
    showBrowserNotification,
    registerServiceWorker,
    subscribeToWebPush
} from '../../elements/browserNotification.js?v=20261216-2';

let audioContext = null;
let stompClient = null;
let socket = null;
let reconnectTimeout = null;
let connectedNickname = null;
let syncTimer = null;
let syncNickname = null;
const loadedScripts = new Map();
const recentHandledSignatures = new Map();
const handledCommentIds = new Set();

export function initMessagingManager() {
    if (window.__wdiMessagingManagerStarted) return;
    window.__wdiMessagingManagerStarted = true;

    ensureToastStyles();

    const unlockAudio = () => {
        try {
            if (!audioContext) {
                audioContext = new (window.AudioContext || window.webkitAudioContext)();
            }
            if (audioContext.state === 'suspended') {
                audioContext.resume();
            }
        } catch (e) {}
        document.removeEventListener('click', unlockAudio);
        document.removeEventListener('keydown', unlockAudio);
        document.removeEventListener('touchstart', unlockAudio);
    };
    document.addEventListener('click', unlockAudio);
    document.addEventListener('keydown', unlockAudio);
    document.addEventListener('touchstart', unlockAudio);

    registerServiceWorker();
    updateMessageBadge(true);

    const initialNickname = localStorage.getItem('wdiUserNickname') || localStorage.getItem('bldiziUserNickname');
    if (initialNickname) {
        connectWebSocket(initialNickname);
        startRealtimeNotificationSync(initialNickname);
        syncWebPushIfAllowed();
    }

    resolveCanonicalNickname();
}

function ensureToastStyles() {
    if (document.getElementById('wdi-live-toast-styles')) return;
    const style = document.createElement('style');
    style.id = 'wdi-live-toast-styles';
    style.textContent = `
        .toast-container {
            position: fixed;
            top: 80px;
            right: 20px;
            z-index: 2147483645;
            display: flex;
            flex-direction: column;
            gap: 10px;
            pointer-events: none;
        }
        .toast-notification {
            background: rgba(18, 18, 18, 0.96);
            border: 1px solid rgba(255, 255, 255, 0.12);
            border-left: 4px solid var(--primary-color, #ff4b8b);
            color: #ffffff;
            padding: 12px 18px;
            border-radius: 10px;
            box-shadow: 0 12px 32px rgba(0, 0, 0, 0.55);
            display: flex;
            align-items: center;
            gap: 12px;
            min-width: 280px;
            max-width: 390px;
            pointer-events: auto;
            cursor: pointer;
            backdrop-filter: blur(12px);
            -webkit-backdrop-filter: blur(12px);
            transition: transform 0.25s ease, opacity 0.35s ease;
        }
        .toast-notification:hover {
            transform: translateY(-2px);
        }
        .toast-notification.hide {
            opacity: 0;
            transform: translateX(24px);
        }
        .toast-icon {
            width: 38px;
            height: 38px;
            border-radius: 50%;
            background: rgba(255, 75, 139, 0.14);
            color: var(--primary-color, #ff4b8b);
            display: flex;
            align-items: center;
            justify-content: center;
            flex-shrink: 0;
            font-size: 1rem;
        }
        .toast-content {
            flex: 1;
            min-width: 0;
        }
        .toast-title {
            font-weight: 700;
            font-size: 0.9rem;
            margin-bottom: 3px;
            color: #ffffff;
        }
        .toast-message {
            font-size: 0.83rem;
            color: #cccccc;
            word-break: break-word;
            display: -webkit-box;
            -webkit-line-clamp: 2;
            -webkit-box-orient: vertical;
            overflow: hidden;
        }
    `;
    (document.head || document.documentElement).appendChild(style);
}

function loadScriptOnce(src, readyCheck) {
    try {
        if (typeof readyCheck === 'function' && readyCheck()) {
            return Promise.resolve();
        }
    } catch (e) {}

    if (loadedScripts.has(src)) {
        return loadedScripts.get(src);
    }

    const p = new Promise((resolve, reject) => {
        const existing = document.querySelector(`script[src="${src}"]`);
        if (existing) {
            if (typeof readyCheck === 'function' && readyCheck()) {
                resolve();
                return;
            }
            existing.addEventListener('load', () => resolve(), { once: true });
            existing.addEventListener('error', () => reject(new Error('Script load failed: ' + src)), { once: true });
            return;
        }

        const script = document.createElement('script');
        script.src = src;
        script.async = false;
        script.onload = () => resolve();
        script.onerror = () => reject(new Error('Script load failed: ' + src));
        (document.head || document.documentElement).appendChild(script);
    });

    loadedScripts.set(src, p);
    return p;
}

async function ensureSocketLibraries() {
    await loadScriptOnce(
        'https://cdnjs.cloudflare.com/ajax/libs/sockjs-client/1.6.1/sockjs.min.js',
        () => typeof window.SockJS === 'function'
    );
    await loadScriptOnce(
        'https://cdnjs.cloudflare.com/ajax/libs/stomp.js/2.3.3/stomp.min.js',
        () => typeof window.Stomp !== 'undefined'
    );
}

async function resolveCanonicalNickname() {
    try {
        const res = await fetch('/api/user/profile', { credentials: 'include' });
        if (!res.ok) return;
        const data = await res.json();
        if (!data || data.isBanned || !data.nickname) return;

        const canonical = String(data.nickname).trim();
        if (!canonical) return;

        const prev = localStorage.getItem('wdiUserNickname');
        if (prev !== canonical) {
            localStorage.setItem('wdiUserNickname', canonical);
        }
        if (!localStorage.getItem('wdiUserToken') && (data.cookie || data.Token || data.ID)) {
            localStorage.setItem('wdiUserToken', data.cookie || data.Token || data.ID);
        }

        if (connectedNickname !== canonical) {
            disconnectWebSocket();
            connectWebSocket(canonical);
        }
        if (syncNickname !== canonical) {
            startRealtimeNotificationSync(canonical);
        }
        syncWebPushIfAllowed();
        maybeShowPushOptInBanner();
    } catch (e) {
        console.debug('Canonical user check error:', e);
    }
}

async function syncWebPushIfAllowed() {
    if (!('Notification' in window) || Notification.permission !== 'granted') return;
    const pref = localStorage.getItem('wdiNotificationsEnabled') ?? localStorage.getItem('bldiziNotificationsEnabled');
    if (pref === 'false') return;

    try {
        if (!window.WebPushManager) {
            await loadScriptOnce('/elements/webPushManager.js?v=20261216-4', () => !!window.WebPushManager);
        }
        await subscribeToWebPush();
    } catch (e) {
        console.debug('WebPush auto-sync error:', e);
    }
}

function maybeShowPushOptInBanner() {
    if (document.getElementById('bld-push-optin-banner')) return;
    if (window.location.pathname.startsWith('/panel')) return;

    const pref = localStorage.getItem('wdiNotificationsEnabled') ?? localStorage.getItem('bldiziNotificationsEnabled');
    if (pref === 'false') return;

    const dismissedAt = Number(localStorage.getItem('bldPushBannerDismissed') || '0');
    if (dismissedAt && (Date.now() - dismissedAt) < 7 * 24 * 60 * 60 * 1000) return;

    const ua = window.navigator.userAgent || '';
    const isIos = /iPad|iPhone|iPod/.test(ua) && !window.MSStream;
    const isStandalone = window.navigator.standalone === true || window.matchMedia('(display-mode: standalone)').matches;
    const iosNeedsPwa = isIos && !isStandalone;

    if (!iosNeedsPwa) {
        if (!('Notification' in window) || !('serviceWorker' in navigator) || !('PushManager' in window)) return;
        if (Notification.permission !== 'default') return;
    }

    setTimeout(() => {
        if (document.getElementById('bld-push-optin-banner')) return;
        if (!iosNeedsPwa && Notification.permission !== 'default') return;

        const banner = document.createElement('div');
        banner.id = 'bld-push-optin-banner';
        banner.style.cssText = [
            'position:fixed',
            'bottom:20px',
            'right:20px',
            'z-index:2147483640',
            'max-width:360px',
            'width:calc(100vw - 32px)',
            'background:rgba(16,14,20,0.96)',
            'border:1px solid rgba(255,75,139,0.38)',
            'border-radius:14px',
            'padding:14px 16px',
            'box-shadow:0 16px 40px rgba(0,0,0,0.65)',
            'color:#fff',
            'font-family:Poppins,Montserrat,sans-serif',
            'backdrop-filter:blur(12px)',
            '-webkit-backdrop-filter:blur(12px)'
        ].join(';');

        const title = document.createElement('div');
        title.style.cssText = 'font-weight:600;font-size:0.92rem;color:#ff4b8b;margin-bottom:4px;display:flex;align-items:center;gap:8px;';
        title.innerHTML = '<i class="fas fa-bell"></i> <span>Anlık Tarayıcı Bildirimleri</span>';

        const desc = document.createElement('div');
        desc.style.cssText = 'font-size:0.8rem;color:#cbd5e1;line-height:1.45;margin-bottom:12px;';
        desc.textContent = iosNeedsPwa
            ? 'iPhone/iPad üzerinde mesaj ve yanıt bildirimleri almak için Paylaş menüsünden "Ana Ekrana Ekle" seçeneğini kullanın.'
            : 'Site kapalıyken bile yeni mesaj ve yorum yanıtlarını Chrome ve telefonunuzda anında alın.';

        const actions = document.createElement('div');
        actions.style.cssText = 'display:flex;gap:8px;justify-content:flex-end;';

        const dismissBtn = document.createElement('button');
        dismissBtn.type = 'button';
        dismissBtn.textContent = iosNeedsPwa ? 'Tamam' : 'Sonra';
        dismissBtn.style.cssText = 'background:rgba(255,255,255,0.08);color:#cbd5e1;border:1px solid rgba(255,255,255,0.14);border-radius:8px;padding:7px 12px;font-size:0.78rem;cursor:pointer;';
        dismissBtn.onclick = () => {
            localStorage.setItem('bldPushBannerDismissed', String(Date.now()));
            banner.remove();
        };

        actions.appendChild(dismissBtn);

        if (!iosNeedsPwa) {
            const enableBtn = document.createElement('button');
            enableBtn.type = 'button';
            enableBtn.textContent = 'Bildirimleri Aç';
            enableBtn.style.cssText = 'background:#ff4b8b;color:#fff;font-weight:700;border:none;border-radius:8px;padding:7px 14px;font-size:0.78rem;cursor:pointer;';
            enableBtn.onclick = async () => {
                enableBtn.disabled = true;
                enableBtn.textContent = 'Açılıyor...';
                try {
                    if (!window.WebPushManager) {
                        await loadScriptOnce('/elements/webPushManager.js?v=20261216-4', () => !!window.WebPushManager);
                    }
                    const res = window.WebPushManager ? await window.WebPushManager.subscribe() : { success: false };
                    if (res && res.success) {
                        localStorage.setItem('wdiNotificationsEnabled', 'true');
                        localStorage.setItem('bldiziNotificationsEnabled', 'true');
                        localStorage.removeItem('bldPushBannerDismissed');
                        showBrowserNotification('Bildirimler Aktif!', {
                            body: 'Artık site kapalıyken bile yeni mesaj ve yorum yanıtlarını alacaksınız.',
                            icon: '/elements/img/bldizi-logo-notif.png',
                            tag: 'bld-push-enabled',
                            url: '/messages'
                        });
                        banner.remove();
                    } else {
                        desc.textContent = (res && res.reason === 'PERMISSION_DENIED')
                            ? 'Bildirim izni tarayıcı tarafından reddedildi. Tarayıcı ayarlarından izin verebilirsiniz.'
                            : 'Bildirim aboneliği başlatılamadı. HTTPS veya tarayıcı bildirim ayarlarını kontrol edin.';
                        enableBtn.remove();
                    }
                } catch (err) {
                    desc.textContent = 'Bildirim aboneliği sırasında bir hata oluştu.';
                    enableBtn.disabled = false;
                    enableBtn.textContent = 'Tekrar Dene';
                }
            };
            actions.appendChild(enableBtn);
        }

        banner.appendChild(title);
        banner.appendChild(desc);
        banner.appendChild(actions);
        document.body.appendChild(banner);
    }, 2500);
}

function markReplySignatureHandled(title, body, commentId) {
    const now = Date.now();
    for (const [k, ts] of recentHandledSignatures.entries()) {
        if (now - ts > 60000) recentHandledSignatures.delete(k);
    }
    const sig = `${String(title || '').trim()}|${String(body || '').trim()}`;
    recentHandledSignatures.set(sig, now);
    if (commentId) {
        handledCommentIds.add(String(commentId));
    }
}

function wasReplyRecentlyHandled(title, body, commentId) {
    if (commentId && handledCommentIds.has(String(commentId))) {
        return true;
    }
    const sig = `${String(title || '').trim()}|${String(body || '').trim()}`;
    const ts = recentHandledSignatures.get(sig);
    return !!(ts && (Date.now() - ts) < 60000);
}

function incrementBellBadge() {
    const notifBadge = document.getElementById('notification-badge');
    if (notifBadge) {
        const current = parseInt(notifBadge.textContent || '0', 10) || 0;
        notifBadge.textContent = current + 1;
        notifBadge.style.display = 'flex';
    }
    const refreshFn = window.bldiziRefreshNotifications || window.wdiRefreshNotifications;
    if (typeof refreshFn === 'function') {
        refreshFn();
    }
}

function handleCommentReplyAlert(notifData) {
    const title = notifData.title || 'Yorumunuza Yanıt Geldi';
    const body = notifData.message || notifData.text || '';
    const commentId = notifData.commentId || null;
    if (wasReplyRecentlyHandled(title, body, commentId)) {
        return;
    }
    markReplySignatureHandled(title, body, commentId);

    const targetUrl = notifData.url
        || (notifData.slug ? `/${notifData.slug}#comments` : (notifData.contentSlug ? `/${notifData.contentSlug}#comments` : '/'));

    playNotificationSound();
    showToast({
        title,
        content: body,
        iconClass: 'fas fa-reply',
        url: targetUrl
    });

    incrementBellBadge();

    showBrowserNotification(title, {
        body,
        icon: '/elements/img/bldizi-logo-notif.png',
        tag: commentId ? `reply_${commentId}` : (notifData.id ? `notif_${notifData.id}` : `reply_${Date.now()}`),
        url: targetUrl
    });
}

function startRealtimeNotificationSync(nickname) {
    if (!nickname) return;
    syncNickname = nickname;
    if (syncTimer) {
        clearInterval(syncTimer);
    }

    const storageKey = `bld_live_seen_notifs_${nickname}`;
    const getSeenIds = () => {
        try {
            return JSON.parse(sessionStorage.getItem(storageKey) || '[]');
        } catch (e) {
            return [];
        }
    };
    const saveSeenIds = (ids) => {
        try {
            sessionStorage.setItem(storageKey, JSON.stringify(ids.slice(-100)));
        } catch (e) {}
    };

    const poll = async () => {
        if (document.visibilityState === 'hidden') return;
        updateMessageBadge(false);
        try {
            const res = await fetch('/api/notifications?limit=10', { credentials: 'include' });
            if (!res.ok) return;
            const list = await res.json();
            if (!Array.isArray(list) || list.length === 0) return;

            const hasBaseline = sessionStorage.getItem(storageKey) !== null;
            const seen = getSeenIds();
            const seenSet = new Set(seen);
            const nowMs = Date.now();
            const freshReplies = [];

            for (const item of list) {
                if (!item || !item.id || seenSet.has(item.id)) continue;
                seen.push(item.id);
                seenSet.add(item.id);

                if (item.type === 'CommentReply') {
                    const createdMs = item.createdAt ? new Date(item.createdAt).getTime() : 0;
                    const isVeryRecent = createdMs > 0 && (nowMs - createdMs) <= 30000;
                    if (hasBaseline || isVeryRecent) {
                        freshReplies.push(item);
                    }
                }
            }

            saveSeenIds(seen);

            if (freshReplies.length > 0) {
                freshReplies.reverse().forEach((n) => {
                    handleCommentReplyAlert({
                        id: n.id,
                        title: n.title,
                        message: n.message,
                        slug: n.slug,
                        url: n.slug ? `/${n.slug}#comments` : (n.contentId ? `/${n.contentId}#comments` : '/')
                    });
                });
            }
        } catch (e) {
            console.debug('Notification sync error:', e);
        }
    };

    poll();
    syncTimer = setInterval(poll, 10000);
    if (!window.__wdiNotifVisHooked) {
        window.__wdiNotifVisHooked = true;
        document.addEventListener('visibilitychange', () => {
            if (document.visibilityState === 'visible') {
                poll();
            }
        });
    }
}

function getNotifiedMessages() {
    try {
        return JSON.parse(sessionStorage.getItem('bldiziNotifiedMessages') || '[]');
    } catch (e) {
        return [];
    }
}

function addNotifiedMessage(fingerprint) {
    const notified = getNotifiedMessages();
    if (!notified.includes(fingerprint)) {
        notified.push(fingerprint);
        if (notified.length > 50) notified.shift();
        sessionStorage.setItem('bldiziNotifiedMessages', JSON.stringify(notified));
    }
}

export function updateMessageBadge(isInitialLoad = false) {
    const badge = document.getElementById('message-badge');
    if (!badge) return;

    fetch('/api/messages/conversations', { credentials: 'include' })
        .then(res => {
            if (!res.ok) throw new Error('Not logged in');
            return res.json();
        })
        .then(conversations => {
            const myNickname = localStorage.getItem('wdiUserNickname') || localStorage.getItem('bldiziUserNickname');
            const myLower = (myNickname || '').toLowerCase();
            const unreadConversations = conversations.filter(c =>
                !c.read && c.receiverNickname && c.receiverNickname.toLowerCase() === myLower
            );
            const currentUnreadCount = unreadConversations.length;

            const notifiedMessages = getNotifiedMessages();
            let triggeredCount = 0;

            if (currentUnreadCount > 0) {
                unreadConversations.forEach((conv, index) => {
                    const fingerprint = conv.id
                        ? `msgid_${conv.id}`
                        : `${conv.senderNickname}_${conv.timestamp}_${(conv.content || '').substring(0, 10)}`;
                    const alreadyNotified = notifiedMessages.includes(fingerprint);

                    if (!alreadyNotified) {
                        if (isInitialLoad) {
                            if (index === 0) {
                                triggerNotification(conv);
                                triggeredCount++;
                            }
                            addNotifiedMessage(fingerprint);
                        } else {
                            triggerNotification(conv);
                            addNotifiedMessage(fingerprint);
                            triggeredCount++;
                        }
                    } else if (isInitialLoad && index === 0 && triggeredCount === 0) {
                        triggerNotification(conv);
                        triggeredCount++;
                    }
                });

                badge.textContent = currentUnreadCount > 99 ? '99+' : currentUnreadCount;
                badge.style.display = 'flex';
            } else {
                badge.style.display = 'none';
            }

            sessionStorage.setItem('lastUnreadCount', currentUnreadCount.toString());
        })
        .catch(() => {
            badge.style.display = 'none';
        });
}

function triggerNotification(conv) {
    playNotificationSound();

    const isMessagesPage = window.location.pathname.includes('/messages');
    const activeChat = document.body.dataset.activeChat;

    if (!isMessagesPage || (activeChat && activeChat !== conv.senderNickname)) {
        showToast({
            title: conv.senderNickname,
            content: conv.content,
            iconClass: 'fas fa-message',
            url: `/messages?user=${encodeURIComponent(conv.senderNickname)}`
        });
    }

    const isCurrentActiveChat = isMessagesPage && activeChat === conv.senderNickname && !document.hidden;
    if (!isCurrentActiveChat) {
        showBrowserNotification(conv.senderNickname, {
            body: conv.content,
            icon: '/elements/img/bldizi-logo-notif.png',
            tag: `msg_${conv.senderNickname}`,
            url: `/messages?user=${encodeURIComponent(conv.senderNickname)}`
        });
    }
}

function playNotificationSound() {
    try {
        if (!audioContext) {
            audioContext = new (window.AudioContext || window.webkitAudioContext)();
        }
        if (audioContext.state === 'suspended') {
            audioContext.resume();
        }

        const playTone = (freq, startTime, duration) => {
            const oscillator = audioContext.createOscillator();
            const gainNode = audioContext.createGain();
            oscillator.connect(gainNode);
            gainNode.connect(audioContext.destination);
            oscillator.type = 'sine';
            oscillator.frequency.setValueAtTime(freq, startTime);
            gainNode.gain.setValueAtTime(0, startTime);
            gainNode.gain.linearRampToValueAtTime(0.2, startTime + 0.02);
            gainNode.gain.linearRampToValueAtTime(0, startTime + duration);
            oscillator.start(startTime);
            oscillator.stop(startTime + duration);
        };

        const now = audioContext.currentTime;
        playTone(660, now, 0.15);
        playTone(880, now + 0.1, 0.2);
    } catch (e) {
        console.debug('Audio play failed:', e);
    }
}

function showToast(info) {
    ensureToastStyles();
    let container = document.querySelector('.toast-container');
    if (!container) {
        container = document.createElement('div');
        container.className = 'toast-container';
        document.body.appendChild(container);
    }

    const title = info.title || info.senderNickname || 'Yeni Bildirim';
    const message = info.message || info.content || '';
    const iconClass = info.iconClass || 'fas fa-message';
    const targetUrl = info.url || '/messages';

    const toast = document.createElement('div');
    toast.className = 'toast-notification';

    const iconWrap = document.createElement('div');
    iconWrap.className = 'toast-icon';
    const iconEl = document.createElement('i');
    iconEl.className = iconClass;
    iconWrap.appendChild(iconEl);

    const contentWrap = document.createElement('div');
    contentWrap.className = 'toast-content';
    const titleEl = document.createElement('div');
    titleEl.className = 'toast-title';
    titleEl.textContent = title;
    const msgEl = document.createElement('div');
    msgEl.className = 'toast-message';
    msgEl.textContent = message;
    contentWrap.appendChild(titleEl);
    contentWrap.appendChild(msgEl);

    toast.appendChild(iconWrap);
    toast.appendChild(contentWrap);

    toast.onclick = () => {
        window.location.href = targetUrl;
        toast.remove();
    };

    container.appendChild(toast);

    setTimeout(() => {
        toast.classList.add('hide');
        setTimeout(() => toast.remove(), 400);
    }, 4500);
}

function disconnectWebSocket() {
    clearTimeout(reconnectTimeout);
    try {
        if (stompClient && stompClient.connected) {
            stompClient.disconnect(() => {});
        }
    } catch (e) {}
    stompClient = null;
    socket = null;
    connectedNickname = null;
}

async function connectWebSocket(explicitNickname) {
    const nickname = explicitNickname || localStorage.getItem('wdiUserNickname') || localStorage.getItem('bldiziUserNickname');
    if (!nickname) return;

    if (stompClient && stompClient.connected && connectedNickname === nickname) return;

    try {
        await ensureSocketLibraries();
        if (typeof window.SockJS !== 'function' || typeof window.Stomp === 'undefined') {
            throw new Error('WebSocket libraries unavailable');
        }

        connectedNickname = nickname;
        socket = new window.SockJS('/ws');
        stompClient = window.Stomp.over(socket);
        stompClient.debug = null;

        stompClient.connect({}, function () {
            stompClient.subscribe('/topic/messages/' + nickname, function (messageOutput) {
                try {
                    const data = JSON.parse(messageOutput.body);
                    if (data.type === 'READ_EVENT') return;
                    if (data.senderNickname && data.senderNickname.toLowerCase() === nickname.toLowerCase()) {
                        return;
                    }

                    const fp = data.id
                        ? `msgid_${data.id}`
                        : `${data.senderNickname}_${data.timestamp}_${(data.content || '').substring(0, 10)}`;
                    addNotifiedMessage(fp);

                    playNotificationSound();

                    const isMessagesPage = window.location.pathname.includes('/messages');
                    const activeChat = document.body.dataset.activeChat;
                    const isCurrentActiveChat = isMessagesPage && activeChat === data.senderNickname && !document.hidden;

                    if (!isCurrentActiveChat) {
                        showToast({
                            title: data.senderNickname,
                            content: data.content,
                            iconClass: 'fas fa-message',
                            url: `/messages?user=${encodeURIComponent(data.senderNickname)}`
                        });

                        showBrowserNotification(data.senderNickname, {
                            body: data.content,
                            icon: '/elements/img/bldizi-logo-notif.png',
                            tag: `msg_${data.senderNickname}`,
                            url: `/messages?user=${encodeURIComponent(data.senderNickname)}`
                        });
                    }

                    updateMessageBadge(false);
                } catch (e) {
                    console.error('Error processing incoming WebSocket message:', e);
                }
            });

            stompClient.subscribe('/topic/notifications/' + nickname, function (notifOutput) {
                try {
                    const notifData = JSON.parse(notifOutput.body);
                    if (notifData.type === 'COMMENT_REPLY') {
                        handleCommentReplyAlert(notifData);
                    }
                } catch (e) {
                    console.error('Error processing incoming notification WebSocket event:', e);
                }
            });
        }, function () {
            connectedNickname = null;
            clearTimeout(reconnectTimeout);
            reconnectTimeout = setTimeout(() => connectWebSocket(), 5000);
        });
    } catch (err) {
        connectedNickname = null;
        clearTimeout(reconnectTimeout);
        reconnectTimeout = setTimeout(() => connectWebSocket(), 5000);
    }
}
