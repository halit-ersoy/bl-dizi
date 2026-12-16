(function () {
    function sendHeartbeat() {
        fetch('/api/stats/heartbeat', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            }
        }).catch(err => console.debug("Heartbeat error:", err));
    }

    // Send immediately on load
    sendHeartbeat();

    // Send heartbeat every 2 minutes (matches server-side 5 min timeout comfortably)
    setInterval(sendHeartbeat, 120000);

    // Bootstrap global real-time notification listener on every page
    if (!window.__wdiMessagingBootQueued) {
        window.__wdiMessagingBootQueued = true;
        const bootNotifications = () => {
            if (window.__wdiMessagingManagerStarted) return;
            import('/homepage/js/messagingManager.js?v=20261216-3')
                .then((mod) => {
                    if (mod && typeof mod.initMessagingManager === 'function') {
                        mod.initMessagingManager();
                    }
                })
                .catch(() => {});
        };
        if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', bootNotifications);
        } else {
            bootNotifications();
        }
    }
})();
