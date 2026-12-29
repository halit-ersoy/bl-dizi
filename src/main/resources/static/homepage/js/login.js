// login.js

export function initLogin() {
    // DOM Element Referansları
    const loginBtn = document.querySelector('.login-btn');
    const loginLink = document.getElementById('login-link');
    const loginModal = document.getElementById('login-modal');
    const closeLoginModal = document.getElementById('close-modal');
    const loginSubmit = document.getElementById('login-submit');
    const formInputs = document.querySelectorAll('.form-control');

    // Kullanıcı giriş durumunu kontrol edip profil oluşturma
    async function checkAuthStatus() {
        let authCookie = localStorage.getItem('wdiUserToken');
        let userNickname = localStorage.getItem('wdiUserNickname');

        try {
            const response = await fetch('/api/user/profile', { credentials: 'include' });
            if (response.ok) {
                const data = await response.json();

                // IF user is found but banned, clear everything and logout
                if (data.isBanned) {
                    await handleLogout();
                    return;
                }

                if (data.nickname && userNickname !== data.nickname) {
                    userNickname = data.nickname;
                    localStorage.setItem('wdiUserNickname', userNickname);
                }
                if (!authCookie && (data.cookie || data.Token || data.ID)) {
                    localStorage.setItem('wdiUserToken', data.cookie || data.Token || data.ID);
                }

                const userId = data.id || data.ID || data.Id;
                const profileImgUrl = `/media/profile/${userId}?t=${new Date().getTime()}`;
                const initialLetter = (userNickname || data.nickname || 'U').charAt(0).toUpperCase();

                const profileSection = document.createElement('div');
                profileSection.className = 'profile-section';
                profileSection.innerHTML = `
                    <button class="profile-btn" aria-label="Profil">
                        <span class="profile-avatar" id="header-profile-avatar">${initialLetter}</span>
                        <span class="profile-name">${userNickname || data.nickname}</span>
                        <i class="fas fa-chevron-down"></i>
                    </button>
                    <div class="profile-dropdown">
                        <a href="/profile"><i class="fas fa-user"></i> Profilim</a>
                        <a href="/favorites"><i class="fas fa-heart"></i> Favorilerim</a>
                        <a href="/settings"><i class="fas fa-cog"></i> Ayarlar</a>
                        <a href="/requests"><i class="fas fa-film"></i> İçerik İstekleri</a>
                        <a href="/history"><i class="fas fa-clock-rotate-left"></i> İzleme Geçmişi</a>
                        <a href="#" id="feedback-open-btn"><i class="fas fa-comment-dots"></i> Geri Bildirim</a>
                        <a href="#" id="logout-btn"><i class="fas fa-sign-out-alt"></i> Çıkış Yap</a>
                    </div>
                `;
                if (loginBtn && loginBtn.parentNode) {
                    loginBtn.parentNode.replaceChild(profileSection, loginBtn);
                }

                const avatarEl = document.getElementById('header-profile-avatar');
                if (avatarEl) {
                    avatarEl.style.backgroundImage = `url('${profileImgUrl}')`;
                    avatarEl.style.backgroundSize = 'cover';
                    avatarEl.style.backgroundPosition = 'center';
                    avatarEl.style.color = "transparent";
                    avatarEl.style.backgroundColor = "transparent";

                    const imgTest = new Image();
                    imgTest.onload = () => {
                        avatarEl.style.backgroundImage = `url('${profileImgUrl}')`;
                        avatarEl.style.color = "transparent";
                        avatarEl.style.backgroundColor = "transparent";
                    };
                    imgTest.onerror = () => {
                        avatarEl.style.backgroundImage = 'none';
                        avatarEl.style.color = "white";
                        avatarEl.style.backgroundColor = ""; // Reset to CSS default 
                    };
                    imgTest.src = profileImgUrl;
                }

                // Messaging icon visibility
                const messagesWrapper = document.getElementById('messages-wrapper');
                if (messagesWrapper) {
                    const isMessagingEnabled = data.allowMessages === true || data.allowMessages === 1 || data.allowMessages === "true";
                    messagesWrapper.style.display = isMessagingEnabled ? 'block' : 'none';
                }

                const profileBtn = profileSection.querySelector('.profile-btn');
                const dropdown = profileSection.querySelector('.profile-dropdown');
                if (profileBtn && dropdown) {
                    profileBtn.addEventListener('click', () => {
                        dropdown.classList.toggle('active');
                    });
                    document.addEventListener('click', (e) => {
                        if (!profileBtn.contains(e.target) && !dropdown.contains(e.target)) {
                            dropdown.classList.remove('active');
                        }
                    });
                }

                const logoutBtn = document.getElementById('logout-btn');
                if (logoutBtn) {
                    logoutBtn.addEventListener('click', async (e) => {
                        e.preventDefault();
                        await handleLogout();
                    });
                }
            } else if (response.status === 401 || response.status === 404) {
                if (authCookie || userNickname) {
                    await handleLogout();
                }
            }
        } catch (error) {
            console.error('Auth verification failed:', error);
        }
    }

    async function handleLogout() {
        try {
            await fetch('/api/user/logout', { credentials: 'same-origin', method: 'POST' });
        } catch (e) {
            console.error('Logout error:', e);
        }

        localStorage.removeItem('wdiUserToken');
        localStorage.removeItem('wdiUserNickname');
        localStorage.removeItem('bldiziUserToken');
        document.cookie = 'wdiAuth=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/;';

        const messagesWrapper = document.getElementById('messages-wrapper');
        if (messagesWrapper) {
            messagesWrapper.style.display = 'none';
        }

        window.location.reload();
    }

    checkAuthStatus();

    // Login modal açma
    loginBtn.addEventListener('click', (e) => {
        e.preventDefault();
        loginModal.classList.add('active');
        document.body.style.overflow = 'hidden';
        setTimeout(() => {
            const emailInput = document.getElementById('email');
            if (emailInput && window.innerWidth > 768) emailInput.focus();
        }, 400);
    });

    // Login modal kapatma
    closeLoginModal.addEventListener('click', () => {
        loginModal.classList.remove('active');
        document.body.style.overflow = '';

        // Reset form fields
        document.getElementById('email').value = '';
        document.getElementById('password').value = '';

        // Reset any error styling
        loginSubmit.innerHTML = 'Giriş Yap';
        loginSubmit.style.backgroundColor = '';
        loginSubmit.style.color = '';
        loginSubmit.classList.remove('loading');
        loginSubmit.disabled = false;

        const existingRecovery = document.getElementById('account-recovery-box');
        if (existingRecovery) existingRecovery.remove();
        const existingReason = document.getElementById('ban-reason-msg');
        if (existingReason) existingReason.remove();

        // Reset form field highlighting
        formInputs.forEach(input => {
            input.value = '';
            input.parentElement.classList.remove('active');
        });
    });

    // Form input odaklanma/çıkma işlemleri
    formInputs.forEach(input => {
        input.addEventListener('focus', function () {
            this.parentElement.classList.add('active');
        });
        input.addEventListener('blur', function () {
            if (!this.value) {
                this.parentElement.classList.remove('active');
            }
        });
    });

    // Giriş Yapma İşlemleri (login submit)
    const loginForm = document.getElementById('login-form-element');
    if (loginForm) {
        loginForm.addEventListener('submit', async function (e) {
            e.preventDefault();

            const usernameOrEmailValue = document.getElementById('email').value;
            const passwordValue = document.getElementById('password').value;

            if (!usernameOrEmailValue || !passwordValue) {
                loginSubmit.innerHTML = '<i class="fas fa-times"></i> Tüm alanları doldurun';
                loginSubmit.style.backgroundColor = '#e74c3c';
                setTimeout(() => {
                    loginSubmit.innerHTML = 'Giriş Yap';
                    loginSubmit.style.backgroundColor = '';
                }, 3000);
                return;
            }

            loginSubmit.classList.add('loading');
            loginSubmit.innerHTML = '<i class="fas fa-spinner fa-spin"></i>';
            const loginData = { usernameOrEmail: usernameOrEmailValue, password: passwordValue };

            try {
                const response = await fetch('/login', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify(loginData)
                });

                if (response.status === 429) {
                    window.location.reload();
                    return;
                }

                const data = await response.json();

                // Backend'den gelen 'success' değeri boolean veya 1/0 olabilir
                const isSuccess = data.success === true || data.success === 1 || data.success === "true";

                if (isSuccess) {
                    loginSubmit.classList.remove('loading');
                    loginSubmit.innerHTML = '<i class="fas fa-check"></i> Başarılı';
                    loginSubmit.style.backgroundColor = 'var(--primary-color)';
                    localStorage.setItem('wdiUserToken', data.cookie);
                    localStorage.setItem('wdiUserNickname', data.nickname);

                    setTimeout(() => {
                        loginModal.classList.remove('active');
                        document.body.style.overflow = '';
                        document.getElementById('email').value = '';
                        document.getElementById('password').value = '';
                        window.location.reload();
                    }, 1500);
                } else if (data.recoveryRequired && data.recoveryToken) {
                    loginSubmit.classList.remove('loading');
                    loginSubmit.innerHTML = 'Giriş Yap';
                    loginSubmit.style.backgroundColor = '';
                    loginSubmit.style.color = '';
                    showAccountRecoveryPrompt(loginSubmit, data, () => {
                        loginModal.classList.remove('active');
                        document.body.style.overflow = '';
                        document.getElementById('email').value = '';
                        document.getElementById('password').value = '';
                        window.location.reload();
                    });
                } else if (data.accountDeleted) {
                    loginSubmit.classList.remove('loading');
                    const oldReason = document.getElementById('ban-reason-msg');
                    if (oldReason) oldReason.remove();
                    const oldRecovery = document.getElementById('account-recovery-box');
                    if (oldRecovery) oldRecovery.remove();

                    loginSubmit.innerHTML = '<i class="fas fa-user-xmark"></i> Hesap Silinmiş';
                    loginSubmit.style.backgroundColor = '#7f1d1d';
                    loginSubmit.style.color = '#ffffff';

                    const msgEl = document.createElement('div');
                    msgEl.id = 'ban-reason-msg';
                    msgEl.style.color = '#ff6b6b';
                    msgEl.style.fontSize = '13px';
                    msgEl.style.marginTop = '10px';
                    msgEl.style.fontWeight = '500';
                    msgEl.style.textAlign = 'center';
                    msgEl.textContent = data.message || 'Bu hesabın 3 günlük kurtarma süresi dolmuştur.';
                    loginSubmit.parentNode.insertBefore(msgEl, loginSubmit.nextSibling);

                    setTimeout(() => {
                        loginSubmit.innerHTML = 'Giriş Yap';
                        loginSubmit.style.backgroundColor = '';
                        loginSubmit.style.color = '';
                    }, 4000);
                } else {
                    loginSubmit.classList.remove('loading');

                    // Clear existing ban reason if any
                    const oldReason = document.getElementById('ban-reason-msg');
                    if (oldReason) oldReason.remove();
                    const oldRecovery = document.getElementById('account-recovery-box');
                    if (oldRecovery) oldRecovery.remove();

                    const isBannedFlag = data.isBanned || String(data.isBanned) === "1" || String(data.isBanned) === "true";
                    const isBanMessage = data.message && (data.message.includes('askıya') || data.message.includes('yasak') || data.message.includes('istesi'));
                    const notWrongCredentials = data.message && !data.message.includes('Hatali') && !data.message.includes('doldurun') && data.message !== 'Hata';

                    if (isBannedFlag || isBanMessage || notWrongCredentials) {
                        loginSubmit.innerHTML = '<i class="fas fa-ban"></i> Yasaklı Kullanıcı';
                        loginSubmit.style.backgroundColor = '#000000';
                        loginSubmit.style.color = '#ffffff';

                        // Provide reason from banReason, or fallback to message
                        const reason = data.banReason || data.message || 'Belirtilmedi';

                        const reasonEl = document.createElement('div');
                        reasonEl.id = 'ban-reason-msg';
                        reasonEl.style.color = '#ff4b4b';
                        reasonEl.style.fontSize = '14px';
                        reasonEl.style.marginTop = '10px';
                        reasonEl.style.fontWeight = '600';
                        reasonEl.style.textAlign = 'center';
                        reasonEl.innerHTML = `<i class="fas fa-exclamation-triangle"></i> Sebep: ${reason}`;
                        loginSubmit.parentNode.insertBefore(reasonEl, loginSubmit.nextSibling);

                        setTimeout(() => {
                            loginSubmit.innerHTML = 'Giriş Yap';
                            loginSubmit.style.backgroundColor = '';
                            loginSubmit.style.color = '';
                            setTimeout(() => {
                                const currentReason = document.getElementById('ban-reason-msg');
                                if (currentReason) currentReason.remove();
                            }, 8000);
                        }, 4000);
                    } else {
                        loginSubmit.innerHTML = '<i class="fas fa-times"></i> Başarısız';
                        loginSubmit.style.backgroundColor = '#e74c3c';
                        setTimeout(() => {
                            loginSubmit.innerHTML = 'Giriş Yap';
                            loginSubmit.style.backgroundColor = '';
                        }, 2000);
                    }
                }
            } catch (error) {
                loginSubmit.classList.remove('loading');
                loginSubmit.innerHTML = '<i class="fas fa-times"></i> Hata';
                loginSubmit.style.backgroundColor = '#e74c3c';
                setTimeout(() => {
                    loginSubmit.innerHTML = 'Giriş Yap';
                    loginSubmit.style.backgroundColor = '';
                }, 2000);
            }
        });
    }
}

function formatRemainingRecoveryTime(seconds) {
    const total = Math.max(0, Number(seconds) || 0);
    const days = Math.floor(total / 86400);
    const hours = Math.floor((total % 86400) / 3600);
    const minutes = Math.floor((total % 3600) / 60);
    if (days > 0) return `${days} gün ${hours} saat`;
    if (hours > 0) return `${hours} saat ${minutes} dk`;
    return `${Math.max(1, minutes)} dk`;
}

function showAccountRecoveryPrompt(anchorBtn, data, onRecovered) {
    const oldReason = document.getElementById('ban-reason-msg');
    if (oldReason) oldReason.remove();
    const oldBox = document.getElementById('account-recovery-box');
    if (oldBox) oldBox.remove();

    const box = document.createElement('div');
    box.id = 'account-recovery-box';
    box.style.cssText = [
        'margin-top: 14px',
        'padding: 16px',
        'border-radius: 14px',
        'background: rgba(243, 156, 18, 0.12)',
        'border: 1px solid rgba(243, 156, 18, 0.45)',
        'color: #fff',
        'text-align: center',
        'font-size: 13.5px',
        'line-height: 1.5'
    ].join(';');

    const title = document.createElement('div');
    title.style.cssText = 'font-weight: 700; color: #f6c453; margin-bottom: 6px; font-size: 14.5px;';
    const icon = document.createElement('i');
    icon.className = 'fas fa-clock-rotate-left';
    icon.style.marginRight = '6px';
    title.appendChild(icon);
    title.appendChild(document.createTextNode('Hesabınız Silinme Sürecinde'));

    const desc = document.createElement('p');
    desc.style.cssText = 'margin: 0 0 8px 0; color: rgba(255,255,255,0.88);';
    const nickLabel = data.nickname ? `@${data.nickname} ` : '';
    desc.textContent = `${nickLabel}hesabınızı kurtarmak ister misiniz?`;

    const remaining = document.createElement('p');
    remaining.style.cssText = 'margin: 0 0 12px 0; color: #f6c453; font-size: 12.5px; font-weight: 600;';
    remaining.textContent = `Kalan kurtarma süresi: ${formatRemainingRecoveryTime(data.remainingSeconds)}`;

    const actions = document.createElement('div');
    actions.style.cssText = 'display: flex; gap: 8px; justify-content: center; flex-wrap: wrap;';

    const recoverBtn = document.createElement('button');
    recoverBtn.type = 'button';
    recoverBtn.textContent = 'Hesabımı Kurtar';
    recoverBtn.style.cssText = 'flex: 1 1 130px; padding: 9px 14px; border: none; border-radius: 10px; background: var(--primary-color, #ff4b8b); color: #fff; font-weight: 700; cursor: pointer;';

    const cancelBtn = document.createElement('button');
    cancelBtn.type = 'button';
    cancelBtn.textContent = 'Vazgeç';
    cancelBtn.style.cssText = 'flex: 0 1 90px; padding: 9px 14px; border: 1px solid rgba(255,255,255,0.22); border-radius: 10px; background: rgba(255,255,255,0.08); color: #fff; font-weight: 600; cursor: pointer;';

    const statusMsg = document.createElement('div');
    statusMsg.style.cssText = 'margin-top: 10px; font-size: 12.5px; display: none;';

    cancelBtn.addEventListener('click', () => {
        box.remove();
        anchorBtn.disabled = false;
    });

    recoverBtn.addEventListener('click', async () => {
        recoverBtn.disabled = true;
        cancelBtn.disabled = true;
        recoverBtn.textContent = 'Kurtarılıyor...';
        statusMsg.style.display = 'none';
        try {
            const resp = await fetch('/api/user/recover-account', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'same-origin',
                body: JSON.stringify({ recoveryToken: data.recoveryToken })
            });
            const recData = await resp.json();
            if (resp.ok && recData.success) {
                localStorage.setItem('wdiUserToken', recData.cookie);
                localStorage.setItem('wdiUserNickname', recData.nickname);
                statusMsg.style.color = '#1ed760';
                statusMsg.textContent = recData.message || 'Hesabınız kurtarıldı! Yönlendiriliyorsunuz...';
                statusMsg.style.display = 'block';
                setTimeout(() => onRecovered(), 1200);
            } else {
                statusMsg.style.color = '#ff6b6b';
                statusMsg.textContent = recData.message || 'Hesap kurtarılamadı.';
                statusMsg.style.display = 'block';
                recoverBtn.disabled = false;
                cancelBtn.disabled = false;
                recoverBtn.textContent = 'Hesabımı Kurtar';
            }
        } catch (err) {
            statusMsg.style.color = '#ff6b6b';
            statusMsg.textContent = 'Sunucu ile iletişim kurulamadı.';
            statusMsg.style.display = 'block';
            recoverBtn.disabled = false;
            cancelBtn.disabled = false;
            recoverBtn.textContent = 'Hesabımı Kurtar';
        }
    });

    actions.appendChild(recoverBtn);
    actions.appendChild(cancelBtn);
    box.appendChild(title);
    box.appendChild(desc);
    box.appendChild(remaining);
    box.appendChild(actions);
    box.appendChild(statusMsg);

    anchorBtn.disabled = true;
    anchorBtn.parentNode.insertBefore(box, anchorBtn.nextSibling);
}
