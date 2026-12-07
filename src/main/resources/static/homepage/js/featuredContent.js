import { handleImageSkeleton } from '../../elements/userLogged.js';

export function initFeaturedContent() {
    const featuredGrid = document.querySelector('.featured-grid');
    const movieToggle = document.getElementById('featured-movies-toggle');
    const tvToggle = document.getElementById('featured-tv-toggle');
    const toggleContainer = document.querySelector('.featured-toggle');
    const paginationContainer = document.getElementById('featured-pagination');

    if (!featuredGrid || !paginationContainer) return;
    if (!movieToggle || !tvToggle || !toggleContainer) {
        console.error('Featured Content Section: Gerekli elementler bulunamadı.');
        return;
    }

    let currentMode = 'tv';
    let currentPage = 1;
    let itemsPerPage = window.innerWidth <= 1024 ? 10 : 20;
    let isLoading = false;

    const countryNames = {
        kr: 'Güney Kore',
        jp: 'Japonya',
        th: 'Tayland',
        cn: 'Çin',
        tw: 'Tayvan',
        ph: 'Filipinler',
        id: 'Endonezya',
        my: 'Malezya',
        sg: 'Singapur',
        be: 'Belçika',
        us: 'USA',
        ch: 'İsviçre',
        hk: 'Hong Kong',
        ca: 'Kanada',
        es: 'İspanya',
        in: 'Hindistan',
        vn: 'Vietnam',
        kh: 'Kamboçya',
        ee: 'Estonya',
        de: 'Almanya',
        fr: 'Fransa',
        hr: 'Hırvatistan',
        nl: 'Hollanda',
        gb: 'UK',
        at: 'Avusturya',
        it: 'İtalya',
        pl: 'Polonya',
        ar: 'Arjantin',
        br: 'Brezilya',
        ie: 'İrlanda',
        au: 'Avustralya',
        pt: 'Portekiz'
    };

    updateToggleState();
    loadPage(1, true);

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

    window.addEventListener('resize', () => {
        const newLimit = window.innerWidth <= 1024 ? 10 : 20;
        if (newLimit !== itemsPerPage && !isLoading) {
            console.log(`[Featured] Resize detected, new itemsPerPage: ${newLimit}`);
            loadPage(1);
        }
    });

    function switchMode(mode) {
        isLoading = true;
        currentMode = mode;
        currentPage = 1;
        updateToggleState();
        loadPage(1);
    }

    function updateToggleState() {
        movieToggle.classList.toggle('active', currentMode === 'movies');
        tvToggle.classList.toggle('active', currentMode === 'tv');
        toggleContainer.classList.toggle('movies-active', currentMode === 'movies');
    }

    async function loadPage(page, immediate = false) {
        isLoading = true;
        currentPage = page;
        itemsPerPage = window.innerWidth <= 1024 ? 10 : 20;
        console.log(`[Featured] Loading page ${page}, itemsPerPage: ${itemsPerPage} (innerWidth: ${window.innerWidth})`);

        const executeLoad = async () => {
            let skeletonHtml = '';
            // Match skeleton count to itemsPerPage
            for (let i = 0; i < itemsPerPage; i++) {
                skeletonHtml += `
                    <div class="featured-item" style="pointer-events: none; opacity: 1;">
                        <div class="item-thumb img-skeleton" style="width: 60px; height: 80px; border-radius: 8px;"></div>
                        <div class="item-details" style="display: flex; flex-direction: column; justify-content: center; gap: 8px; width: 100%;">
                            <div class="img-skeleton" style="width: 80%; height: 14px; border-radius: 4px;"></div>
                            <div class="img-skeleton" style="width: 50%; height: 12px; border-radius: 4px;"></div>
                        </div>
                    </div>
                `;
            }
            featuredGrid.innerHTML = skeletonHtml;
            featuredGrid.classList.remove('fade-out');
            featuredGrid.classList.add('fade-in');

            try {
                const url = `/api/featured-content/${currentMode}?page=${page}&size=${itemsPerPage}`;
                const response = await fetch(url);
                if (!response.ok) throw new Error('Veri çekilemedi.');

                const data = await response.json();
                // Ensure we only render the requested amount, even if API over-returns
                const displayItems = data.content ? data.content.slice(0, itemsPerPage) : [];
                renderFeaturedGrid(displayItems, currentMode);
                setupPagination(data.totalPages);

            } catch (err) {
                console.error('Error fetching featured content:', err);
                featuredGrid.innerHTML = '<div class="error-message" style="grid-column: 1 / -1;">Veri yüklenemedi.</div>';
                paginationContainer.innerHTML = '';
                featuredGrid.classList.remove('fade-out');
                featuredGrid.classList.add('fade-in');
            } finally {
                isLoading = false;
            }
        };

        if (immediate) {
            await executeLoad();
        } else {
            // Match Weekly Best transition: add fade-out and wait
            featuredGrid.classList.add('fade-out');
            setTimeout(executeLoad, 300);
        }
    }

    function renderFeaturedGrid(data, type) {
        featuredGrid.innerHTML = '';

        if (data && data.length > 0) {
            const now = Date.now();
            const TWENTY_FOUR_HOURS = 24 * 60 * 60 * 1000;

            data.forEach(item => {
                const el = document.createElement('div');
                el.className = 'featured-item';
                let specialBadgeHtml = '';

                // 24 saatlik sure kontrolu (kesin milisaniye kontrolu, fallback boolean)
                const isEpisodeNew = item.uploadDate
                    ? (now - item.uploadDate < TWENTY_FOUR_HOURS)
                    : (item.isNew === true);

                const isSeriesNew = item.seriesUploadDate
                    ? (now - item.seriesUploadDate < TWENTY_FOUR_HOURS)
                    : (item.isSeriesNew === true);

                // Varsa dokunma: Final veya Sezon Finali rozeti varsa dokunulmaz
                if (!item.finalStatus || item.finalStatus === 0) {
                    if (type === 'movies') {
                        // Yeni yuklenen filmler icin 24 saat boyunca sadece "Yeni" rozeti
                        if (isEpisodeNew) {
                            specialBadgeHtml = '<span class="badge new-series-badge">Yeni</span>';
                        }
                    } else if (type === 'tv') {
                        // Dizi ve programlarin ilk bolumlerinde (Sezon 1 Bolum 1) HEP "Yeni Dizi" veya "Yeni Program" yazsin
                        if (item.season === 1 && item.episode === 1) {
                            const badgeText = (item.seriesType === 'Program') ? 'Yeni Program' : 'Yeni Dizi';
                            specialBadgeHtml = `<span class="badge new-series-badge">${badgeText}</span>`;
                        } else if (item.season > 1 && item.episode === 1 && isEpisodeNew) {
                            // Var olan dizinin yeni sezonu 24 saat icinde yuklenmisse
                            specialBadgeHtml = '<span class="badge new-series-badge">Yeni Sezon</span>';
                        }
                    }
                }

                el.innerHTML = `
                    <div class="item-thumb img-skeleton">
                        <img src="${item.image}" alt="${item.title}" loading="lazy" decoding="async">
                    </div>
                    ${item.finalStatus === 1 ? '<span class="badge final-badge">Final</span>' : ''}
                    ${item.finalStatus === 2 ? '<span class="badge final-badge season-final">Sezon Finali</span>' : ''}
                    ${specialBadgeHtml}
                    <div class="item-details">
                        <div class="item-header">
                            <div class="title-container">
                                <span class="title">${item.title}</span>
                            </div>
                        </div>
                        <div class="item-info">
                            ${type === 'movies'
                        ? '<span>Film</span>'
                        : `<span>Sezon ${item.season} Bölüm ${item.episode}</span>`
                    }
                            <span
                                class="country-flag ${item.country}"
                                title="${countryNames[item.country] || ''}"
                            ></span>
                            ${isEpisodeNew ? '<span class="new-episode">• Yeni</span>' : ''}
                        </div>
                    </div>
                `;
                handleImageSkeleton(el.querySelector('img'));
                el.addEventListener('click', () => {
                    const targetPath = item.slug ? `/${item.slug}` : `/${item.id}`;
                    window.location.href = targetPath;
                });
                featuredGrid.appendChild(el);
            });

            setTimeout(() => {
                featuredGrid.classList.remove('fade-out');
                featuredGrid.classList.add('fade-in');
                setTimeout(() => {
                    featuredGrid.classList.remove('fade-in');
                }, 500);
            }, 100);
        } else {
            featuredGrid.innerHTML = '<div class="error-message" style="grid-column: 1 / -1;">İçerik bulunamadı.</div>';
        }
    }

    function setupPagination(totalPages) {
        paginationContainer.innerHTML = '';
        if (!totalPages || totalPages <= 1) return;

        const createButton = (page, isActive = false) => {
            const btn = document.createElement('button');
            btn.className = `pagination-btn ${isActive ? 'active' : ''}`;
            btn.innerText = page;
            btn.addEventListener('click', () => {
                if (page !== currentPage && !isLoading) loadPage(page);
            });
            return btn;
        };

        const createEllipsis = () => {
            const span = document.createElement('span');
            span.className = 'pagination-ellipsis';
            span.innerText = '...';
            span.style.color = '#fff';
            span.style.padding = '0 5px';
            return span;
        };

        const range = 2;
        let pagesToShow = [];

        pagesToShow.push(1);
        for (let i = currentPage - range; i <= currentPage + range; i++) {
            if (i > 1 && i < totalPages) {
                pagesToShow.push(i);
            }
        }
        if (totalPages > 1) {
            pagesToShow.push(totalPages);
        }

        pagesToShow = [...new Set(pagesToShow)].sort((a, b) => a - b);

        let lastPageAdded = 0;
        for (const page of pagesToShow) {
            if (lastPageAdded > 0 && page - lastPageAdded > 1) {
                paginationContainer.appendChild(createEllipsis());
            }
            paginationContainer.appendChild(createButton(page, page === currentPage));
            lastPageAdded = page;
        }
    }
}
