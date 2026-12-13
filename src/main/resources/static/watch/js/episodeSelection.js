// episodeSelection.js
import { handleImageSkeleton } from '../../elements/userLogged.js';

export async function initEpisodeSelection(videoId) {
    const section = document.querySelector('.episode-selection-section');
    const toggle = document.querySelector('.episode-toggle');
    const container = document.querySelector('.episode-selection-container');
    const seasonTabs = document.getElementById('seasonTabs');
    const episodesGrid = document.getElementById('episodesGrid');

    if (!section || !toggle || !container || !seasonTabs || !episodesGrid) return;

    let allEpisodes = [];
    let currentSeason = 1;
    let isLoaded = false;
    let episodeStatusMap = {};

    window.addEventListener('wdi-watch-status-changed', (e) => {
        if (!e?.detail?.contentId) return;
        const cid = String(e.detail.contentId).toLowerCase();
        if (e.detail.status) {
            episodeStatusMap[cid] = e.detail.status;
        } else {
            delete episodeStatusMap[cid];
        }
        if (allEpisodes.length) {
            renderEpisodes(currentSeason);
        }
    });

    // Toggle drawer
    toggle.addEventListener('click', async () => {
        toggle.classList.toggle('active');
        container.classList.toggle('open');

        // Load episodes on first open
        if (!isLoaded && container.classList.contains('open')) {
            await fetchAndRenderEpisodes();
            isLoaded = true;
        }
    });

    // Auto-open if it's a series ID or fetch episodes for navigation
    await checkAutoOpen();

    async function checkAutoOpen() {
        console.log('DEBUG: checkAutoOpen starting for videoId:', videoId);
        try {
            // 1. Try fetching as a series or episode
            let response = await fetch(`/api/soapoperas/${videoId}/episodes`);
            if (response.ok) {
                const eps = await response.json();
                console.log('DEBUG: checkAutoOpen result:', eps);
                if (eps && eps.length > 0) {
                    const isDirectEpisode = eps.some(ep => ep.id && ep.id.toString().toLowerCase() === videoId.toString().toLowerCase());
                    if (!isDirectEpisode) {
                        // videoId was a series ID, redirect to first episode
                        const targetEp = eps[0];
                        console.log('DEBUG: Redirecting to first episode:', targetEp.id);
                        const path = `/${targetEp.slug || targetEp.id}` /* redirect to first episode */;
                        window.location.href = path;
                        return;
                    }
                    // videoId is an episode
                    section.style.display = 'block';
                    section.style.opacity = '1';
                    await fetchAndRenderEpisodes();
                    isLoaded = true;
                    return;
                }
            }

            // 2. Try fetching as an episode to see if it has a parent series
            const parentRes = await fetch(`/api/soapoperas/episode/${videoId}/parent`);
            console.log('DEBUG: checkAutoOpen (parent check) status:', parentRes.status);
            if (parentRes.ok) {
                const parent = await parentRes.json();
                console.log('DEBUG: Parent series found:', parent);
                if (parent) {
                    section.style.display = 'block';
                    section.style.opacity = '1';
                    await fetchAndRenderEpisodes();
                    isLoaded = true;
                    return;
                }
            }

            console.log('DEBUG: Neither series nor episode, hiding section.');
            section.style.display = 'none';
        } catch (err) {
            console.error('DEBUG: Drawer visibility check failed:', err);
            section.style.display = 'none';
        }
    }

    async function fetchAndRenderEpisodes() {
        if (!videoId) return;
        episodesGrid.innerHTML = '<div class="loading-episodes"><i class="fas fa-spinner fa-spin"></i> Bölümler yükleniyor...</div>';

        try {
            let idToFetch = videoId;
            let response = await fetch(`/api/soapoperas/${idToFetch}/episodes`);
            let data = [];

            if (response.ok) {
                data = await response.json();
            }

            // If empty or error, try fetching via parent (this is the case when watching an episode)
            if (!response.ok || data.length === 0) {
                const parentRes = await fetch(`/api/soapoperas/episode/${videoId}/parent`);
                if (parentRes.ok) {
                    const parent = await parentRes.json();
                    const parentId = parent.id || parent.ID;
                    if (parentId) {
                        idToFetch = parentId;
                        const secondRes = await fetch(`/api/soapoperas/${idToFetch}/episodes`);
                        if (secondRes.ok) data = await secondRes.json();
                    }
                }
            }

            if (data.length === 0) {
                episodesGrid.innerHTML = '<div class="no-episodes">Bu içerik için bölüm listesi bulunamadı.</div>';
                section.style.display = 'none';
                updateNavigationButtons([]);
                return;
            }

            allEpisodes = data;
            section.style.display = 'block';
            section.style.opacity = '1';

            if (idToFetch && localStorage.getItem('wdiUserToken')) {
                try {
                    const stRes = await fetch(`/api/watch-status/series/${encodeURIComponent(idToFetch)}`, { credentials: 'include' });
                    if (stRes.ok) {
                        const stData = await stRes.json();
                        if (stData && stData.statuses) episodeStatusMap = stData.statuses;
                    }
                } catch (_) {}
            }

            renderSeasonTabs();

            // Find current episode's season if possible, otherwise first season
            const currentEp = allEpisodes.find(ep => ep.id && ep.id.toString().toLowerCase() === videoId.toString().toLowerCase());
            currentSeason = currentEp ? currentEp.seasonNumber : allEpisodes[0].seasonNumber;

            // Update active tab in UI
            document.querySelectorAll('.season-tab').forEach(t => {
                if (parseInt(t.dataset.season) === currentSeason) t.classList.add('active');
                else t.classList.remove('active');
            });

            renderEpisodes(currentSeason);
            updateNavigationButtons(allEpisodes);
        } catch (error) {
            console.error('Episode Selection Error:', error);
            episodesGrid.innerHTML = `<div class="error-message">Hata: Bölümler yüklenemedi.</div>`;
        }
    }

    function updateNavigationButtons(episodes) {
        const prevBtn = document.getElementById('prevEpisode');
        const nextBtn = document.getElementById('nextEpisode');
        if (!prevBtn || !nextBtn) return;

        if (!episodes || episodes.length === 0) {
            prevBtn.disabled = true;
            nextBtn.disabled = true;
            return;
        }

        const currentIndex = episodes.findIndex(ep => ep.id && ep.id.toString().toLowerCase() === videoId.toString().toLowerCase());

        if (currentIndex === -1) {
            prevBtn.disabled = true;
            nextBtn.disabled = true;
            return;
        }

        // Previous Episode
        if (currentIndex > 0) {
            const prevEp = episodes[currentIndex - 1];
            prevBtn.disabled = false;
            prevBtn.onclick = () => {
                const path = `/${prevEp.slug || prevEp.id}`;
                window.location.href = path;
            };
        } else {
            prevBtn.disabled = true;
        }

        // Next Episode
        if (currentIndex < episodes.length - 1) {
            const nextEp = episodes[currentIndex + 1];
            nextBtn.disabled = false;
            nextBtn.onclick = () => {
                const path = `/${nextEp.slug || nextEp.id}`;
                window.location.href = path;
            };
        } else {
            nextBtn.disabled = true;
        }
    }

    function renderSeasonTabs() {
        const seasons = [...new Set(allEpisodes.map(ep => ep.seasonNumber))].sort((a, b) => a - b);
        seasonTabs.innerHTML = '';

        seasons.forEach(season => {
            const tab = document.createElement('div');
            tab.className = 'season-tab';
            if (season === currentSeason) tab.classList.add('active');
            tab.dataset.season = season;
            tab.textContent = `${season}. Sezon`;

            tab.onclick = () => {
                currentSeason = season;
                document.querySelectorAll('.season-tab').forEach(t => t.classList.remove('active'));
                tab.classList.add('active');
                renderEpisodes(season);
            };
            seasonTabs.appendChild(tab);
        });
    }

    function renderEpisodes(season) {
        episodesGrid.innerHTML = '';
        const filtered = allEpisodes.filter(ep => ep.seasonNumber === season);

        filtered.forEach(ep => {
            const card = document.createElement('div');
            card.className = 'episode-card';
            if (ep.id && ep.id.toString().toLowerCase() === videoId.toString().toLowerCase()) {
                card.classList.add('active');
            }

            const mins = ep.duration || 0;
            const durationStr = mins > 0 ? `${mins} dk` : 'Bilinmiyor';

            const epSt = ep.id ? episodeStatusMap[String(ep.id).toLowerCase()] : '';
            const epStatusBadge = epSt === 'COMPLETED'
                ? `<div style="margin-top:4px; font-size:0.75rem; font-weight:600; color:#6ef0a4; display:flex; align-items:center; gap:5px;"><i class="fas fa-check-circle"></i> Tamamlandı</div>`
                : (epSt === 'WATCHING'
                    ? `<div style="margin-top:4px; font-size:0.75rem; font-weight:600; color:#7be9ff; display:flex; align-items:center; gap:5px;"><i class="fas fa-play-circle"></i> İzleniyor</div>`
                    : '');

            card.innerHTML = `
                <div class="episode-thumbnail img-skeleton">
                    <img src="/media/image/${ep.id}?v=2" alt="${ep.name}" loading="lazy" decoding="async">
                    <div class="episode-thumbnail-icon"><i class="fas fa-film"></i></div>
                    <div class="episode-duration">${durationStr}</div>
                </div>
                <div class="episode-info">
                    <div class="episode-number-label">${ep.seasonNumber}. Sezon ${ep.episodeNumber}. Bölüm</div>
                    <div class="episode-name-label">${ep.name}</div>
                    ${epStatusBadge}
                </div>
            `;

            card.onclick = () => {
                const path = `/${ep.slug || ep.id}`;
                window.location.href = path;
            };

            const img = card.querySelector('img');
            const icon = card.querySelector('.episode-thumbnail-icon');

            img.addEventListener('error', () => {
                img.style.display = 'none';
                if (icon) icon.style.display = 'flex';
            });

            img.addEventListener('load', () => {
                img.style.display = 'block';
                if (icon) icon.style.display = 'none';
            });

            handleImageSkeleton(img);
            episodesGrid.appendChild(card);
        });
    }
}
