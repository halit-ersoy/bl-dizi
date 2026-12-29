import { showReportModal } from '/elements/premium-modals.js';
import { escapeHtml } from '/elements/sanitize.js';

let profileState = null;
let badgeFilterCategory = 'ALL';
let badgeFilterStatus = 'ALL';
let watchStatusFilter = 'ALL';
let selectedCosmeticFrame = null;
let selectedCosmeticTitle = null;
let selectedCosmeticFrameColor = null;
let selectedCosmeticBannerTheme = null;
let selectedCosmeticBannerColor1 = null;
let selectedCosmeticBannerColor2 = null;
let selectedCosmeticNickColor = null;
let selectedCosmeticNickGlow = null;

function isValidHexColor(val) {
    return typeof val === 'string' && /^#[0-9a-fA-F]{6}$/.test(val.trim());
}

document.addEventListener('DOMContentLoaded', () => {
    initTabs();
    initBadgeFilters();
    initWatchStatusFilters();
    initBioModal();
    initPrivacyModal();
    initCosmeticsModal();
    initFollowModal();
    initCollectionModal();
    loadProfile();
});

function resolveTargetNicknameFromUrl() {
    const path = window.location.pathname.replace(/\/+$/, '');
    if (path === '/profile' || path === '') {
        return null;
    }
    const prefix = '/profile/';
    if (path.startsWith(prefix)) {
        const raw = path.slice(prefix.length);
        try {
            return decodeURIComponent(raw);
        } catch {
            return raw;
        }
    }
    return null;
}

async function loadProfile() {
    const loadingEl = document.getElementById('profile-loading');
    const errorEl = document.getElementById('profile-error-state');
    const contentEl = document.getElementById('profile-content');

    const targetNickname = resolveTargetNicknameFromUrl();
    const apiUrl = targetNickname
        ? `/api/profile/user/${encodeURIComponent(targetNickname)}`
        : '/api/profile/me';

    try {
        const response = await fetch(apiUrl, { credentials: 'include' });
        if (!response.ok) {
            if (loadingEl) loadingEl.style.display = 'none';
            if (contentEl) contentEl.style.display = 'none';

            if (response.status === 401 && !targetNickname) {
                showErrorState(
                    'fa-lock',
                    'Oturum Açmalısınız',
                    'Kendi profilinizi görüntülemek için lütfen hesabınıza giriş yapın.'
                );
            } else {
                showErrorState(
                    'fa-user-slash',
                    'Profil Bulunamadı',
                    'Aradığınız kullanıcı mevcut değil veya profil görüntülenemiyor.'
                );
            }
            return;
        }

        const data = await response.json();
        profileState = data;

        if (loadingEl) loadingEl.style.display = 'none';
        if (errorEl) errorEl.style.display = 'none';
        if (contentEl) contentEl.style.display = 'block';

        renderProfile(data);
    } catch (err) {
        console.error('Profile load error:', err);
        if (loadingEl) loadingEl.style.display = 'none';
        if (contentEl) contentEl.style.display = 'none';
        showErrorState(
            'fa-triangle-exclamation',
            'Bir Hata Oluştu',
            'Profil bilgileri yüklenirken sunucuyla bağlantı kurulamadı.'
        );
    }
}

function showErrorState(iconClass, title, desc) {
    const errorEl = document.getElementById('profile-error-state');
    const iconEl = document.getElementById('state-error-icon');
    const titleEl = document.getElementById('state-error-title');
    const descEl = document.getElementById('state-error-desc');

    if (iconEl) iconEl.className = `fas ${iconClass}`;
    if (titleEl) titleEl.textContent = title;
    if (descEl) descEl.textContent = desc;
    if (errorEl) errorEl.style.display = 'flex';
}

function renderProfile(data) {
    const p = data.profile || {};
    const stats = data.stats || {};
    const visibility = data.visibility || {};

    // Document title
    document.title = `@${p.nickname || 'Profil'} - BLD`;

    // Header navigation pill (only shown when visiting someone else's profile)
    const myProfileBtn = document.getElementById('header-my-profile-btn');
    if (myProfileBtn) {
        myProfileBtn.style.display = p.isAuthenticated && !p.isOwnProfile ? 'inline-flex' : 'none';
    }

    // Avatar + Future Frame Hook
    renderAvatar(p);

    // Profile Hero Banner Theme
    const heroEl = document.querySelector('.profile-hero');
    if (heroEl) {
        const banner = p.bannerTheme || p.achievementMeta?.bannerTheme || '';
        if (visibility.profileVisible !== false && banner) {
            heroEl.setAttribute('data-banner', banner);
        } else {
            heroEl.removeAttribute('data-banner');
        }
        const c1 = visibility.profileVisible !== false ? (p.bannerColor1 || p.achievementMeta?.bannerColor1) : null;
        const c2 = visibility.profileVisible !== false ? (p.bannerColor2 || p.achievementMeta?.bannerColor2) : null;
        if (isValidHexColor(c1)) heroEl.style.setProperty('--banner-c1', c1.trim());
        else heroEl.style.removeProperty('--banner-c1');
        if (isValidHexColor(c2)) heroEl.style.setProperty('--banner-c2', c2.trim());
        else heroEl.style.removeProperty('--banner-c2');
    }

    // Nickname, Verified, Role & Custom Nick Color/Glow
    const fullNameEl = document.getElementById('profile-fullname');
    const displayNickname = p.nickname || 'Kullanıcı';
    if (fullNameEl) {
        fullNameEl.textContent = displayNickname;
        const nCol = visibility.profileVisible !== false ? (p.nickColor || p.achievementMeta?.nickColor) : null;
        const nGlow = visibility.profileVisible !== false ? (p.nickGlow || p.achievementMeta?.nickGlow) : null;
        fullNameEl.style.color = isValidHexColor(nCol) ? nCol.trim() : '';
        fullNameEl.style.textShadow = isValidHexColor(nGlow)
            ? `0 0 10px ${nGlow.trim()}aa, 0 0 24px ${nGlow.trim()}66`
            : '';
    }

    const verifiedEl = document.getElementById('profile-verified-badge');
    if (verifiedEl) verifiedEl.style.display = p.isVerified ? 'inline-flex' : 'none';

    const roleBadgeEl = document.getElementById('profile-role-badge');
    if (roleBadgeEl) roleBadgeEl.innerHTML = buildRoleBadgeHtml(p.role);

    const privateBadgeEl = document.getElementById('profile-private-badge');
    if (privateBadgeEl) {
        privateBadgeEl.style.display = (p.isOwnProfile && p.isProfilePublic === false) ? 'inline-flex' : 'none';
    }

    const titleBadgeEl = document.getElementById('profile-title-badge');
    if (titleBadgeEl) {
        if (visibility.profileVisible !== false && p.profileTitle && p.profileTitle.name) {
            titleBadgeEl.style.setProperty('--title-color', p.profileTitle.colorHex || '#ff4081');
            titleBadgeEl.innerHTML = `<i class="fas fa-sparkles"></i> ${escapeHtml(p.profileTitle.name)}`;
            titleBadgeEl.style.display = 'inline-flex';
        } else {
            titleBadgeEl.style.display = 'none';
        }
    }

    const joinedEl = document.getElementById('profile-joined-text');
    if (joinedEl) {
        joinedEl.textContent = p.createdAt
            ? `${formatMonthYear(p.createdAt)} tarihinden beri üye`
            : 'Topluluk Üyesi';
    }

    const followStatsEl = document.getElementById('profile-follow-stats');
    const followersCountVal = document.getElementById('followers-count-val');
    const followingCountVal = document.getElementById('following-count-val');
    if (followStatsEl) {
        if (visibility.profileVisible !== false && p.followersCount !== null && p.followersCount !== undefined) {
            if (followersCountVal) followersCountVal.textContent = formatNumber(p.followersCount);
            if (followingCountVal) followingCountVal.textContent = formatNumber(p.followingCount ?? 0);
            followStatsEl.style.display = 'inline-flex';
            const fBtn = document.getElementById('btn-open-followers');
            const fgBtn = document.getElementById('btn-open-following');
            if (fBtn) fBtn.onclick = () => openFollowModal('followers');
            if (fgBtn) fgBtn.onclick = () => openFollowModal('following');
        } else {
            followStatsEl.style.display = 'none';
        }
    }

    // Future Badges & Achievement Hook (stays invisible unless enabled in future)
    renderFutureBadgesHook(p);

    const isProfileVisible = visibility.profileVisible !== false;

    // Bio
    renderBioText(isProfileVisible ? p.bio : '', p.isOwnProfile);

    // Action Buttons
    renderActions(p);

    const privateNoticeEl = document.getElementById('profile-private-notice');
    const detailsWrapperEl = document.getElementById('profile-details-wrapper');

    if (!isProfileVisible) {
        if (detailsWrapperEl) detailsWrapperEl.style.display = 'none';
        if (privateNoticeEl) {
            const noticeDesc = document.getElementById('private-notice-desc');
            if (noticeDesc) {
                noticeDesc.textContent = `@${p.nickname || 'Bu kullanıcı'} profilini ve aktivitelerini gizli tutmayı tercih ediyor.`;
            }
            privateNoticeEl.style.display = 'flex';
        }
        return;
    }

    if (privateNoticeEl) privateNoticeEl.style.display = 'none';
    if (detailsWrapperEl) detailsWrapperEl.style.display = 'block';

    // Stats
    renderStats(stats, visibility);

    // Tab labels (own vs visitor)
    const listsTabLabel = document.getElementById('tab-label-lists');
    const commentsTabLabel = document.getElementById('tab-label-comments');
    const requestsTabLabel = document.getElementById('tab-label-requests');
    const statusesTabLabel = document.getElementById('tab-label-statuses');
    if (listsTabLabel) listsTabLabel.textContent = p.isOwnProfile ? 'Listelerim' : 'Listeler';
    if (commentsTabLabel) commentsTabLabel.textContent = p.isOwnProfile ? 'Yorumlarım' : 'Yorumlar';
    if (requestsTabLabel) requestsTabLabel.textContent = p.isOwnProfile ? 'İsteklerim' : 'İstekler';
    if (statusesTabLabel) statusesTabLabel.textContent = p.isOwnProfile ? 'Durumlarım' : 'Durumlar';

    const manageListsLink = document.getElementById('manage-lists-link');
    const manageHistoryLink = document.getElementById('manage-history-link');
    if (manageListsLink) manageListsLink.style.display = p.isOwnProfile ? 'inline-flex' : 'none';
    if (manageHistoryLink) manageHistoryLink.style.display = p.isOwnProfile ? 'inline-flex' : 'none';

    // Panels
    renderRecentWatched(data.recentWatched || [], visibility.historyVisible);
    renderDistributions(data.distributions || {}, visibility.historyVisible, visibility.listsVisible);
    renderCommentsPreview(data.comments || [], visibility.commentsVisible);
    renderListsPanel(data.lists || [], visibility.listsVisible, p.isOwnProfile);
    renderCommentsPanel(data.comments || [], visibility.commentsVisible);
    renderHistoryPanel(data.history || [], visibility.historyVisible, p.isOwnProfile);
    renderWatchStatusesPanel(data.watchStatuses || [], data.watchStatusCounts || {}, visibility.historyVisible, p.isOwnProfile);
    renderRequestsPanel(data.requests || [], visibility.requestsVisible);

    const feedTabBtn = document.getElementById('tab-btn-feed');
    if (feedTabBtn) {
        feedTabBtn.style.display = p.isOwnProfile ? 'inline-flex' : 'none';
    }
    if (p.isOwnProfile) {
        renderFollowingFeed(data.followingFeed || []);
    }

    applySectionVisibility(visibility, Boolean(p.achievementMeta && p.achievementMeta.enabled), p.isOwnProfile);
}

function applySectionVisibility(visibility, badgesEnabled, isOwnProfile) {
    const showHistory = Boolean(visibility.historyVisible);
    const showLists = Boolean(visibility.listsVisible);
    const showComments = Boolean(visibility.commentsVisible);
    const showRequests = Boolean(visibility.requestsVisible);
    const showOverview = showHistory || showLists || showComments;

    const statWatched = document.querySelector('.stat-card[data-stat="watched"]');
    const statComments = document.querySelector('.stat-card[data-stat="comments"]');
    const statLists = document.querySelector('.stat-card[data-stat="lists"]');
    const statRequests = document.querySelector('.stat-card[data-stat="requests"]');
    const statBadges = document.getElementById('stat-achievements-slot');
    if (statWatched) statWatched.style.display = showHistory ? '' : 'none';
    if (statComments) statComments.style.display = showComments ? '' : 'none';
    if (statLists) statLists.style.display = showLists ? '' : 'none';
    if (statRequests) statRequests.style.display = showRequests ? '' : 'none';

    const statsGrid = document.getElementById('profile-stats-grid');
    if (statsGrid) {
        const anyStatVisible = showHistory || showComments || showLists || showRequests
            || (statBadges && statBadges.style.display !== 'none');
        statsGrid.style.display = anyStatVisible ? '' : 'none';
    }

    const recentCard = document.querySelector('.overview-recent-card');
    const distCard = document.querySelector('.overview-dist-card');
    const overviewGrid = document.querySelector('.overview-grid');
    const commentsCard = document.querySelector('.overview-comments-card');
    if (recentCard) recentCard.style.display = showHistory ? '' : 'none';
    if (distCard) distCard.style.display = (showHistory || showLists) ? '' : 'none';
    if (overviewGrid) overviewGrid.style.display = (showHistory || showLists) ? '' : 'none';
    if (commentsCard) commentsCard.style.display = showComments ? '' : 'none';

    const tabMap = {
        overview: showOverview,
        lists: showLists,
        comments: showComments,
        history: showHistory,
        statuses: showHistory,
        requests: showRequests,
        badges: badgesEnabled,
        feed: isOwnProfile
    };

    Object.entries(tabMap).forEach(([tabKey, visible]) => {
        const tabBtn = document.querySelector(`.profile-tab[data-tab="${tabKey}"]`);
        const panelEl = document.getElementById(`panel-${tabKey}`);
        if (tabBtn) {
            tabBtn.hidden = !visible;
            tabBtn.style.display = visible ? 'inline-flex' : 'none';
        }
        if (panelEl && !visible) {
            panelEl.hidden = true;
            panelEl.style.display = 'none';
            panelEl.classList.remove('active');
        }
    });

    const tabsBar = document.querySelector('.profile-tabs-bar');
    const visibleTabs = Array.from(document.querySelectorAll('.profile-tab'))
        .filter(btn => btn.style.display !== 'none' && !btn.hidden);
    if (tabsBar) {
        tabsBar.style.display = visibleTabs.length ? '' : 'none';
    }

    const activeTab = document.querySelector('.profile-tab.active');
    if (!activeTab || activeTab.style.display === 'none' || activeTab.hidden) {
        if (visibleTabs.length > 0) {
            switchTab(visibleTabs[0].dataset.tab);
        }
    }
}

function renderAvatar(profile) {
    const avatarEl = document.getElementById('profile-avatar');
    const frameEl = document.getElementById('profile-avatar-frame');
    if (!avatarEl) return;

    const initialLetter = (profile.nickname || 'U').charAt(0).toUpperCase();
    avatarEl.textContent = initialLetter;
    avatarEl.style.backgroundImage = 'none';
    avatarEl.style.color = '#0b0c10';

    if (frameEl) {
        const frameId = profile.avatarFrame || profile.achievementMeta?.frameId || '';
        frameEl.setAttribute('data-frame', frameId);
        const fColor = profile.frameColor || profile.achievementMeta?.frameColor || '';
        if (isValidHexColor(fColor)) {
            frameEl.style.setProperty('--custom-frame-color', fColor.trim());
            frameEl.setAttribute('data-has-custom-frame-color', '1');
        } else {
            frameEl.style.removeProperty('--custom-frame-color');
            frameEl.removeAttribute('data-has-custom-frame-color');
        }
    }

    if (profile.id) {
        const imgUrl = `/media/profile/${encodeURIComponent(profile.id)}?t=${Date.now()}`;
        const tester = new Image();
        tester.onload = () => {
            avatarEl.style.backgroundImage = `url('${imgUrl}')`;
            avatarEl.style.color = 'transparent';
        };
        tester.onerror = () => {
            avatarEl.style.backgroundImage = 'none';
            avatarEl.style.color = '#0b0c10';
        };
        tester.src = imgUrl;
    }
}

function renderFutureBadgesHook(profile) {
    const enabled = Boolean(profile.achievementMeta && profile.achievementMeta.enabled);
    const badgesSlot = document.getElementById('profile-badges-slot');
    const levelSlot = document.getElementById('profile-level-slot');
    const levelText = document.getElementById('profile-level-text');
    const statSlot = document.getElementById('stat-achievements-slot');
    const tabBtn = document.getElementById('tab-btn-badges');
    const panelEl = document.getElementById('panel-badges');

    if (!enabled) {
        [badgesSlot, levelSlot, statSlot, tabBtn, panelEl].forEach((el) => {
            if (!el) return;
            el.hidden = true;
            el.style.display = 'none';
        });
        return;
    }

    const badgesData = profile.badgesData || {};
    const unlockedCount = badgesData.unlockedCount || 0;
    const totalCount = badgesData.totalCount || 43;
    const completionPercent = badgesData.completionPercent || 0;
    const showcased = Array.isArray(badgesData.showcased) ? badgesData.showcased : [];
    const userLevel = badgesData.level || profile.rank?.level || 1;
    const userXp = badgesData.xp ?? profile.rank?.xp ?? 0;
    const levelName = badgesData.levelName || profile.rank?.levelName || 'Yeni İzleyici';
    const nextLevelXp = badgesData.nextLevelXp ?? profile.rank?.nextLevelXp ?? 50;
    const levelPct = badgesData.levelProgressPercent ?? profile.rank?.progressPercent ?? 0;

    const rankBar = document.getElementById('profile-rank-bar');
    if (rankBar) {
        const rankTitleEl = document.getElementById('profile-rank-title');
        const rankXpEl = document.getElementById('profile-rank-xp');
        const rankFillEl = document.getElementById('profile-rank-fill');
        if (rankTitleEl) rankTitleEl.textContent = `Sv. ${userLevel} • ${levelName}`;
        if (rankXpEl) rankXpEl.textContent = `${formatNumber(userXp)} / ${formatNumber(nextLevelXp)} XP`;
        if (rankFillEl) rankFillEl.style.width = `${Math.min(100, Math.max(0, levelPct))}%`;
        rankBar.style.display = 'block';
    }

    if (levelSlot && levelText) {
        levelText.textContent = `Sv.${userLevel} • ${unlockedCount}/${totalCount}`;
        levelSlot.hidden = false;
        levelSlot.style.display = 'inline-flex';
        levelSlot.onclick = () => switchTab('badges', true);
    }

    if (badgesSlot) {
        if (showcased.length > 0) {
            badgesSlot.innerHTML = showcased.map(b => `
                <button type="button" class="showcase-badge-pill" style="--badge-color: ${escapeHtml(b.colorHex || '#ff4081')}" title="${escapeHtml(b.description || '')}">
                    <i class="fas ${escapeHtml(b.icon || 'fa-trophy')}"></i>
                    <span>${escapeHtml(b.name)}${b.tiered && b.currentTier ? ` (Sv.${b.currentTier})` : ''}</span>
                </button>
            `).join('');
            badgesSlot.querySelectorAll('.showcase-badge-pill').forEach(btn => {
                btn.addEventListener('click', () => switchTab('badges', true));
            });
            badgesSlot.hidden = false;
            badgesSlot.style.display = 'flex';
        } else {
            badgesSlot.innerHTML = '';
            badgesSlot.style.display = 'none';
        }
    }

    if (statSlot) {
        const countEl = document.getElementById('stat-badges-count');
        const subEl = document.getElementById('stat-badges-sub');
        if (countEl) countEl.textContent = `${unlockedCount} / ${totalCount}`;
        if (subEl) subEl.textContent = `%${completionPercent} Tamamlandı`;
        statSlot.hidden = false;
        statSlot.style.display = 'flex';
        statSlot.onclick = () => switchTab('badges', true);
    }

    if (tabBtn) {
        tabBtn.hidden = false;
        tabBtn.style.display = 'inline-flex';
    }
    if (panelEl) {
        panelEl.hidden = false;
        panelEl.style.display = '';
    }

    const summaryPill = document.getElementById('badges-summary-pill');
    if (summaryPill) {
        summaryPill.textContent = `${unlockedCount} / ${totalCount} Kazanıldı (%${completionPercent})`;
    }

    renderBadgesPanel(badgesData.items || [], profile.isOwnProfile);
}

function initBadgeFilters() {
    document.querySelectorAll('#badge-category-filters .badge-filter-pill').forEach(btn => {
        btn.addEventListener('click', () => {
            document.querySelectorAll('#badge-category-filters .badge-filter-pill').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            badgeFilterCategory = btn.dataset.cat || 'ALL';
            if (profileState?.profile?.badgesData?.items) {
                renderBadgesPanel(profileState.profile.badgesData.items, profileState.profile.isOwnProfile);
            }
        });
    });

    document.querySelectorAll('#badge-status-filters .badge-status-pill').forEach(btn => {
        btn.addEventListener('click', () => {
            document.querySelectorAll('#badge-status-filters .badge-status-pill').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            badgeFilterStatus = btn.dataset.status || 'ALL';
            if (profileState?.profile?.badgesData?.items) {
                renderBadgesPanel(profileState.profile.badgesData.items, profileState.profile.isOwnProfile);
            }
        });
    });
}

function renderBadgesPanel(items, isOwnProfile) {
    const container = document.getElementById('profile-badges-container');
    if (!container) return;

    const filtered = (items || []).filter(item => {
        const catOk = badgeFilterCategory === 'ALL' || item.category === badgeFilterCategory;
        const statusOk = badgeFilterStatus === 'ALL'
            || (badgeFilterStatus === 'UNLOCKED' && item.unlocked)
            || (badgeFilterStatus === 'LOCKED' && !item.unlocked);
        return catOk && statusOk;
    });

    if (!filtered.length) {
        container.innerHTML = buildEmptyState('fa-trophy', 'Bu filtreye uygun rozet bulunamadı.');
        return;
    }

    container.innerHTML = filtered.map(b => {
        const rarityMap = {
            COMMON: { label: 'Yaygın', cls: 'rarity-common' },
            RARE: { label: 'Nadir', cls: 'rarity-rare' },
            EPIC: { label: 'Epik', cls: 'rarity-epic' },
            LEGENDARY: { label: 'Efsanevi', cls: 'rarity-legendary' },
            MYTHIC: { label: 'Mitik', cls: 'rarity-mythic' }
        };
        const r = rarityMap[(b.rarity || 'COMMON').toUpperCase()] || rarityMap.COMMON;
        const unlockedDate = b.unlockedAt ? formatRelativeDate(b.unlockedAt) : '';
        const currentTier = b.currentTier ?? (b.unlocked ? 1 : 0);
        const maxTier = b.maxTier ?? 1;
        const isFullyMaxed = b.unlocked && currentTier >= maxTier;

        const tiersHtml = b.tiered && Array.isArray(b.tiers) && b.tiers.length > 1
            ? `<div class="badge-tier-steps">
                ${b.tiers.map(t => `
                    <span class="badge-tier-step ${t.unlocked ? 'is-done' : ''}" style="--tier-color: ${escapeHtml(t.colorHex || '#ff4081')}" title="${escapeHtml(t.description || '')}">
                        <i class="fas ${t.unlocked ? 'fa-check' : 'fa-circle'}"></i> Sv.${t.tier} (${t.targetValue})
                    </span>
                `).join('')}
               </div>`
            : '';

        const progressHtml = !isFullyMaxed
            ? `<div class="badge-progress-wrap">
                    <div class="badge-progress-labels">
                        <span>${b.tiered && b.unlocked ? `Sonraki: Sv.${currentTier + 1} (${escapeHtml(b.nextTierTitle || '')})` : 'İlerleme'}</span>
                        <span>${b.currentValue ?? 0} / ${b.targetValue ?? 1} (%${b.progressPercent ?? 0})</span>
                    </div>
                    <div class="badge-progress-track">
                        <div class="badge-progress-fill" style="width: ${Math.min(100, b.progressPercent ?? 0)}%"></div>
                    </div>
               </div>`
            : '';

        const showcaseBtn = isOwnProfile && b.unlocked
            ? `<button type="button" class="btn-showcase-toggle ${b.showcased ? 'is-active' : ''}" data-code="${escapeHtml(b.code)}">
                    <i class="fas fa-star"></i> ${b.showcased ? 'Vitrinde' : 'Vitrine Ekle'}
               </button>`
            : '';

        const xpPillHtml = (b.earnedXp > 0)
            ? `<span class="badge-xp-pill">+${b.earnedXp} XP</span>`
            : '';

        return `
            <div class="badge-card ${b.unlocked ? 'is-unlocked' : 'is-locked'}" style="--badge-color: ${escapeHtml(b.colorHex || '#ff4081')}">
                <div class="badge-card-top">
                    <div class="badge-icon-box">
                        <i class="fas ${escapeHtml(b.icon || 'fa-trophy')}"></i>
                    </div>
                    <div class="badge-title-wrap">
                        <h3 class="badge-name">${escapeHtml(b.name)}${b.tiered && currentTier > 0 ? ` • Sv.${currentTier}/${maxTier}` : ''}</h3>
                        <div class="badge-meta-tags">
                            <span class="rarity-pill ${r.cls}">${r.label}</span>
                            ${xpPillHtml}
                            ${b.secret ? '<span class="rarity-pill" style="background:rgba(255,255,255,0.08);color:#ccc;">Gizli</span>' : ''}
                        </div>
                    </div>
                </div>
                <p class="badge-desc">${escapeHtml(b.description)}</p>
                ${tiersHtml}
                ${progressHtml}
                <div class="badge-card-footer">
                    <span>${b.unlocked ? `<i class="fas fa-check-circle" style="color:${escapeHtml(b.colorHex || '#ff4081')};"></i> ${b.tiered ? `Sv.${currentTier}/${maxTier}` : 'Kazanıldı'} • ${escapeHtml(unlockedDate)}` : '<i class="fas fa-lock"></i> Kilitli'}</span>
                    ${showcaseBtn}
                </div>
            </div>
        `;
    }).join('');

    container.querySelectorAll('.btn-showcase-toggle').forEach(btn => {
        btn.addEventListener('click', async () => {
            const code = btn.dataset.code;
            if (!code) return;
            btn.disabled = true;
            try {
                const res = await fetch('/api/badges/showcase', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    credentials: 'include',
                    body: JSON.stringify({ code })
                });
                const data = await res.json();
                if (res.ok && data.success && data.badges) {
                    profileState.profile.badgesData = data.badges;
                    renderFutureBadgesHook(profileState.profile);
                    showToast('Vitrin rozetleri güncellendi.');
                } else {
                    showToast(data.message || 'Vitrin güncellenemedi.');
                    btn.disabled = false;
                }
            } catch {
                showToast('Sunucu hatası oluştu.');
                btn.disabled = false;
            }
        });
    });
}

function renderBioText(bio, isOwnProfile) {
    const bioEl = document.getElementById('profile-bio');
    if (!bioEl) return;

    const trimmed = (bio || '').trim();
    if (trimmed) {
        bioEl.textContent = trimmed;
        bioEl.classList.remove('is-empty');
        bioEl.style.display = 'block';
    } else if (isOwnProfile) {
        bioEl.textContent = 'Henüz bir biyografi eklemedin. Kendinden veya favori yapımlarından bahset!';
        bioEl.classList.add('is-empty');
        bioEl.style.display = 'block';
    } else {
        bioEl.textContent = '';
        bioEl.style.display = 'none';
    }
}

function renderActions(profile) {
    const container = document.getElementById('profile-actions');
    if (!container) return;

    if (profile.isOwnProfile) {
        container.innerHTML = `
            <button type="button" class="profile-btn btn-secondary" id="btn-edit-bio">
                <i class="fas fa-pen"></i> Biyografi Düzenle
            </button>
            <button type="button" class="profile-btn btn-secondary" id="btn-cosmetics">
                <i class="fas fa-wand-magic-sparkles"></i> Çerçeve &amp; Unvan
            </button>
            <button type="button" class="profile-btn btn-secondary" id="btn-privacy-settings">
                <i class="fas fa-user-shield"></i> Gizlilik
            </button>
            <a href="/settings" class="profile-btn btn-primary-glow">
                <i class="fas fa-gear"></i> Ayarlar
            </a>
        `;

        document.getElementById('btn-edit-bio')?.addEventListener('click', openBioModal);
        document.getElementById('btn-cosmetics')?.addEventListener('click', openCosmeticsModal);
        document.getElementById('btn-privacy-settings')?.addEventListener('click', openPrivacyModal);
        return;
    }

    if (!profile.isAuthenticated) {
        container.innerHTML = '';
        return;
    }

    const canMessage = profile.allowMessages && !profile.isBlockedByMe && !profile.isBlockedByThem;
    const msgButtonHtml = canMessage
        ? `<a href="/messages?user=${encodeURIComponent(profile.nickname)}" class="profile-btn btn-primary-glow">
                <i class="fas fa-envelope"></i> Mesaj Gönder
           </a>`
        : `<button type="button" class="profile-btn btn-secondary" disabled title="Bu kullanıcıya mesaj gönderilemiyor">
                <i class="fas fa-envelope-circle-check"></i> Mesaj Kapalı
           </button>`;

    const blockBtnLabel = profile.isBlockedByMe ? 'Engeli Kaldır' : 'Engelle';
    const blockBtnIcon = profile.isBlockedByMe ? 'fa-unlock' : 'fa-ban';
    const followBtnLabel = profile.isFollowing ? 'Takip Ediliyor' : 'Takip Et';
    const followBtnIcon = profile.isFollowing ? 'fa-user-check' : 'fa-user-plus';

    container.innerHTML = `
        ${msgButtonHtml}
        <button type="button" class="profile-btn btn-secondary" id="btn-toggle-follow">
            <i class="fas ${followBtnIcon}"></i> ${followBtnLabel}
        </button>
        <button type="button" class="profile-btn btn-secondary" id="btn-toggle-block">
            <i class="fas ${blockBtnIcon}"></i> ${blockBtnLabel}
        </button>
        <button type="button" class="profile-btn btn-danger-soft" id="btn-report-user">
            <i class="fas fa-flag"></i> Bildir
        </button>
    `;

    document.getElementById('btn-toggle-follow')?.addEventListener('click', () => toggleFollowUser(profile));

    document.getElementById('btn-toggle-block')?.addEventListener('click', () => toggleBlockUser(profile));
    document.getElementById('btn-report-user')?.addEventListener('click', () => {
        showReportModal(escapeHtml(profile.nickname), 'Kullanıcı Profili', (reason) => {
            return fetch('/api/user/report', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'include',
                body: JSON.stringify({
                    nickname: profile.nickname,
                    reason: reason,
                    context: `Profil sayfasından bildirildi (@${profile.nickname})`
                })
            }).then(res => res.ok);
        });
    });
}

async function toggleFollowUser(profile) {
    const btn = document.getElementById('btn-toggle-follow');
    if (btn) btn.disabled = true;
    try {
        const res = await fetch(`/api/badges/follow/${encodeURIComponent(profile.nickname)}`, {
            method: 'POST',
            credentials: 'include'
        });
        const data = await res.json();
        if (res.ok && data.success) {
            profile.isFollowing = data.following;
            if (typeof data.followersCount === 'number') {
                profile.followersCount = data.followersCount;
                const followersCountVal = document.getElementById('followers-count-val');
                if (followersCountVal) followersCountVal.textContent = formatNumber(data.followersCount);
            }
            renderActions(profile);
            showToast(data.following ? `@${profile.nickname} takip edildi.` : 'Takipten çıkıldı.');
        } else {
            showToast(data.message || 'İşlem başarısız.');
            if (btn) btn.disabled = false;
        }
    } catch {
        showToast('Sunucu hatası oluştu.');
        if (btn) btn.disabled = false;
    }
}

async function toggleBlockUser(profile) {
    const endpoint = profile.isBlockedByMe ? '/api/messages/unblock' : '/api/messages/block';
    const btn = document.getElementById('btn-toggle-block');
    if (btn) btn.disabled = true;

    try {
        const res = await fetch(endpoint, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'include',
            body: JSON.stringify({ nickname: profile.nickname })
        });
        if (res.ok) {
            profile.isBlockedByMe = !profile.isBlockedByMe;
            renderActions(profile);
            showToast(profile.isBlockedByMe ? 'Kullanıcı engellendi.' : 'Kullanıcı engeli kaldırıldı.');
        } else {
            showToast('İşlem gerçekleştirilemedi.');
            if (btn) btn.disabled = false;
        }
    } catch {
        showToast('Sunucu hatası oluştu.');
        if (btn) btn.disabled = false;
    }
}

function renderStats(stats, visibility) {
    const watchedVal = document.getElementById('stat-watched-count');
    const watchedSub = document.getElementById('stat-watched-sub');
    if (visibility.historyVisible) {
        if (watchedVal) watchedVal.textContent = formatNumber(stats.watchedCount ?? 0);
        const mins = stats.totalWatchMinutes ?? 0;
        const durationLabel = mins >= 60 ? `${Math.floor(mins / 60)} sa ${mins % 60} dk` : `${mins} dk`;
        if (watchedSub) {
            watchedSub.textContent = `${stats.watchedMoviesCount ?? 0} Film • ${stats.watchedEpisodesCount ?? 0} Bölüm (${durationLabel})`;
        }
    }

    const commentsVal = document.getElementById('stat-comments-count');
    const commentsSub = document.getElementById('stat-comments-sub');
    if (visibility.commentsVisible) {
        if (commentsVal) commentsVal.textContent = formatNumber(stats.commentsCount ?? 0);
        if (commentsSub) commentsSub.textContent = `${formatNumber(stats.totalLikesReceived ?? 0)} Beğeni aldı`;
    }

    const listsVal = document.getElementById('stat-lists-count');
    const listsSub = document.getElementById('stat-lists-sub');
    if (visibility.listsVisible) {
        if (listsVal) listsVal.textContent = formatNumber(stats.listsCount ?? 0);
        if (listsSub) listsSub.textContent = `${formatNumber(stats.savedItemsCount ?? 0)} Kayıtlı yapım`;
    }

    const reqVal = document.getElementById('stat-requests-count');
    const reqSub = document.getElementById('stat-requests-sub');
    if (visibility.requestsVisible) {
        if (reqVal) reqVal.textContent = formatNumber(stats.requestsCount ?? 0);
        if (reqSub) reqSub.textContent = `${formatNumber(stats.completedRequestsCount ?? 0)} Eklendi`;
    }
}

function renderRecentWatched(items, isVisible) {
    const container = document.getElementById('overview-recent-list');
    const seeAllBtn = document.getElementById('overview-see-history-btn');
    if (!container) return;

    if (seeAllBtn) {
        seeAllBtn.style.display = isVisible && items.length > 0 ? 'inline-flex' : 'none';
        seeAllBtn.onclick = () => switchTab('history');
    }

    if (!isVisible) {
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının izleme geçmişi gizli.');
        return;
    }

    if (!items.length) {
        container.innerHTML = buildEmptyState('fa-tv', 'Henüz izleme geçmişi bulunmuyor.');
        return;
    }

    container.innerHTML = items.map(buildMediaTileHtml).join('');
}

function renderHistoryPanel(items, isVisible, isOwnProfile) {
    const container = document.getElementById('profile-history-container');
    if (!container) return;

    if (!isVisible) {
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının izleme geçmişi gizli.');
        return;
    }

    if (!items.length) {
        const msg = isOwnProfile
            ? 'Henüz izlediğin bir yapım yok. İzlediklerin burada listelenir.'
            : 'Henüz izlenen bir yapım bulunmuyor.';
        container.innerHTML = buildEmptyState('fa-clock-rotate-left', msg);
        return;
    }

    container.innerHTML = items.map(buildMediaTileHtml).join('');
}

function initWatchStatusFilters() {
    document.querySelectorAll('#watch-status-filters .watch-status-filter-pill').forEach(btn => {
        btn.addEventListener('click', () => {
            document.querySelectorAll('#watch-status-filters .watch-status-filter-pill').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            watchStatusFilter = btn.dataset.status || 'ALL';
            if (profileState) {
                renderWatchStatusesPanel(
                    profileState.watchStatuses || [],
                    profileState.watchStatusCounts || {},
                    profileState.visibility?.historyVisible,
                    profileState.profile?.isOwnProfile
                );
            }
        });
    });
}

function renderWatchStatusesPanel(items, counts, isVisible, isOwnProfile) {
    const container = document.getElementById('profile-statuses-container');
    const summaryEl = document.getElementById('statuses-summary-pill');
    const filtersEl = document.getElementById('watch-status-filters');
    if (!container) return;

    if (!isVisible) {
        if (filtersEl) filtersEl.style.display = 'none';
        if (summaryEl) summaryEl.textContent = 'Gizli';
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının izleme durumları gizli.');
        return;
    }

    if (filtersEl) filtersEl.style.display = 'flex';
    const totalCount = Array.isArray(items) ? items.length : 0;
    if (summaryEl) {
        summaryEl.textContent = `${totalCount} Yapım`;
    }

    const cMap = counts || {};
    const cWatching = cMap.watching ?? items.filter(i => i.status === 'WATCHING').length;
    const cCompleted = cMap.completed ?? items.filter(i => i.status === 'COMPLETED').length;

    const pillCounts = {
        ALL: totalCount,
        WATCHING: cWatching,
        COMPLETED: cCompleted
    };
    document.querySelectorAll('#watch-status-filters .watch-status-filter-pill').forEach(btn => {
        const key = btn.dataset.status || 'ALL';
        const cntSpan = btn.querySelector('.ws-pill-count');
        if (cntSpan && pillCounts[key] !== undefined) {
            cntSpan.textContent = pillCounts[key];
        }
    });

    const filtered = watchStatusFilter === 'ALL'
        ? items
        : items.filter(it => it.status === watchStatusFilter);

    if (!filtered.length) {
        const msg = totalCount === 0
            ? (isOwnProfile ? 'Henüz bir yapım durumu belirlemedin. Dizi veya izleme sayfalarından durum seçebilirsin.' : 'Henüz kaydedilmiş bir yapım durumu yok.')
            : 'Bu duruma ait yapım bulunamadı.';
        container.innerHTML = buildEmptyState('fa-layer-group', msg);
        return;
    }

    const statusMeta = {
        WATCHING: { label: 'İzliyorum', cls: 'ws-watching', icon: 'fa-play-circle' },
        COMPLETED: { label: 'Tamamladım', cls: 'ws-completed', icon: 'fa-check-circle' }
    };

    container.innerHTML = filtered.map(item => {
        const slug = item.slug || item.contentId || '';
        const href = slug ? `/${encodeURIComponent(slug)}` : '#';
        const imgUrl = item.image || (item.contentId ? `/media/image/${encodeURIComponent(item.contentId)}` : '/elements/img/default_movie.jpg');
        const title = escapeHtml(item.title || 'İçerik');
        const typeLabel = item.contentType === 'movie' ? 'Film' : (item.contentType === 'episode' ? 'Bölüm' : 'Dizi');
        const st = statusMeta[item.status] || { label: item.status || '', cls: '', icon: 'fa-bookmark' };
        const updatedText = item.updatedAt ? formatRelativeDate(item.updatedAt) : '';

        return `
            <a href="${href}" class="media-tile">
                <div class="media-tile-poster">
                    <img src="${imgUrl}" alt="${title}" loading="lazy" onerror="this.src='/elements/img/default_movie.jpg'">
                    <span class="media-type-pill">${typeLabel}</span>
                    <span class="media-status-badge ${st.cls}"><i class="fas ${st.icon}"></i> ${st.label}</span>
                </div>
                <div class="media-tile-info">
                    <span class="media-tile-title" title="${title}">${title}</span>
                    <span class="media-tile-meta">${escapeHtml(updatedText)}</span>
                </div>
            </a>
        `;
    }).join('');
}

function buildMediaTileHtml(item) {
    const slug = item.targetSlug || item.contentId || '';
    const href = slug ? `/${encodeURIComponent(slug)}` : '#';
    const imageId = item.imageId || item.contentId;
    const imgUrl = imageId ? `/media/image/${encodeURIComponent(imageId)}` : '/elements/img/default_movie.jpg';
    const title = escapeHtml(item.displayName || 'İçerik');
    const typeLabel = item.contentType === 'movie' ? 'Film' : (item.contentType === 'episode' ? 'Bölüm' : 'Dizi');
    const watchedText = item.watchedAt ? formatRelativeDate(item.watchedAt) : '';

    return `
        <a href="${href}" class="media-tile">
            <div class="media-tile-poster">
                <img src="${imgUrl}" alt="${title}" loading="lazy" onerror="this.src='/elements/img/default_movie.jpg'">
                <span class="media-type-pill">${typeLabel}</span>
            </div>
            <div class="media-tile-info">
                <span class="media-tile-title" title="${title}">${title}</span>
                <span class="media-tile-meta">${escapeHtml(watchedText)}</span>
            </div>
        </a>
    `;
}

function renderDistributions(distributions, historyVisible, listsVisible) {
    const genresEl = document.getElementById('dist-genres-list');
    const countriesEl = document.getElementById('dist-countries-list');

    if (!historyVisible && !listsVisible) {
        const locked = buildEmptyState('fa-lock', 'İzleme profili gizlilik nedeniyle görüntülenemiyor.');
        if (genresEl) genresEl.innerHTML = locked;
        if (countriesEl) countriesEl.innerHTML = '';
        return;
    }

    renderDistributionBars(genresEl, distributions.topGenres || [], 'Henüz tür verisi oluşmadı.');
    renderDistributionBars(countriesEl, distributions.topCountries || [], 'Henüz ülke verisi oluşmadı.');
}

function renderDistributionBars(container, items, emptyText) {
    if (!container) return;
    if (!items.length) {
        container.innerHTML = `<div class="empty-panel-state" style="padding: 14px 10px;"><span>${escapeHtml(emptyText)}</span></div>`;
        return;
    }

    container.innerHTML = items.map(item => `
        <div class="dist-bar-item">
            <div class="dist-bar-top">
                <span>${escapeHtml(item.label)}</span>
                <span class="dist-bar-count">${item.count} (${item.percent}%)</span>
            </div>
            <div class="dist-bar-track">
                <div class="dist-bar-fill" style="width: ${Math.min(100, Math.max(4, item.percent))}%"></div>
            </div>
        </div>
    `).join('');
}

function renderListsPanel(lists, isVisible, isOwnProfile) {
    const container = document.getElementById('profile-lists-container');
    if (!container) return;

    if (!isVisible) {
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının listeleri gizli.');
        return;
    }

    if (!lists.length) {
        const msg = isOwnProfile
            ? 'Henüz oluşturduğun bir liste yok. Favorilerim sayfasından yeni liste oluşturabilirsin.'
            : 'Kullanıcının henüz bir listesi yok.';
        container.innerHTML = buildEmptyState('fa-bookmark', msg);
        return;
    }

    container.innerHTML = lists.map((list, idx) => {
        const items = list.items || [];
        const total = list.itemCount ?? items.length;
        const postersHtml = items.length
            ? `<div class="list-posters-strip">
                    ${items.slice(0, 4).map(it => `
                        <div class="list-mini-poster" title="${escapeHtml(it.title)}">
                            <img src="${it.image || '/elements/img/default_movie.jpg'}" alt="${escapeHtml(it.title)}" loading="lazy" onerror="this.src='/elements/img/default_movie.jpg'">
                        </div>
                    `).join('')}
               </div>`
            : `<div class="empty-panel-state" style="padding: 18px 10px;"><span>Bu listede henüz yapım yok.</span></div>`;

        return `
            <div class="list-showcase-card list-showcase-clickable" role="button" tabindex="0" data-list-index="${idx}" title="Tüm yapımları görüntüle">
                <div class="list-showcase-header">
                    <h3 class="list-showcase-title">${escapeHtml(list.name || 'Liste')}</h3>
                    <span class="list-count-badge">${total} Yapım</span>
                </div>
                ${postersHtml}
                <div class="list-showcase-footer">
                    <span>Tümünü Gör (${total})</span>
                    <i class="fas fa-arrow-right"></i>
                </div>
            </div>
        `;
    }).join('');

    container.querySelectorAll('.list-showcase-clickable').forEach(card => {
        const openHandler = () => {
            const idx = Number(card.dataset.listIndex);
            const targetList = lists[idx];
            if (targetList) openCollectionModal(targetList);
        };
        card.addEventListener('click', openHandler);
        card.addEventListener('keydown', (e) => {
            if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                openHandler();
            }
        });
    });
}

let activeCollectionModalList = null;

function initCollectionModal() {
    const modal = document.getElementById('collection-detail-modal');
    const closeBtn = document.getElementById('close-collection-modal');
    const searchInput = document.getElementById('collection-modal-search');
    if (!modal) return;

    const closeModal = () => {
        modal.style.display = 'none';
        activeCollectionModalList = null;
        syncModalScrollLock();
    };

    if (closeBtn) closeBtn.addEventListener('click', closeModal);
    modal.addEventListener('click', (e) => {
        if (e.target === modal) closeModal();
    });
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && modal.style.display === 'flex') {
            closeModal();
        }
    });

    if (searchInput) {
        searchInput.addEventListener('input', () => {
            renderCollectionModalItems();
        });
    }
}

function openCollectionModal(list) {
    const modal = document.getElementById('collection-detail-modal');
    const titleEl = document.getElementById('collection-modal-title');
    const countEl = document.getElementById('collection-modal-count');
    const searchWrap = document.getElementById('collection-modal-search-wrap');
    const searchInput = document.getElementById('collection-modal-search');
    if (!modal) return;

    activeCollectionModalList = list;
    const items = Array.isArray(list.items) ? list.items : [];
    const total = list.itemCount ?? items.length;

    if (titleEl) titleEl.textContent = list.name || 'Koleksiyon';
    if (countEl) countEl.textContent = `${total} Yapım`;
    if (searchInput) searchInput.value = '';
    if (searchWrap) searchWrap.style.display = items.length > 6 ? 'flex' : 'none';

    renderCollectionModalItems();
    modal.style.display = 'flex';
    syncModalScrollLock();
}

function renderCollectionModalItems() {
    const grid = document.getElementById('collection-modal-grid');
    if (!grid || !activeCollectionModalList) return;

    const items = Array.isArray(activeCollectionModalList.items) ? activeCollectionModalList.items : [];
    const q = (document.getElementById('collection-modal-search')?.value || '').trim().toLowerCase();
    const filtered = q
        ? items.filter(it => (it.title || '').toLowerCase().includes(q))
        : items;

    if (!filtered.length) {
        grid.innerHTML = buildEmptyState('fa-bookmark', q ? 'Aramaya uygun yapım bulunamadı.' : 'Bu koleksiyonda henüz yapım bulunmuyor.');
        return;
    }

    grid.innerHTML = filtered.map(it => {
        const slug = it.slug || it.videoId || '';
        const href = slug ? `/${encodeURIComponent(slug)}` : '#';
        const imgUrl = it.image || (it.videoId ? `/media/image/${encodeURIComponent(it.videoId)}` : '/elements/img/default_movie.jpg');
        const title = escapeHtml(it.title || 'İçerik');
        const typeLabel = it.type === 'movie' ? 'Film' : 'Dizi';
        const yearText = it.year ? String(it.year) : '';

        return `
            <a href="${href}" class="media-tile">
                <div class="media-tile-poster">
                    <img src="${imgUrl}" alt="${title}" loading="lazy" onerror="this.src='/elements/img/default_movie.jpg'">
                    <span class="media-type-pill">${typeLabel}</span>
                </div>
                <div class="media-tile-info">
                    <span class="media-tile-title" title="${title}">${title}</span>
                    ${yearText ? `<span class="media-tile-meta">${escapeHtml(yearText)}</span>` : ''}
                </div>
            </a>
        `;
    }).join('');
}

function renderCommentsPreview(comments, isVisible) {
    const container = document.getElementById('overview-comments-preview');
    const seeAllBtn = document.getElementById('overview-see-comments-btn');
    if (!container) return;

    if (seeAllBtn) {
        seeAllBtn.style.display = isVisible && comments.length > 0 ? 'inline-flex' : 'none';
        seeAllBtn.onclick = () => switchTab('comments');
    }

    if (!isVisible) {
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının yorumları gizli.');
        return;
    }

    if (!comments.length) {
        container.innerHTML = buildEmptyState('fa-comment-slash', 'Henüz yapılmış yorum bulunmuyor.');
        return;
    }

    container.innerHTML = comments.slice(0, 4).map(buildCommentCardHtml).join('');
    bindSpoilerReveals(container);
}

function renderCommentsPanel(comments, isVisible) {
    const container = document.getElementById('profile-comments-container');
    if (!container) return;

    if (!isVisible) {
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının yorumları gizli.');
        return;
    }

    if (!comments.length) {
        container.innerHTML = buildEmptyState('fa-comment-slash', 'Henüz yapılmış yorum bulunmuyor.');
        return;
    }

    container.innerHTML = comments.map(buildCommentCardHtml).join('');
    bindSpoilerReveals(container);
}

function buildCommentCardHtml(c) {
    const slug = c.contentSlug || c.contentId || '';
    const href = slug ? `/${encodeURIComponent(slug)}` : '#';
    const contentName = escapeHtml(c.contentName || 'İçerik');
    const commentText = escapeHtml(c.comment || '');
    const dateStr = c.date ? formatRelativeDate(c.date) : '';
    const isApproved = c.isApproved === true || c.isApproved === 1;
    const isSpoiler = c.spoiler === true || c.spoiler === 1;

    return `
        <div class="profile-comment-card">
            <div class="comment-card-top">
                <a href="${href}" class="comment-content-link">
                    <i class="fas fa-clapperboard"></i> ${contentName}
                </a>
                <div class="comment-badges-meta">
                    ${!isApproved ? '<span class="pending-pill">Onay Bekliyor</span>' : ''}
                    ${isSpoiler ? '<span class="spoiler-tag">Spoiler</span>' : ''}
                    <span>${escapeHtml(dateStr)}</span>
                </div>
            </div>
            <div class="comment-body-text ${isSpoiler ? 'spoiler-blurred' : ''}" ${isSpoiler ? 'title="Spoilerı görmek için tıklayın"' : ''}>
                ${commentText}
            </div>
            <div class="comment-card-footer">
                <span class="comment-likes-pill">
                    <i class="fas fa-heart"></i> ${c.likeCount ?? 0} Beğeni
                </span>
                <a href="${href}" class="section-link-btn">İçeriğe Git <i class="fas fa-arrow-right"></i></a>
            </div>
        </div>
    `;
}

function bindSpoilerReveals(container) {
    container.querySelectorAll('.comment-body-text.spoiler-blurred').forEach(el => {
        el.addEventListener('click', () => el.classList.remove('spoiler-blurred'));
    });
}

function renderRequestsPanel(requests, isVisible) {
    const container = document.getElementById('profile-requests-container');
    if (!container) return;

    if (!isVisible) {
        container.innerHTML = buildEmptyState('fa-lock', 'Bu kullanıcının içerik istekleri gizli.');
        return;
    }

    if (!requests.length) {
        container.innerHTML = buildEmptyState('fa-wand-sparkles', 'Henüz oluşturulmuş içerik isteği bulunmuyor.');
        return;
    }

    container.innerHTML = requests.map(req => {
        const statusInfo = mapRequestStatus(req.status);
        const typeLabel = req.contentType === 'movie' ? 'Film' : 'Dizi';
        const posterHtml = req.posterUrl
            ? `<img src="${escapeHtml(req.posterUrl)}" alt="${escapeHtml(req.title)}" class="request-mini-poster" loading="lazy">`
            : `<div class="request-mini-poster-placeholder"><i class="fas fa-film"></i></div>`;

        return `
            <div class="request-mini-card">
                ${posterHtml}
                <div class="request-mini-info">
                    <h3 class="request-mini-title" title="${escapeHtml(req.title)}">${escapeHtml(req.title)}</h3>
                    <div class="request-mini-meta">
                        ${typeLabel}${req.releaseYear ? ` • ${req.releaseYear}` : ''}
                    </div>
                    <div class="request-mini-badges">
                        <span class="req-status-pill ${statusInfo.cls}">${statusInfo.label}</span>
                        <span class="req-votes-pill"><i class="fas fa-arrow-up"></i> ${req.voteCount ?? 1} Oy</span>
                    </div>
                </div>
            </div>
        `;
    }).join('');
}

function mapRequestStatus(status) {
    const upper = (status || 'PENDING').toUpperCase();
    if (upper === 'COMPLETED' || upper === 'APPROVED' || upper === 'EKLENDI') {
        return { label: 'Eklendi', cls: 'completed' };
    }
    if (upper === 'REJECTED' || upper === 'DECLINED') {
        return { label: 'Reddedildi', cls: 'rejected' };
    }
    return { label: 'Beklemede', cls: 'pending' };
}

function buildRoleBadgeHtml(role) {
    if (!role) return '';
    const upper = role.toUpperCase();
    if (upper === 'ADMIN') return '<span class="role-badge admin"><i class="fas fa-shield-alt"></i> Admin</span>';
    if (upper === 'SUPER_ADMIN') return '<span class="role-badge super-admin"><i class="fas fa-crown"></i> Süper Admin</span>';
    if (upper === 'KURUCU') return '<span class="role-badge founder"><i class="fas fa-crown"></i> Kurucu</span>';
    if (upper === 'GELISTIRICI') return '<span class="role-badge developer"><i class="fas fa-code"></i> Geliştirici</span>';
    if (upper === 'CEVIRMEN') return '<span class="role-badge translator"><i class="fas fa-language"></i> Çevirmen</span>';
    return '';
}

function buildEmptyState(icon, message) {
    return `
        <div class="empty-panel-state">
            <i class="fas ${icon}"></i>
            <span>${escapeHtml(message)}</span>
        </div>
    `;
}

/* --- Tabs --- */
function initTabs() {
    document.querySelectorAll('.profile-tab').forEach(btn => {
        btn.addEventListener('click', () => switchTab(btn.dataset.tab));
    });
}

function switchTab(tabName, scrollToPanel = false) {
    if (!tabName) return;
    document.querySelectorAll('.profile-tab').forEach(btn => {
        btn.classList.toggle('active', btn.dataset.tab === tabName);
    });
    const targetPanel = document.getElementById(`panel-${tabName}`);
    document.querySelectorAll('.profile-panel').forEach(panel => {
        const isTarget = panel.id === `panel-${tabName}`;
        panel.classList.toggle('active', isTarget);
        if (isTarget) {
            panel.hidden = false;
            panel.style.display = '';
        }
    });
    if (scrollToPanel && targetPanel) {
        targetPanel.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
}

/* --- Bio Modal --- */
function initBioModal() {
    const modal = document.getElementById('bio-modal');
    const closeBtn = document.getElementById('close-bio-modal');
    const cancelBtn = document.getElementById('cancel-bio-btn');
    const saveBtn = document.getElementById('save-bio-btn');
    const textarea = document.getElementById('bio-textarea');
    const counter = document.getElementById('bio-char-count');

    if (textarea && counter) {
        textarea.addEventListener('input', () => {
            counter.textContent = String(textarea.value.length);
        });
    }

    const closeModal = () => {
        if (modal) modal.style.display = 'none';
        syncModalScrollLock();
    };

    closeBtn?.addEventListener('click', closeModal);
    cancelBtn?.addEventListener('click', closeModal);
    window.addEventListener('click', (e) => {
        if (e.target === modal) closeModal();
    });

    saveBtn?.addEventListener('click', async () => {
        const bio = (textarea?.value || '').trim();
        saveBtn.disabled = true;
        saveBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Kaydediliyor...';

        try {
            const res = await fetch('/api/profile/bio', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'include',
                body: JSON.stringify({ bio })
            });
            const data = await res.json();
            if (res.ok && data.success) {
                if (profileState?.profile) {
                    profileState.profile.bio = data.bio || '';
                }
                renderBioText(data.bio || '', true);
                closeModal();
                showToast('Biyografi güncellendi.');
            } else {
                showToast(data.message || 'Biyografi güncellenemedi.');
            }
        } catch {
            showToast('Sunucu hatası oluştu.');
        } finally {
            saveBtn.disabled = false;
            saveBtn.innerHTML = '<i class="fas fa-check"></i> Kaydet';
        }
    });
}

function openBioModal() {
    const modal = document.getElementById('bio-modal');
    const textarea = document.getElementById('bio-textarea');
    const counter = document.getElementById('bio-char-count');
    if (!modal || !textarea) return;

    const currentBio = profileState?.profile?.bio || '';
    textarea.value = currentBio;
    if (counter) counter.textContent = String(currentBio.length);
    modal.style.display = 'flex';
    syncModalScrollLock();
    textarea.focus();
}

/* --- Privacy Modal --- */
function initPrivacyModal() {
    const modal = document.getElementById('privacy-modal');
    const closeBtn = document.getElementById('close-privacy-modal');
    const cancelBtn = document.getElementById('cancel-privacy-btn');
    const saveBtn = document.getElementById('save-privacy-btn');
    const publicCheckbox = document.getElementById('privacy-profile-public');
    const subToggles = document.getElementById('privacy-sub-toggles');

    const syncSubTogglesState = () => {
        if (subToggles && publicCheckbox) {
            subToggles.classList.toggle('is-disabled', !publicCheckbox.checked);
        }
    };

    publicCheckbox?.addEventListener('change', syncSubTogglesState);

    const closeModal = () => {
        if (modal) modal.style.display = 'none';
        syncModalScrollLock();
    };

    closeBtn?.addEventListener('click', closeModal);
    cancelBtn?.addEventListener('click', closeModal);
    window.addEventListener('click', (e) => {
        if (e.target === modal) closeModal();
    });

    saveBtn?.addEventListener('click', async () => {
        const payload = {
            isProfilePublic: Boolean(publicCheckbox?.checked),
            showWatchHistory: Boolean(document.getElementById('privacy-history')?.checked),
            showLists: Boolean(document.getElementById('privacy-lists')?.checked),
            showComments: Boolean(document.getElementById('privacy-comments')?.checked),
            showRequests: Boolean(document.getElementById('privacy-requests')?.checked)
        };

        saveBtn.disabled = true;
        saveBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Kaydediliyor...';

        try {
            const res = await fetch('/api/profile/privacy', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'include',
                body: JSON.stringify(payload)
            });
            const data = await res.json();
            if (res.ok && data.success) {
                if (profileState?.profile) {
                    profileState.profile.privacy = data.privacy;
                    profileState.profile.isProfilePublic = data.privacy.isProfilePublic;
                    const privateBadgeEl = document.getElementById('profile-private-badge');
                    if (privateBadgeEl) {
                        privateBadgeEl.style.display = data.privacy.isProfilePublic ? 'none' : 'inline-flex';
                    }
                }
                closeModal();
                showToast('Gizlilik tercihleri kaydedildi.');
            } else {
                showToast(data.message || 'Tercihler kaydedilemedi.');
            }
        } catch {
            showToast('Sunucu hatası oluştu.');
        } finally {
            saveBtn.disabled = false;
            saveBtn.innerHTML = '<i class="fas fa-floppy-disk"></i> Tercihleri Kaydet';
        }
    });
}

function openPrivacyModal() {
    const modal = document.getElementById('privacy-modal');
    if (!modal) return;
    const priv = profileState?.profile?.privacy || {};
    const publicBox = document.getElementById('privacy-profile-public');
    const subToggles = document.getElementById('privacy-sub-toggles');
    const histBox = document.getElementById('privacy-history');
    const listBox = document.getElementById('privacy-lists');
    const commBox = document.getElementById('privacy-comments');
    const reqBox = document.getElementById('privacy-requests');

    if (publicBox) publicBox.checked = priv.isProfilePublic !== false;
    if (histBox) histBox.checked = priv.showWatchHistory !== false;
    if (listBox) listBox.checked = priv.showLists !== false;
    if (commBox) commBox.checked = priv.showComments !== false;
    if (reqBox) reqBox.checked = priv.showRequests !== false;
    if (subToggles && publicBox) {
        subToggles.classList.toggle('is-disabled', !publicBox.checked);
    }

    modal.style.display = 'flex';
    syncModalScrollLock();
}

/* --- Cosmetics Modal --- */
let activeCosmeticTab = 'frames';
let lockedScrollY = 0;
let isModalScrollLocked = false;

function syncModalScrollLock() {
    const hasOpenModal = Array.from(document.querySelectorAll('.modal'))
        .some(el => getComputedStyle(el).display !== 'none' && el.style.display === 'flex');

    if (hasOpenModal && !isModalScrollLocked) {
        lockedScrollY = window.scrollY || window.pageYOffset || 0;
        document.documentElement.classList.add('profile-modal-open');
        document.body.classList.add('profile-modal-open');
        document.body.style.top = `-${lockedScrollY}px`;
        isModalScrollLocked = true;
    } else if (!hasOpenModal && isModalScrollLocked) {
        document.documentElement.classList.remove('profile-modal-open');
        document.body.classList.remove('profile-modal-open');
        document.body.style.top = '';
        window.scrollTo(0, lockedScrollY);
        isModalScrollLocked = false;
    }
}

function switchCosmeticTab(tabKey) {
    activeCosmeticTab = tabKey || 'frames';
    document.querySelectorAll('#cosmetics-tabs-bar .cosmetics-tab-btn').forEach(btn => {
        btn.classList.toggle('active', btn.dataset.cosmeticTab === activeCosmeticTab);
    });
    document.querySelectorAll('.cosmetics-tab-body .cosmetics-pane').forEach(pane => {
        pane.classList.toggle('active', pane.id === `cosmetic-pane-${activeCosmeticTab}`);
    });
}

function initCosmeticsModal() {
    const modal = document.getElementById('cosmetics-modal');
    const closeBtn = document.getElementById('close-cosmetics-modal');
    const cancelBtn = document.getElementById('cancel-cosmetics-btn');
    const saveBtn = document.getElementById('save-cosmetics-btn');
    const resetAllBtn = document.getElementById('reset-all-cosmetics-btn');

    const closeModal = () => {
        if (modal) modal.style.display = 'none';
        syncModalScrollLock();
    };

    closeBtn?.addEventListener('click', closeModal);
    cancelBtn?.addEventListener('click', closeModal);
    window.addEventListener('click', (e) => {
        if (e.target === modal) closeModal();
    });

    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && modal?.style.display === 'flex') closeModal();
    });

    document.querySelectorAll('#cosmetics-tabs-bar .cosmetics-tab-btn').forEach(btn => {
        btn.addEventListener('click', () => switchCosmeticTab(btn.dataset.cosmeticTab));
    });

    resetAllBtn?.addEventListener('click', () => {
        selectedCosmeticFrame = null;
        selectedCosmeticTitle = null;
        selectedCosmeticFrameColor = null;
        selectedCosmeticBannerTheme = null;
        selectedCosmeticBannerColor1 = null;
        selectedCosmeticBannerColor2 = null;
        selectedCosmeticNickColor = null;
        selectedCosmeticNickGlow = null;
        renderCosmeticsModalOptions(profileState?.profile?.cosmetics || {});
    });

    saveBtn?.addEventListener('click', async () => {
        saveBtn.disabled = true;
        saveBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Uygulanıyor...';
        try {
            const res = await fetch('/api/profile/cosmetics', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                credentials: 'include',
                body: JSON.stringify({
                    avatarFrame: selectedCosmeticFrame,
                    profileTitle: selectedCosmeticTitle,
                    frameColor: selectedCosmeticFrameColor,
                    bannerTheme: selectedCosmeticBannerTheme,
                    bannerColor1: selectedCosmeticBannerColor1,
                    bannerColor2: selectedCosmeticBannerColor2,
                    nickColor: selectedCosmeticNickColor,
                    nickGlow: selectedCosmeticNickGlow
                })
            });
            const data = await res.json();
            if (res.ok && data.success && data.cosmetics) {
                if (profileState?.profile) {
                    profileState.profile.cosmetics = data.cosmetics;
                    profileState.profile.avatarFrame = data.cosmetics.activeFrame || null;
                    profileState.profile.profileTitle = data.cosmetics.activeTitle || null;
                    profileState.profile.frameColor = data.cosmetics.frameColor || null;
                    profileState.profile.bannerTheme = data.cosmetics.activeBannerTheme || null;
                    profileState.profile.bannerColor1 = data.cosmetics.bannerColor1 || null;
                    profileState.profile.bannerColor2 = data.cosmetics.bannerColor2 || null;
                    profileState.profile.nickColor = data.cosmetics.nickColor || null;
                    profileState.profile.nickGlow = data.cosmetics.nickGlow || null;
                    if (profileState.profile.achievementMeta) {
                        profileState.profile.achievementMeta.frameId = data.cosmetics.activeFrame || null;
                        profileState.profile.achievementMeta.frameColor = data.cosmetics.frameColor || null;
                        profileState.profile.achievementMeta.bannerTheme = data.cosmetics.activeBannerTheme || null;
                        profileState.profile.achievementMeta.bannerColor1 = data.cosmetics.bannerColor1 || null;
                        profileState.profile.achievementMeta.bannerColor2 = data.cosmetics.bannerColor2 || null;
                        profileState.profile.achievementMeta.nickColor = data.cosmetics.nickColor || null;
                        profileState.profile.achievementMeta.nickGlow = data.cosmetics.nickGlow || null;
                    }
                    renderProfile(profileState);
                }
                closeModal();
                showToast('Profil görünümü güncellendi.');
            } else {
                showToast(data.message || 'Güncelleme başarısız.');
            }
        } catch {
            showToast('Sunucu hatası oluştu.');
        } finally {
            saveBtn.disabled = false;
            saveBtn.innerHTML = '<i class="fas fa-check"></i> Uygula';
        }
    });
}

function openCosmeticsModal() {
    const modal = document.getElementById('cosmetics-modal');
    const cosmetics = profileState?.profile?.cosmetics || {};
    selectedCosmeticFrame = cosmetics.activeFrame || null;
    selectedCosmeticTitle = cosmetics.activeTitle?.code || null;
    selectedCosmeticFrameColor = cosmetics.frameColor || null;
    selectedCosmeticBannerTheme = cosmetics.activeBannerTheme || null;
    selectedCosmeticBannerColor1 = cosmetics.bannerColor1 || null;
    selectedCosmeticBannerColor2 = cosmetics.bannerColor2 || null;
    selectedCosmeticNickColor = cosmetics.nickColor || null;
    selectedCosmeticNickGlow = cosmetics.nickGlow || null;

    switchCosmeticTab('frames');
    renderCosmeticsModalOptions(cosmetics);
    if (modal) modal.style.display = 'flex';
    syncModalScrollLock();
}

function updateLiveCosmeticsPreview(cosmetics) {
    const profile = profileState?.profile || {};
    const rank = cosmetics?.rank || profile.rank || {};
    const rankTextEl = document.getElementById('cosmetics-modal-rank-text');
    if (rankTextEl) {
        const lvl = rank.level || profile.badgesData?.level || 1;
        const xp = rank.xp ?? profile.badgesData?.xp ?? 0;
        rankTextEl.textContent = `Sv. ${lvl} • ${formatNumber(xp)} XP`;
    }

    const previewCard = document.getElementById('cosmetics-live-preview');
    if (previewCard) {
        previewCard.setAttribute('data-banner', selectedCosmeticBannerTheme || '');
        if (isValidHexColor(selectedCosmeticBannerColor1)) {
            previewCard.style.setProperty('--banner-c1', selectedCosmeticBannerColor1);
        } else {
            previewCard.style.removeProperty('--banner-c1');
        }
        if (isValidHexColor(selectedCosmeticBannerColor2)) {
            previewCard.style.setProperty('--banner-c2', selectedCosmeticBannerColor2);
        } else {
            previewCard.style.removeProperty('--banner-c2');
        }
    }

    const liveFrame = document.getElementById('cosmetics-live-frame');
    if (liveFrame) {
        liveFrame.setAttribute('data-frame', selectedCosmeticFrame || '');
        if (isValidHexColor(selectedCosmeticFrameColor)) {
            liveFrame.style.setProperty('--custom-frame-color', selectedCosmeticFrameColor);
            liveFrame.setAttribute('data-has-custom-frame-color', '1');
        } else {
            liveFrame.style.removeProperty('--custom-frame-color');
            liveFrame.removeAttribute('data-has-custom-frame-color');
        }
    }

    const liveAvatar = document.getElementById('cosmetics-live-avatar');
    const mainAvatar = document.getElementById('profile-avatar');
    if (liveAvatar) {
        const bgImg = mainAvatar?.style.backgroundImage;
        if (bgImg && bgImg !== 'none') {
            liveAvatar.style.backgroundImage = bgImg;
            liveAvatar.textContent = '';
        } else {
            liveAvatar.style.backgroundImage = 'none';
            liveAvatar.textContent = (profile.nickname || 'U').charAt(0).toUpperCase();
        }
    }

    const liveNick = document.getElementById('cosmetics-live-nick');
    if (liveNick) {
        liveNick.textContent = '@' + (profile.nickname || 'Kullanıcı');
        liveNick.style.color = isValidHexColor(selectedCosmeticNickColor) ? selectedCosmeticNickColor : '#ffffff';
        liveNick.style.textShadow = isValidHexColor(selectedCosmeticNickGlow)
            ? `0 0 10px ${selectedCosmeticNickGlow}b0, 0 0 22px ${selectedCosmeticNickGlow}70`
            : 'none';
    }

    const liveTitle = document.getElementById('cosmetics-live-title');
    if (liveTitle) {
        const titles = Array.isArray(cosmetics?.titles) ? cosmetics.titles : [];
        const matchedTitle = titles.find(t => t.code === selectedCosmeticTitle);
        if (matchedTitle) {
            liveTitle.textContent = matchedTitle.name;
            liveTitle.style.setProperty('--title-color', matchedTitle.colorHex || '#ff4081');
            liveTitle.style.display = 'inline-flex';
        } else {
            liveTitle.style.display = 'none';
        }
    }

    const hintEl = document.getElementById('cosmetics-live-hint');
    if (hintEl) {
        const frames = Array.isArray(cosmetics?.frames) ? cosmetics.frames : [];
        const banners = Array.isArray(cosmetics?.banners) ? cosmetics.banners : [];
        const fName = frames.find(f => f.code === selectedCosmeticFrame)?.name || 'Varsayılan';
        const bName = banners.find(b => b.code === selectedCosmeticBannerTheme)?.name || 'Temiz Cam';
        hintEl.textContent = `Çerçeve: ${fName} • Arka Plan: ${bName}`;
    }
}

function buildQuickSwatches(palette, activeColor, dataAttr) {
    return `<div class="cosmetic-swatch-strip">
        ${palette.map(hex => `<button type="button" class="cosmetic-color-dot ${activeColor?.toLowerCase() === hex.toLowerCase() ? 'is-active' : ''}" style="background:${hex};" data-${dataAttr}="${hex}" title="${hex}"></button>`).join('')}
    </div>`;
}

function renderCosmeticsModalOptions(cosmetics) {
    const framesGrid = document.getElementById('cosmetics-frames-grid');
    const titlesGrid = document.getElementById('cosmetics-titles-grid');
    const bannersGrid = document.getElementById('cosmetics-banners-grid');
    const frameColorBox = document.getElementById('cosmetics-frame-color-box');
    const customBannerBox = document.getElementById('cosmetics-custom-banner-box');
    const nickControls = document.getElementById('cosmetics-nick-controls');
    const frames = Array.isArray(cosmetics.frames) ? cosmetics.frames : [];
    const titles = Array.isArray(cosmetics.titles) ? cosmetics.titles : [];
    const banners = Array.isArray(cosmetics.banners) ? cosmetics.banners : [];
    const unlocks = cosmetics.featureUnlocks || {};
    const swatchPalette = ['#ff4081', '#7c4dff', '#38bdf8', '#1ed760', '#f43f5e', '#f97316', '#ffb700'];

    const framesUnlockedCount = frames.filter(f => f.unlocked).length;
    const bannersUnlockedCount = banners.filter(b => b.unlocked).length;
    const titlesUnlockedCount = titles.filter(t => t.unlocked).length;
    const nickUnlockedCount = (unlocks.customNickColor ? 1 : 0) + (unlocks.customNickGlow ? 1 : 0);

    const cFrames = document.getElementById('cosmetic-count-frames');
    const cBanners = document.getElementById('cosmetic-count-banners');
    const cNick = document.getElementById('cosmetic-count-nick');
    const cTitles = document.getElementById('cosmetic-count-titles');
    if (cFrames) cFrames.textContent = `${framesUnlockedCount}/${frames.length}`;
    if (cBanners) cBanners.textContent = `${bannersUnlockedCount}/${banners.length}`;
    if (cNick) cNick.textContent = `${nickUnlockedCount}/2`;
    if (cTitles) cTitles.textContent = `${titlesUnlockedCount}/${titles.length}`;

    if (framesGrid) {
        const noneBtn = `
            <button type="button" class="cosmetic-frame-option ${!selectedCosmeticFrame ? 'is-selected' : ''}" data-frame-code="">
                <div class="cosmetic-preview-ring" data-frame="">
                    <div class="cosmetic-preview-inner"><i class="fas fa-ban"></i></div>
                </div>
                <span class="cosmetic-opt-name">Çerçevesiz</span>
                <span class="cosmetic-opt-req is-unlocked">Varsayılan</span>
            </button>
        `;
        const frameBtns = frames.map(f => {
            const customStyle = f.code === 'custom_ring' && isValidHexColor(selectedCosmeticFrameColor)
                ? `style="--custom-frame-color: ${escapeHtml(selectedCosmeticFrameColor)}"`
                : '';
            return `
            <button type="button"
                class="cosmetic-frame-option ${selectedCosmeticFrame === f.code ? 'is-selected' : ''} ${!f.unlocked ? 'is-locked' : ''}"
                data-frame-code="${escapeHtml(f.code)}"
                ${!f.unlocked ? `disabled title="${escapeHtml(f.requirementLabel)}"` : ''}>
                <div class="cosmetic-preview-ring" data-frame="${escapeHtml(f.code)}" ${customStyle}>
                    <div class="cosmetic-preview-inner">
                        ${f.unlocked ? '<i class="fas fa-user"></i>' : '<i class="fas fa-lock"></i>'}
                    </div>
                </div>
                <span class="cosmetic-opt-name">${escapeHtml(f.name)}</span>
                <span class="cosmetic-opt-req ${f.unlocked ? 'is-unlocked' : ''}">
                    ${f.unlocked ? '<i class="fas fa-check"></i> Açık' : `<i class="fas fa-lock"></i> ${escapeHtml(f.requirementLabel)}`}
                </span>
            </button>
        `;
        }).join('');
        framesGrid.innerHTML = noneBtn + frameBtns;

        framesGrid.querySelectorAll('.cosmetic-frame-option:not(:disabled)').forEach(btn => {
            btn.addEventListener('click', () => {
                selectedCosmeticFrame = btn.dataset.frameCode || null;
                renderCosmeticsModalOptions(cosmetics);
            });
        });
    }

    if (frameColorBox) {
        const canColor = Boolean(unlocks.customFrameColor);
        const curColor = isValidHexColor(selectedCosmeticFrameColor) ? selectedCosmeticFrameColor : '#ff4081';
        const reqXp = unlocks.customFrameColorXp || 360;
        frameColorBox.innerHTML = `
            <div class="cosmetic-control-row">
                <div>
                    <span class="cosmetic-control-label"><i class="fas fa-palette"></i> Özel Çerçeve Rengi</span>
                    <p class="cosmetic-control-desc">Özel Renkli Halka veya mevcut çerçevene dilediğin neon rengi ver.</p>
                </div>
                ${canColor
                    ? `<div class="cosmetic-picker-group">
                            ${buildQuickSwatches(swatchPalette, selectedCosmeticFrameColor, 'fc-swatch')}
                            <input type="color" id="inp-frame-color" value="${escapeHtml(curColor)}">
                            <button type="button" class="cosmetic-reset-btn" id="btn-reset-frame-color">Sıfırla</button>
                       </div>`
                    : `<span class="cosmetic-lock-pill"><i class="fas fa-lock"></i> Sv.${unlocks.customFrameColorLevel || 5} (${formatNumber(reqXp)} XP) veya Sadık Üye Sv.2 gerekir</span>`}
            </div>
        `;
        if (canColor) {
            frameColorBox.querySelectorAll('[data-fc-swatch]').forEach(dot => {
                dot.addEventListener('click', () => {
                    selectedCosmeticFrameColor = dot.dataset.fcSwatch;
                    if (!selectedCosmeticFrame) selectedCosmeticFrame = 'custom_ring';
                    renderCosmeticsModalOptions(cosmetics);
                });
            });
            document.getElementById('inp-frame-color')?.addEventListener('input', (e) => {
                selectedCosmeticFrameColor = e.target.value;
                if (!selectedCosmeticFrame) selectedCosmeticFrame = 'custom_ring';
                const ring = framesGrid?.querySelector('.cosmetic-preview-ring[data-frame="custom_ring"]');
                if (ring) ring.style.setProperty('--custom-frame-color', selectedCosmeticFrameColor);
                updateLiveCosmeticsPreview(cosmetics);
            });
            document.getElementById('btn-reset-frame-color')?.addEventListener('click', () => {
                selectedCosmeticFrameColor = null;
                renderCosmeticsModalOptions(cosmetics);
            });
        }
    }

    if (bannersGrid) {
        const noneBanner = `
            <button type="button" class="cosmetic-banner-option ${!selectedCosmeticBannerTheme ? 'is-selected' : ''}" data-banner-code="">
                <div class="cosmetic-banner-swatch" data-banner=""><i class="fas fa-ban"></i></div>
                <span class="cosmetic-opt-name">Varsayılan</span>
                <span class="cosmetic-opt-req is-unlocked">Temiz Cam</span>
            </button>
        `;
        const bannerBtns = banners.map(b => `
            <button type="button"
                class="cosmetic-banner-option ${selectedCosmeticBannerTheme === b.code ? 'is-selected' : ''} ${!b.unlocked ? 'is-locked' : ''}"
                data-banner-code="${escapeHtml(b.code)}"
                ${!b.unlocked ? `disabled title="${escapeHtml(b.requirementLabel)}"` : ''}>
                <div class="cosmetic-banner-swatch" data-banner="${escapeHtml(b.code)}">
                    ${b.unlocked ? '<i class="fas fa-sparkles"></i>' : '<i class="fas fa-lock"></i>'}
                </div>
                <span class="cosmetic-opt-name">${escapeHtml(b.name)}</span>
                <span class="cosmetic-opt-req ${b.unlocked ? 'is-unlocked' : ''}">
                    ${b.unlocked ? '<i class="fas fa-check"></i> Açık' : `<i class="fas fa-lock"></i> ${escapeHtml(b.requirementLabel)}`}
                </span>
            </button>
        `).join('');
        bannersGrid.innerHTML = noneBanner + bannerBtns;

        bannersGrid.querySelectorAll('.cosmetic-banner-option:not(:disabled)').forEach(btn => {
            btn.addEventListener('click', () => {
                selectedCosmeticBannerTheme = btn.dataset.bannerCode || null;
                renderCosmeticsModalOptions(cosmetics);
            });
        });
    }

    if (customBannerBox) {
        const canBanner = Boolean(unlocks.customBanner);
        const c1 = isValidHexColor(selectedCosmeticBannerColor1) ? selectedCosmeticBannerColor1 : '#ff4081';
        const c2 = isValidHexColor(selectedCosmeticBannerColor2) ? selectedCosmeticBannerColor2 : '#7c4dff';
        const reqXp = unlocks.customBannerXp || 1050;
        customBannerBox.innerHTML = `
            <div class="cosmetic-control-row">
                <div>
                    <span class="cosmetic-control-label"><i class="fas fa-fill-drip"></i> Özel Arka Plan Gradyan Oluşturucu</span>
                    <p class="cosmetic-control-desc">Sol ve sağ renkleri seçerek profil kartına özel çift renkli arka plan tasarla.</p>
                </div>
                ${canBanner
                    ? `<div class="cosmetic-picker-group">
                            <input type="color" id="inp-banner-c1" value="${escapeHtml(c1)}" title="Sol Renk">
                            <input type="color" id="inp-banner-c2" value="${escapeHtml(c2)}" title="Sağ Renk">
                            <button type="button" class="cosmetic-reset-btn" id="btn-reset-banner-colors">Sıfırla</button>
                       </div>`
                    : `<span class="cosmetic-lock-pill"><i class="fas fa-lock"></i> Sv.${unlocks.customBannerLevel || 8} (${formatNumber(reqXp)} XP) veya Koleksiyoncu Sv.2 gerekir</span>`}
            </div>
        `;
        if (canBanner) {
            document.getElementById('inp-banner-c1')?.addEventListener('input', (e) => {
                selectedCosmeticBannerColor1 = e.target.value;
                selectedCosmeticBannerTheme = 'custom_gradient';
                updateLiveCosmeticsPreview(cosmetics);
            });
            document.getElementById('inp-banner-c2')?.addEventListener('input', (e) => {
                selectedCosmeticBannerColor2 = e.target.value;
                selectedCosmeticBannerTheme = 'custom_gradient';
                updateLiveCosmeticsPreview(cosmetics);
            });
            document.getElementById('btn-reset-banner-colors')?.addEventListener('click', () => {
                selectedCosmeticBannerColor1 = null;
                selectedCosmeticBannerColor2 = null;
                if (selectedCosmeticBannerTheme === 'custom_gradient') selectedCosmeticBannerTheme = null;
                renderCosmeticsModalOptions(cosmetics);
            });
        }
    }

    if (nickControls) {
        const canNickColor = Boolean(unlocks.customNickColor);
        const canNickGlow = Boolean(unlocks.customNickGlow);
        const nColor = isValidHexColor(selectedCosmeticNickColor) ? selectedCosmeticNickColor : '#ff4081';
        const nGlow = isValidHexColor(selectedCosmeticNickGlow) ? selectedCosmeticNickGlow : '#38bdf8';
        const nickColorXp = unlocks.customNickColorXp || 540;
        const nickGlowXp = unlocks.customNickGlowXp || 1400;

        nickControls.innerHTML = `
            <div class="cosmetic-control-card">
                <div class="cosmetic-control-row">
                    <div>
                        <span class="cosmetic-control-label"><i class="fas fa-font"></i> Özel Nick Rengi</span>
                        <p class="cosmetic-control-desc">Kullanıcı adın profil başlığında ve yaptığın tüm yorumlarda seçtiğin renkte görünür.</p>
                    </div>
                    ${canNickColor
                        ? `<div class="cosmetic-picker-group">
                                ${buildQuickSwatches(swatchPalette, selectedCosmeticNickColor, 'nc-swatch')}
                                <input type="color" id="inp-nick-color" value="${escapeHtml(nColor)}">
                                <button type="button" class="cosmetic-reset-btn" id="btn-reset-nick-color">Sıfırla</button>
                           </div>`
                        : `<span class="cosmetic-lock-pill"><i class="fas fa-lock"></i> Sv.${unlocks.customNickColorLevel || 6} (${formatNumber(nickColorXp)} XP) veya Yorum Ustası Sv.2 gerekir</span>`}
                </div>
            </div>
            <div class="cosmetic-control-card">
                <div class="cosmetic-control-row">
                    <div>
                        <span class="cosmetic-control-label"><i class="fas fa-bolt"></i> Nick Parıltısı (Neon Aura)</span>
                        <p class="cosmetic-control-desc">Kullanıcı adının etrafına profilinde ve yorumlarda parlayan neon ışık ekler.</p>
                    </div>
                    ${canNickGlow
                        ? `<div class="cosmetic-picker-group">
                                ${buildQuickSwatches(swatchPalette, selectedCosmeticNickGlow, 'ng-swatch')}
                                <input type="color" id="inp-nick-glow" value="${escapeHtml(nGlow)}">
                                <button type="button" class="cosmetic-reset-btn" id="btn-reset-nick-glow">Sıfırla</button>
                           </div>`
                        : `<span class="cosmetic-lock-pill"><i class="fas fa-lock"></i> Sv.${unlocks.customNickGlowLevel || 9} (${formatNumber(nickGlowXp)} XP) veya Sevilen Üye Sv.3 gerekir</span>`}
                </div>
            </div>
        `;
        if (canNickColor) {
            nickControls.querySelectorAll('[data-nc-swatch]').forEach(dot => {
                dot.addEventListener('click', () => {
                    selectedCosmeticNickColor = dot.dataset.ncSwatch;
                    renderCosmeticsModalOptions(cosmetics);
                });
            });
            document.getElementById('inp-nick-color')?.addEventListener('input', (e) => {
                selectedCosmeticNickColor = e.target.value;
                updateLiveCosmeticsPreview(cosmetics);
            });
            document.getElementById('btn-reset-nick-color')?.addEventListener('click', () => {
                selectedCosmeticNickColor = null;
                renderCosmeticsModalOptions(cosmetics);
            });
        }
        if (canNickGlow) {
            nickControls.querySelectorAll('[data-ng-swatch]').forEach(dot => {
                dot.addEventListener('click', () => {
                    selectedCosmeticNickGlow = dot.dataset.ngSwatch;
                    renderCosmeticsModalOptions(cosmetics);
                });
            });
            document.getElementById('inp-nick-glow')?.addEventListener('input', (e) => {
                selectedCosmeticNickGlow = e.target.value;
                updateLiveCosmeticsPreview(cosmetics);
            });
            document.getElementById('btn-reset-nick-glow')?.addEventListener('click', () => {
                selectedCosmeticNickGlow = null;
                renderCosmeticsModalOptions(cosmetics);
            });
        }
    }

    if (titlesGrid) {
        const noneTitleBtn = `
            <button type="button" class="cosmetic-title-option ${!selectedCosmeticTitle ? 'is-selected' : ''}" data-title-code="">
                <div class="cosmetic-title-top">
                    <span class="cosmetic-title-top-left"><i class="fas fa-ban"></i> Unvan Yok</span>
                </div>
                <span class="cosmetic-opt-req is-unlocked">Varsayılan</span>
            </button>
        `;
        const titleBtns = titles.map(t => `
            <button type="button"
                class="cosmetic-title-option ${selectedCosmeticTitle === t.code ? 'is-selected' : ''} ${!t.unlocked ? 'is-locked' : ''}"
                style="--title-color: ${escapeHtml(t.colorHex || '#ff4081')}"
                data-title-code="${escapeHtml(t.code)}"
                title="${escapeHtml(t.unlocked ? t.name : t.requirementLabel)}"
                ${!t.unlocked ? 'disabled' : ''}>
                <div class="cosmetic-title-top">
                    <span class="cosmetic-title-top-left">
                        <span class="cosmetic-title-dot"></span>
                        <span>${escapeHtml(t.name)}</span>
                    </span>
                    <i class="fas ${t.unlocked ? (selectedCosmeticTitle === t.code ? 'fa-check-circle' : 'fa-tag') : 'fa-lock'}"></i>
                </div>
                <span class="cosmetic-opt-req ${t.unlocked ? 'is-unlocked' : ''}">
                    ${t.unlocked ? 'Açık' : escapeHtml(t.requirementLabel)}
                </span>
            </button>
        `).join('');
        titlesGrid.innerHTML = noneTitleBtn + titleBtns;

        titlesGrid.querySelectorAll('.cosmetic-title-option:not(:disabled)').forEach(btn => {
            btn.addEventListener('click', () => {
                selectedCosmeticTitle = btn.dataset.titleCode || null;
                renderCosmeticsModalOptions(cosmetics);
            });
        });
    }

    updateLiveCosmeticsPreview(cosmetics);
}

/* --- Follow List Modal & Social Feed --- */
let currentFollowModalTab = 'followers';

function initFollowModal() {
    const modal = document.getElementById('follow-list-modal');
    const closeBtn = document.getElementById('close-follow-modal');
    const tabFollowers = document.getElementById('follow-tab-followers');
    const tabFollowing = document.getElementById('follow-tab-following');

    const closeModal = () => {
        if (modal) modal.style.display = 'none';
        syncModalScrollLock();
    };

    closeBtn?.addEventListener('click', closeModal);
    window.addEventListener('click', (e) => {
        if (e.target === modal) closeModal();
    });

    tabFollowers?.addEventListener('click', () => loadFollowModalTab('followers'));
    tabFollowing?.addEventListener('click', () => loadFollowModalTab('following'));
}

function openFollowModal(tab) {
    const modal = document.getElementById('follow-list-modal');
    const p = profileState?.profile;
    if (!modal || !p) return;

    const fc = document.getElementById('follow-modal-followers-count');
    const fgc = document.getElementById('follow-modal-following-count');
    if (fc) fc.textContent = formatNumber(p.followersCount ?? 0);
    if (fgc) fgc.textContent = formatNumber(p.followingCount ?? 0);

    modal.style.display = 'flex';
    syncModalScrollLock();
    loadFollowModalTab(tab || 'followers');
}

async function loadFollowModalTab(tab) {
    currentFollowModalTab = tab;
    const tabFollowers = document.getElementById('follow-tab-followers');
    const tabFollowing = document.getElementById('follow-tab-following');
    tabFollowers?.classList.toggle('active', tab === 'followers');
    tabFollowing?.classList.toggle('active', tab === 'following');

    const listEl = document.getElementById('follow-modal-list');
    const p = profileState?.profile;
    if (!listEl || !p) return;

    listEl.innerHTML = '<div class="empty-panel-state" style="padding:24px;"><div class="spinner"></div></div>';

    try {
        const endpoint = `/api/profile/user/${encodeURIComponent(p.nickname)}/${tab === 'following' ? 'following' : 'followers'}`;
        const res = await fetch(endpoint, { credentials: 'include' });
        const data = await res.json();
        if (!res.ok || !data.success) {
            listEl.innerHTML = buildEmptyState('fa-lock', data.message || 'Liste görüntülenemedi.');
            return;
        }
        const users = data.users || [];
        if (!users.length) {
            const msg = tab === 'following' ? 'Henüz takip edilen kimse yok.' : 'Henüz takipçi yok.';
            listEl.innerHTML = buildEmptyState('fa-users', msg);
            return;
        }

        listEl.innerHTML = users.map(u => {
            const nick = u.nickname || 'Kullanıcı';
            const initial = nick.charAt(0).toUpperCase();
            const imgUrl = `/media/profile/${encodeURIComponent(u.id)}`;
            const verifiedHtml = u.isVerified ? '<i class="fas fa-check-circle" style="color:#1da1f2;font-size:0.85rem;"></i>' : '';
            const followBtnHtml = (p.isAuthenticated && !u.isOwn)
                ? `<button type="button" class="profile-btn btn-secondary follow-row-btn" data-follow-nick="${escapeHtml(nick)}">
                        ${u.isFollowing ? 'Takip Ediliyor' : 'Takip Et'}
                   </button>`
                : '';

            return `
                <div class="follow-user-row">
                    <a href="/profile/${encodeURIComponent(nick)}" class="follow-user-link">
                        <div class="follow-user-avatar" style="background-image: url('${imgUrl}'); color: transparent;" onerror="this.style.backgroundImage='none';this.style.color='#0b0c10'">
                            ${escapeHtml(initial)}
                        </div>
                        <div class="follow-user-info">
                            <span class="follow-user-name">@${escapeHtml(nick)} ${verifiedHtml}</span>
                        </div>
                    </a>
                    ${followBtnHtml}
                </div>
            `;
        }).join('');

        // Fallback avatar letter handling
        listEl.querySelectorAll('.follow-user-avatar').forEach((el, idx) => {
            const u = users[idx];
            if (!u) return;
            const img = new Image();
            img.onload = () => { el.style.color = 'transparent'; };
            img.onerror = () => { el.style.backgroundImage = 'none'; el.style.color = '#0b0c10'; };
            img.src = `/media/profile/${encodeURIComponent(u.id)}`;
        });

        listEl.querySelectorAll('.follow-row-btn').forEach(btn => {
            btn.addEventListener('click', async () => {
                const nick = btn.dataset.followNick;
                if (!nick) return;
                btn.disabled = true;
                try {
                    const r = await fetch(`/api/badges/follow/${encodeURIComponent(nick)}`, {
                        method: 'POST',
                        credentials: 'include'
                    });
                    const d = await r.json();
                    if (r.ok && d.success) {
                        btn.textContent = d.following ? 'Takip Ediliyor' : 'Takip Et';
                    }
                } finally {
                    btn.disabled = false;
                }
            });
        });
    } catch {
        listEl.innerHTML = buildEmptyState('fa-triangle-exclamation', 'Liste yüklenirken hata oluştu.');
    }
}

function renderFollowingFeed(items) {
    const container = document.getElementById('profile-following-feed-container');
    if (!container) return;

    if (!items || !items.length) {
        container.innerHTML = buildEmptyState('fa-rss', 'Takip ettiğin kişilerin son yorum ve koleksiyonları burada görünecek.');
        return;
    }

    container.innerHTML = items.map(item => {
        const nick = item.nickname || 'Kullanıcı';
        const initial = nick.charAt(0).toUpperCase();
        const profileHref = `/profile/${encodeURIComponent(nick)}`;
        const avatarUrl = item.userId ? `/media/profile/${encodeURIComponent(item.userId)}` : '';
        const dateStr = item.activityAt ? formatRelativeDate(item.activityAt) : '';

        if (item.activityType === 'list') {
            return `
                <div class="feed-item-card">
                    <div class="feed-item-header">
                        <a href="${profileHref}" class="feed-item-author">
                            <span class="feed-item-mini-avatar" style="background-image: url('${avatarUrl}'); color: transparent;" data-fallback-avatar="${escapeHtml(initial)}">${escapeHtml(initial)}</span>
                            <span>@${escapeHtml(nick)}</span>
                            <span class="feed-item-action">yeni bir liste oluşturdu</span>
                        </a>
                        <span class="feed-item-date">${escapeHtml(dateStr)}</span>
                    </div>
                    <a href="${profileHref}" class="feed-item-target">
                        <i class="fas fa-bookmark"></i> ${escapeHtml(item.targetTitle || 'Liste')} (${item.itemCount ?? 0} yapım)
                    </a>
                </div>
            `;
        }

        const slug = item.targetSlug || '';
        const targetHref = slug ? `/${encodeURIComponent(slug)}` : '#';
        const isSpoiler = item.spoiler === true || item.spoiler === 1;
        return `
            <div class="feed-item-card">
                <div class="feed-item-header">
                    <a href="${profileHref}" class="feed-item-author">
                        <span class="feed-item-mini-avatar" style="background-image: url('${avatarUrl}'); color: transparent;" data-fallback-avatar="${escapeHtml(initial)}">${escapeHtml(initial)}</span>
                        <span>@${escapeHtml(nick)}</span>
                        <span class="feed-item-action">bir yoruma imza attı</span>
                    </a>
                    <span class="feed-item-date">${escapeHtml(dateStr)}</span>
                </div>
                <a href="${targetHref}" class="feed-item-target">
                    <i class="fas fa-clapperboard"></i> ${escapeHtml(item.targetTitle || 'İçerik')}
                </a>
                <div class="feed-item-quote ${isSpoiler ? 'spoiler-blurred' : ''}" ${isSpoiler ? 'title="Spoilerı görmek için tıklayın"' : ''}>
                    ${escapeHtml(item.text || '')}
                </div>
            </div>
        `;
    }).join('');

    container.querySelectorAll('.feed-item-quote.spoiler-blurred').forEach(el => {
        el.addEventListener('click', () => el.classList.remove('spoiler-blurred'));
    });
    container.querySelectorAll('.feed-item-mini-avatar').forEach(el => {
        const bg = el.style.backgroundImage;
        const urlMatch = bg && bg.match(/url\(['"]?(.*?)['"]?\)/);
        if (urlMatch && urlMatch[1]) {
            const img = new Image();
            img.onload = () => { el.style.color = 'transparent'; };
            img.onerror = () => { el.style.backgroundImage = 'none'; el.style.color = '#0b0c10'; };
            img.src = urlMatch[1];
        } else {
            el.style.color = '#0b0c10';
        }
    });
}

/* --- Utilities --- */
function showToast(message) {
    const toast = document.getElementById('profile-toast');
    const textEl = document.getElementById('profile-toast-text');
    if (!toast || !textEl) return;

    textEl.textContent = message;
    toast.style.display = 'inline-flex';
    clearTimeout(toast._timer);
    toast._timer = setTimeout(() => {
        toast.style.display = 'none';
    }, 3200);
}

function formatNumber(n) {
    return new Intl.NumberFormat('tr-TR').format(Number(n) || 0);
}

function formatMonthYear(isoStr) {
    try {
        return new Date(isoStr).toLocaleDateString('tr-TR', { year: 'numeric', month: 'long' });
    } catch {
        return '';
    }
}

function formatRelativeDate(isoStr) {
    try {
        const d = new Date(isoStr);
        const diffMs = Date.now() - d.getTime();
        const diffMins = Math.floor(diffMs / 60000);
        if (diffMins < 1) return 'Az önce';
        if (diffMins < 60) return `${diffMins} dk önce`;
        const diffHours = Math.floor(diffMins / 60);
        if (diffHours < 24) return `${diffHours} sa önce`;
        const diffDays = Math.floor(diffHours / 24);
        if (diffDays < 7) return `${diffDays} gün önce`;
        return d.toLocaleDateString('tr-TR', { day: 'numeric', month: 'short', year: 'numeric' });
    } catch {
        return '';
    }
}
