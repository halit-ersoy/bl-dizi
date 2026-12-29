import { handleImageSkeleton } from '../../elements/userLogged.js';

const ROTATION_DURATION_MS = 8000;
const LIST_TITLES = {
    weekly: 'HAFTANIN EN İYİLERİ',
    topRated: 'PUANI EN YÜKSEKLER'
};

export function initWeeklyBestSection() {
    const weeklyBestContainer = document.querySelector('.weekly-best-grid');
    const movieToggle = document.getElementById('weekly-movies-toggle');
    const tvToggle = document.getElementById('weekly-tv-toggle');
    const toggleContainer = document.querySelector('.weekly-best-toggle');
    const headingEl = document.getElementById('weekly-best-heading');
    const headingTextEl = document.getElementById('weekly-best-heading-text');

    if (!weeklyBestContainer || !movieToggle || !tvToggle || !toggleContainer) {
        console.error('Weekly Best Section: Gerekli elementler bulunamadı.');
        return;
    }

    const cache = {
        weekly: { movies: null, tv: null },
        topRated: { movies: null, tv: null }
    };
    let currentMode = 'tv';
    let currentListType = 'weekly';
    let isLoading = false;
    let isSwappingList = false;
    let fallbackTimer = null;

    updateToggleState();

    const observer = new IntersectionObserver((entries, obs) => {
        entries.forEach(entry => {
            if (entry.isIntersecting) {
                obs.disconnect();
                fetchAndCache('weekly', 'tv').then(() => {
                    renderCurrentList();
                    startHeadingCycle();
                });
                fetchAndCache('weekly', 'movies');
                fetchAndCache('topRated', 'tv');
                fetchAndCache('topRated', 'movies');
            }
        });
    }, { rootMargin: '300px' });

    observer.observe(weeklyBestContainer);

    if (headingEl) {
        headingEl.addEventListener('click', () => {
            if (!isSwappingList) {
                switchListType(currentListType === 'weekly' ? 'topRated' : 'weekly');
            }
        });
    }

    if (headingTextEl) {
        headingTextEl.addEventListener('animationend', (e) => {
            if (e.animationName === 'weeklyHeadingFill' && !isSwappingList) {
                switchListType(currentListType === 'weekly' ? 'topRated' : 'weekly');
            }
        });
    }

    movieToggle.addEventListener('click', () => {
        if (currentMode !== 'movies' && !isLoading) {
            switchMode('movies');
        }
    });

    tvToggle.addEventListener('click', () => {
        if (currentMode !== 'tv' && !isLoading) {
            switchMode('tv');
        }
    });

    function clearFallbackTimer() {
        if (fallbackTimer) {
            clearTimeout(fallbackTimer);
            fallbackTimer = null;
        }
    }

    function startHeadingCycle() {
        if (!headingTextEl) return;
        clearFallbackTimer();
        headingTextEl.classList.remove('is-filling');
        void headingTextEl.offsetWidth;
        headingTextEl.classList.add('is-filling');

        // Fallback if tab throttling prevents animationend from firing promptly
        fallbackTimer = setTimeout(() => {
            if (!isSwappingList) {
                switchListType(currentListType === 'weekly' ? 'topRated' : 'weekly');
            }
        }, ROTATION_DURATION_MS + 250);
    }

    function switchListType(nextListType) {
        isSwappingList = true;
        clearFallbackTimer();
        currentListType = nextListType;

        if (headingTextEl) {
            headingTextEl.classList.remove('is-filling');
            headingTextEl.classList.add('is-swapping');
        }
        weeklyBestContainer.classList.add('fade-out');

        setTimeout(() => {
            if (headingTextEl) {
                headingTextEl.textContent = LIST_TITLES[currentListType];
                headingTextEl.classList.remove('is-swapping');
            }
            renderCurrentList();
            isSwappingList = false;
            startHeadingCycle();
        }, 260);
    }

    function switchMode(mode) {
        isLoading = true;
        currentMode = mode;
        updateToggleState();
        weeklyBestContainer.classList.add('fade-out');
        setTimeout(() => {
            renderCurrentList();
        }, 300);
    }

    function updateToggleState() {
        movieToggle.classList.toggle('active', currentMode === 'movies');
        tvToggle.classList.toggle('active', currentMode === 'tv');

        if (currentMode === 'tv') {
            toggleContainer.classList.remove('tv-active');
        } else {
            toggleContainer.classList.add('tv-active');
        }
    }

    function getEndpoint(listType, mediaType) {
        if (listType === 'topRated') {
            return mediaType === 'movies' ? '/api/weekly-best/top-rated/movies' : '/api/weekly-best/top-rated/tv';
        }
        return mediaType === 'movies' ? '/api/weekly-best/movies' : '/api/weekly-best/tv';
    }

    function fetchAndCache(listType, mediaType) {
        const endpoint = getEndpoint(listType, mediaType);
        return fetch(endpoint)
            .then(response => {
                if (!response.ok) {
                    throw new Error(`Network response was not ok (status: ${response.status})`);
                }
                return response.json();
            })
            .then(data => {
                cache[listType][mediaType] = Array.isArray(data) ? data : [];
            })
            .catch(error => {
                console.error(`Weekly Best Section - ${listType}/${mediaType} verisi alınırken hata:`, error);
                cache[listType][mediaType] = [];
            });
    }

    function renderCurrentList() {
        const listType = currentListType;
        const mediaType = currentMode;
        const data = cache[listType][mediaType];
        if (data === null) {
            fetchAndCache(listType, mediaType).then(() => {
                if (currentListType === listType && currentMode === mediaType) {
                    renderCards(cache[listType][mediaType], listType, mediaType);
                }
            });
        } else {
            renderCards(data, listType, mediaType);
        }
        isLoading = false;
    }

    function escapeHtml(value) {
        return String(value ?? '')
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function renderCards(data, listType, mediaType) {
        weeklyBestContainer.innerHTML = '';
        if (data && data.length > 0) {
            data.forEach((item, index) => {
                weeklyBestContainer.appendChild(createWeeklyCard(item, index + 1));
            });
            setTimeout(() => {
                weeklyBestContainer.classList.remove('fade-out');
                weeklyBestContainer.classList.add('fade-in');
                setTimeout(() => {
                    weeklyBestContainer.classList.remove('fade-in');
                }, 500);
            }, 60);
        } else {
            const isTopRated = listType === 'topRated';
            const noun = mediaType === 'movies' ? 'film' : 'dizi';
            const heading = isTopRated ? 'Puanı En Yüksekler Yakında' : 'Haftanın En İyileri Yakında';
            const message = isTopRated
                ? `Henüz yeterli oy almış ${noun} bulunmuyor. Puan verdikçe en yüksek puanlı yapımlar burada sıralanacak!`
                : 'Bu haftanın en popüler içerikleri analiz ediliyor. Çok yakında listenin zirvesini burada keşfedeceksiniz!';

            weeklyBestContainer.innerHTML = `
                <div class="weekly-no-data">
                    <div class="weekly-no-data-icon">
                        <i class="fas fa-star"></i>
                    </div>
                    <div class="weekly-no-data-text">
                        <h4>${heading}</h4>
                        <p>${message}</p>
                    </div>
                </div>
            `;
            setTimeout(() => {
                weeklyBestContainer.classList.remove('fade-out');
                weeklyBestContainer.classList.add('fade-in');
            }, 60);
        }
    }

    function createWeeklyCard(item, number) {
        const card = document.createElement('a');
        card.href = item.videoUrl;
        card.className = 'weekly-card';
        card.dataset.number = number;
        const safeTitle = escapeHtml(item.title);
        const safeInfo = escapeHtml(item.info);
        card.innerHTML = `
        <div class="card-image-container img-skeleton">
            <img src="${escapeHtml(item.thumbnailUrl)}" alt="${safeTitle}" loading="lazy" decoding="async">
            <div class="play-icon"><i class="fas fa-play"></i></div>
        </div>
        <div class="card-content">
            <p class="card-title">${safeTitle}</p>
            <p class="card-info">${safeInfo}</p>
        </div>
    `;
        const img = card.querySelector('img');
        handleImageSkeleton(img);
        return card;
    }
}
