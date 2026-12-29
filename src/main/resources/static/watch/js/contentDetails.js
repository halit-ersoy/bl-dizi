// contentDetails.js
import { handleImageSkeleton } from '../../elements/userLogged.js';

export function initContentDetails(videoId) {
    if (videoId) loadContentDetails(videoId);
}

async function loadContentDetails(id) {
    try {
        const response = await fetch(`/api/video/details?id=${id}`);
        if (!response.ok) throw new Error('Details not found');
        const data = await response.json();

        // Configure Details Toggle behavior (Accordion for movies, direct link for series/programs)
        setupDetailsToggle(data);

        // Update title and +18 badge
        const titleEl = document.getElementById('title');
        const contentTitleEl = document.getElementById('contentTitle');
        if (titleEl) {
            titleEl.textContent = data.title;
        }

        if (contentTitleEl) {
            const spans = contentTitleEl.querySelectorAll('span');
            contentTitleEl.textContent = data.title + ' ';
            spans.forEach(span => contentTitleEl.appendChild(span));
        }

        // Handle Adult Content Video Blur Overlay
        const adultOverlay = document.getElementById('adultOverlay');
        const videoWrapper = document.querySelector('.video-wrapper');
        const removeBlurBtn = document.getElementById('removeBlurBtn');

        if (data.adult && adultOverlay && videoWrapper) {
            videoWrapper.classList.add('blurred-adult');
            adultOverlay.classList.add('active');

            if (removeBlurBtn) {
                removeBlurBtn.addEventListener('click', () => {
                    videoWrapper.classList.remove('blurred-adult');
                    adultOverlay.classList.remove('active');
                    // Play video if possible
                    const videoPlayer = document.getElementById('videoPlayer');
                    if (videoPlayer) {
                        videoPlayer.play().catch(e => console.log('Auto-play prevented:', e));
                    }
                });
            }
        }

        // Update document title with SEO keyword
        if (data.isUpcoming || data.type === 'upcoming') {
            document.title = `${data.title} - Yakında BLD'de!`;
        } else {
            document.title = `${data.title} İzle - BLD`;
        }

        // SEO: Update Meta Description and Canonical
        if (data.plot) {
            const metaDescription = document.querySelector('meta[name="description"]');
            if (metaDescription) metaDescription.setAttribute('content', data.plot.substring(0, 160));
        }

        const canonicalLink = document.getElementById('canonicalLink');
        if (canonicalLink && data.slug) {
            // Fix: remove '/watch/' for root-level slugs
            canonicalLink.setAttribute('href', `https://bldizi.com/${data.slug}`);
        }

        // SEO: Structured Data (JSON-LD)
        const structuredDataEl = document.getElementById('structuredData');
        if (structuredDataEl) {
            const sanitizeText = (text) => {
                if (!text) return undefined;
                return text
                    .replace(/[\u0000-\u001F\u007F]/g, ' ')
                    .replace(/\s+/g, ' ')
                    .trim()
                    .substring(0, 500);
            };

            const formatDuration = (dur) => {
                if (!dur) return undefined;
                const match = dur.match(/(\d+)/);
                return match ? `PT${match[1]}M` : undefined;
            };

            const baseUrl = 'https://bldizi.com';
            const slug = data.slug || id;
            const contentUrl = `${baseUrl}/${slug}`;

            // Main content schema
            const contentSchema = {
                "@context": "https://schema.org",
                "@type": data.type === 'movie' ? "Movie" : "Episode",
                "name": data.title,
                "url": contentUrl,
                "description": sanitizeText(data.plot),
                "image": `${baseUrl}/media/image/${id}`,
                "datePublished": data.year ? String(data.year) : undefined,
                "duration": formatDuration(data.duration),
                "potentialAction": {
                    "@type": "WatchAction",
                    "target": contentUrl
                }
            };

            if (data.type === 'episode' && data.season) {
                contentSchema.partOfSeason = {
                    "@type": "CreativeWorkSeason",
                    "seasonNumber": data.season
                };
            }

            // BreadcrumbList
            const breadcrumbItems = [
                { "@type": "ListItem", "position": 1, "name": "Ana Sayfa", "item": baseUrl }
            ];

            if (data.type === 'movie') {
                breadcrumbItems.push({ "@type": "ListItem", "position": 2, "name": "Filmler", "item": `${baseUrl}/filmler` });
            } else {
                breadcrumbItems.push({ "@type": "ListItem", "position": 2, "name": "Diziler", "item": `${baseUrl}/diziler` });
            }

            breadcrumbItems.push({ "@type": "ListItem", "position": 3, "name": data.title, "item": contentUrl });

            const breadcrumbSchema = {
                "@context": "https://schema.org",
                "@type": "BreadcrumbList",
                "itemListElement": breadcrumbItems
            };

            structuredDataEl.textContent = JSON.stringify([contentSchema, breadcrumbSchema]);
        }

        const ratingBadge = document.querySelector('.rating-badge');
        if (ratingBadge) {
            if (data.isUpcoming || data.type === 'upcoming') {
                ratingBadge.style.display = 'none';
            } else {
                ratingBadge.style.display = '';
            }
        }

        const posterImg = document.getElementById('contentPoster');
        if (posterImg) {
            posterImg.src = `/media/image/${id}?v=2`;
            handleImageSkeleton(posterImg);
        }

        // Details metadata with stylish modern icons
        const yearEl = document.getElementById('releaseYear');
        if (yearEl) {
            if (data.year) {
                yearEl.innerHTML = `<i class="far fa-calendar-alt"></i> ${escapeHtml(data.year)}`;
                yearEl.style.display = 'inline-flex';
            } else {
                yearEl.style.display = 'none';
            }
        }

        const durationEl = document.getElementById('contentDuration');
        if (durationEl) {
            if (data.duration) {
                durationEl.innerHTML = `<i class="far fa-clock"></i> ${escapeHtml(data.duration)}`;
                durationEl.style.display = 'inline-flex';
            } else {
                durationEl.style.display = 'none';
            }
        }

        const langEl = document.getElementById('contentLanguage');
        if (langEl) {
            if (data.language) {
                langEl.innerHTML = `<i class="fas fa-language"></i> ${escapeHtml(data.language)}`;
                langEl.style.display = 'inline-flex';
            } else {
                langEl.style.display = 'none';
            }
        }

        const countryName = getCountryName(data.country);
        const countryEl = document.getElementById('contentCountry');
        if (countryEl) {
            if (countryName) {
                countryEl.innerHTML = `<i class="fas fa-globe-americas"></i> ${escapeHtml(countryName)}`;
                countryEl.style.display = 'inline-flex';
            } else {
                countryEl.style.display = 'none';
            }
        }

        const plotEl = document.getElementById('contentPlot');
        if (plotEl) {
            plotEl.textContent = data.plot || 'Açıklama bulunmuyor.';
        }

        // Season/Episode/Navigation Visibility (Only for episodes)
        const seasonSection = document.getElementById('seasonSection');
        const episodeNav = document.getElementById('episodeNav');
        const episodeDrawer = document.getElementById('episodeSection');

        if (data.type === 'episode') {
            if (seasonSection) seasonSection.style.display = 'block';
            if (episodeNav) episodeNav.style.display = 'flex';
            if (episodeDrawer) episodeDrawer.style.display = 'block';

            const seasonNumEl = document.getElementById('seasonNumber');
            if (seasonNumEl) {
                seasonNumEl.innerHTML = `<i class="fas fa-layer-group"></i> Sezon ${escapeHtml(data.season)}`;
            }

            const epNumEl = document.getElementById('episodeNumber');
            if (epNumEl) {
                epNumEl.innerHTML = `<i class="fas fa-play-circle"></i> Bölüm ${escapeHtml(data.episode)}`;
            }

            const totalEpisodesEl = document.getElementById('totalEpisodes');
            if (totalEpisodesEl) {
                if (data.totalEpisodes && data.totalEpisodes > 0) {
                    totalEpisodesEl.innerHTML = `<i class="fas fa-list-ol"></i> Toplam ${escapeHtml(data.totalEpisodes)} Bölüm`;
                    totalEpisodesEl.style.display = 'inline-flex';
                } else if (data.finalStatus === 1) {
                    totalEpisodesEl.innerHTML = `<i class="fas fa-flag-checkered"></i> Final`;
                    totalEpisodesEl.style.display = 'inline-flex';
                } else if (data.finalStatus === 2) {
                    totalEpisodesEl.innerHTML = `<i class="fas fa-hourglass-half"></i> Sezon Finali`;
                    totalEpisodesEl.style.display = 'inline-flex';
                } else {
                    totalEpisodesEl.style.display = 'none';
                }
            }

        } else {
            if (seasonSection) seasonSection.style.display = 'none';
            if (episodeNav) episodeNav.style.display = 'none';
            if (episodeDrawer) episodeDrawer.style.display = 'none';
        }

        const genresEl = document.getElementById('genreTags');
        if (genresEl) {
            genresEl.innerHTML = '';
            if (data.genres) {
                data.genres.forEach(g => {
                    const span = document.createElement('span');
                    span.className = 'genre-tag';
                    span.textContent = g.trim();
                    genresEl.appendChild(span);
                });
            }
        }

        // Cast rendering - Responsive Grid without scrollbars
        const castList = document.getElementById('castList');
        if (castList) {
            castList.innerHTML = '';
            if (data.cast && data.cast.length > 0) {
                const defaultAvatarSvg = "data:image/svg+xml;charset=utf-8,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 viewBox=%220 0 100 100%22 width=%22100%22 height=%22100%22%3E%3Ccircle cx=%2250%22 cy=%2250%22 r=%2250%22 fill=%22%231b1c24%22/%3E%3Ccircle cx=%2250%22 cy=%2238%22 r=%2214%22 fill=%22%23505465%22/%3E%3Cpath d=%22M25 80c0-13.8 11.2-25 25-25s25 11.2 25 25v6H25v-6z%22 fill=%22%23505465%22/%3E%3C/svg%3E";
                data.cast.forEach((actor, index) => {
                    const member = document.createElement('div');
                    member.className = 'cast-member';
                    member.style.animationDelay = `${(index + 1) * 0.05}s`;
                    member.setAttribute('role', 'button');
                    member.setAttribute('tabindex', '0');
                    member.setAttribute('title', `${actor.name || 'Oyuncu'} detaylarını görüntüle`);

                    // Attach click handler to open actor details modal
                    const canOpenModal = actor.actorId || actor.name || actor.tmdbId || actor.tvmazeId;
                    if (canOpenModal) {
                        const triggerModal = () => {
                            openActorModal(actor.actorId, actor.name, actor.photoUrl, actor.characterName, actor.tmdbId, actor.tvmazeId);
                        };
                        member.addEventListener('click', triggerModal);
                        member.addEventListener('keydown', (e) => {
                            if (e.key === 'Enter' || e.key === ' ') {
                                e.preventDefault();
                                triggerModal();
                            }
                        });
                    }

                    const cleanRole = cleanRoleName(actor.characterName, actor.name);

                    const avatar = document.createElement('div');
                    avatar.className = 'cast-avatar';
                    const img = document.createElement('img');
                    img.src = actor.photoUrl || defaultAvatarSvg;
                    img.alt = actor.name || 'Oyuncu';
                    img.loading = 'lazy';
                    img.decoding = 'async';
                    img.onerror = function () {
                        this.onerror = null;
                        this.src = defaultAvatarSvg;
                    };
                    avatar.appendChild(img);

                    const name = document.createElement('div');
                    name.className = 'cast-name';
                    name.textContent = actor.name || '';
                    name.title = actor.name || '';

                    const role = document.createElement('div');
                    role.className = 'cast-role';
                    if (cleanRole) {
                        role.textContent = cleanRole;
                        role.title = cleanRole;
                    } else {
                        // Empty role placeholder to preserve uniform card dimensions
                        role.innerHTML = '&nbsp;';
                    }

                    member.appendChild(avatar);
                    member.appendChild(name);
                    member.appendChild(role);
                    castList.appendChild(member);
                });
            } else {
                castList.innerHTML = '<p style="color:#888; font-size:0.92rem; padding: 10px 0;">Oyuncu bilgisi bulunamadı.</p>';
            }
        }

        // Broadcast seriesId for other modules (like listModal)
        if (data.seriesId) {
            document.body.dataset.seriesId = data.seriesId;
            const event = new CustomEvent('contentDetailsLoaded', { detail: { seriesId: data.seriesId } });
            document.dispatchEvent(event);
        }

    } catch (error) {
        console.error('Content details loading error:', error);
        const titleEl = document.getElementById('contentTitle');
        if (titleEl) titleEl.innerText = "Detaylar yüklenemedi";
        const detailsToggle = document.querySelector('.details-toggle');
        const detailsContainer = document.querySelector('.content-details-container');
        if (detailsToggle && !detailsToggle.onclick) {
            detailsToggle.onclick = () => {
                detailsToggle.classList.toggle('active');
                if (detailsContainer) detailsContainer.classList.toggle('open');
            };
        }
    }
}

// ---------------------------------------------------------------------------
// Helper functions for character roles
// ---------------------------------------------------------------------------
function isUnknownOrSelfRole(role, actorName) {
    if (!role) return true;
    const r = String(role).trim().toLowerCase();
    if (!r || r === 'self' || r === 'himself' || r === 'herself' || r === 'themself' || r === 'themselves' || r === 'kendisi' || r === 'unknown' || r === 'n/a' || r === '-' || r === 'none') {
        return true;
    }
    if (actorName && r === String(actorName).trim().toLowerCase()) {
        return true;
    }
    return false;
}

function cleanRoleName(role, actorName) {
    if (!role) return '';
    if (isUnknownOrSelfRole(role, actorName)) return '';
    let cleaned = String(role).trim();
    cleaned = cleaned.replace(/^self\s*[-–—/:]\s*/i, '').trim();
    if (isUnknownOrSelfRole(cleaned, actorName)) return '';
    return cleaned;
}

// ---------------------------------------------------------------------------
// Actor Details Modal & Interaction
// ---------------------------------------------------------------------------
function getOrCreateActorModal() {
    let overlay = document.getElementById('actorModal');
    if (!overlay) {
        overlay = document.createElement('div');
        overlay.id = 'actorModal';
        overlay.className = 'actor-modal-overlay';
        overlay.setAttribute('role', 'dialog');
        overlay.setAttribute('aria-modal', 'true');
        overlay.setAttribute('aria-hidden', 'true');

        overlay.innerHTML = `
            <div class=\"actor-modal-dialog\">
                <button type=\"button\" class=\"actor-modal-close\" aria-label=\"Kapat\">
                    <i class=\"fas fa-times\"></i>
                </button>
                <div class=\"actor-modal-body\" id=\"actorModalBody\"></div>
            </div>
        `;

        document.body.appendChild(overlay);

        const closeBtn = overlay.querySelector('.actor-modal-close');
        const closeModal = () => {
            overlay.classList.remove('active');
            overlay.setAttribute('aria-hidden', 'true');
            document.removeEventListener('keydown', handleKeydown);
        };

        const handleKeydown = (e) => {
            if (e.key === 'Escape') closeModal();
        };

        closeBtn.addEventListener('click', closeModal);
        overlay.addEventListener('click', (e) => {
            if (e.target === overlay) closeModal();
        });
        overlay._closeModal = closeModal;
        overlay._handleKeydown = handleKeydown;
    }
    return overlay;
}

async function openActorModal(actorId, fallbackName, fallbackPhoto, contextCharacter, tmdbId, tvmazeId) {
    const overlay = getOrCreateActorModal();
    const modalBody = overlay.querySelector('#actorModalBody');
    const defaultAvatarSvg = "data:image/svg+xml;charset=utf-8,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 viewBox=%220 0 100 100%22 width=%22100%22 height=%22100%22%3E%3Ccircle cx=%2250%22 cy=%2250%22 r=%2250%22 fill=%22%231b1c24%22/%3E%3Ccircle cx=%2250%22 cy=%2238%22 r=%2214%22 fill=%22%23505465%22/%3E%3Cpath d=%22M25 80c0-13.8 11.2-25 25-25s25 11.2 25 25v6H25v-6z%22 fill=%22%23505465%22/%3E%3C/svg%3E";

    // Render instant skeleton header while network request completes
    modalBody.innerHTML = `
        <div class=\"actor-header-row\">
            <div class=\"actor-modal-photo-wrap\">
                <img src=\"${fallbackPhoto || defaultAvatarSvg}\" alt=\"${escapeHtml(fallbackName || 'Oyuncu')}\" decoding=\"async\"
                     onerror=\"this.onerror=null; this.src='${defaultAvatarSvg}'\">
            </div>
            <div class=\"actor-header-details\">
                <h2>${escapeHtml(fallbackName || 'Oyuncu')}</h2>
                <div class=\"actor-badges\">
                    <span class=\"actor-badge primary\"><i class=\"fas fa-user\"></i> Oyuncu</span>
                    ${contextCharacter ? `<span class=\"actor-badge\"><i class=\"fas fa-mask\"></i> Bu Yapımda: ${escapeHtml(contextCharacter)}</span>` : ''}
                </div>
            </div>
        </div>
        <div class=\"actor-modal-loading\">
            <i class=\"fas fa-circle-notch fa-spin\"></i>
            <span>Oyuncu detayları ve yapımları yükleniyor...</span>
        </div>
    `;

    overlay.classList.add('active');
    overlay.setAttribute('aria-hidden', 'false');
    document.addEventListener('keydown', overlay._handleKeydown);

    try {
        const validActorId = actorId && actorId !== 'null' && actorId !== 'undefined' ? actorId : null;
        let endpoint = '';
        if (validActorId) {
            endpoint = `/api/actor/${validActorId}`;
        } else {
            const params = new URLSearchParams();
            if (fallbackName) params.append('name', fallbackName);
            if (tmdbId) params.append('tmdbId', tmdbId);
            if (tvmazeId) params.append('tvmazeId', tvmazeId);
            if (fallbackPhoto) params.append('photoUrl', fallbackPhoto);
            endpoint = `/api/actor/resolve?${params.toString()}`;
        }

        const res = await fetch(endpoint);
        if (!res.ok) {
            throw new Error('Actor info could not be retrieved');
        }
        const actor = await res.json();
        renderActorModalContent(modalBody, actor, fallbackName, fallbackPhoto, contextCharacter, defaultAvatarSvg);
    } catch (e) {
        console.error('Actor fetch error:', e);
        modalBody.innerHTML = `
            <div class=\"actor-header-row\">
                <div class=\"actor-modal-photo-wrap\">
                    <img src=\"${fallbackPhoto || defaultAvatarSvg}\" alt=\"${escapeHtml(fallbackName || 'Oyuncu')}\" decoding=\"async\">
                </div>
                <div class=\"actor-header-details\">
                    <h2>${escapeHtml(fallbackName || 'Oyuncu')}</h2>
                    <div class=\"actor-badges\">
                        <span class=\"actor-badge primary\"><i class=\"fas fa-user\"></i> Oyuncu</span>
                    </div>
                </div>
            </div>
            <div class=\"actor-empty-prod\" style=\"margin-top: 20px;\">
                Oyuncu detayları şu anda yüklenemedi. Lütfen daha sonra tekrar deneyiniz.
            </div>
        `;
    }
}

function renderActorModalContent(modalBody, actor, fallbackName, fallbackPhoto, contextCharacter, defaultAvatarSvg) {
    const name = actor.name || fallbackName || 'Oyuncu';
    const photo = actor.photoUrl || fallbackPhoto || defaultAvatarSvg;
    const knownFor = actor.knownFor || 'Oyuncu';
    const birthInfo = formatBirthDate(actor.birthday, actor.deathday);
    const placeOfBirth = actor.placeOfBirth;

    // Badges array
    const badgesHtml = [
        `<span class=\"actor-badge primary\"><i class=\"fas fa-film\"></i> ${escapeHtml(knownFor)}</span>`
    ];

    if (birthInfo) {
        badgesHtml.push(`<span class=\"actor-badge\"><i class=\"fas fa-birthday-cake\"></i> ${escapeHtml(birthInfo)}</span>`);
    }

    if (placeOfBirth) {
        badgesHtml.push(`<span class=\"actor-badge\"><i class=\"fas fa-map-marker-alt\"></i> ${escapeHtml(placeOfBirth)}</span>`);
    }

    if (contextCharacter) {
        badgesHtml.push(`<span class=\"actor-badge\"><i class=\"fas fa-mask\"></i> Bu Yapımda: ${escapeHtml(contextCharacter)}</span>`);
    }

    // Bio - NO nested scrollbar
    const bioHtml = actor.biography
        ? `<div class=\"actor-bio-text\">${escapeHtml(actor.biography)}</div>`
        : `<div class=\"actor-bio-text empty\">Bu oyuncu için henüz biyografi bilgisi eklenmedi.</div>`;

    // Productions
    const prods = actor.productions || [];
    let prodsHtml = '';
    if (prods.length > 0) {
        prodsHtml = `
            <div class=\"actor-productions-grid\">
                ${prods.map(p => {
                    const isFilm = p.type === 'movie';
                    const badgeClass = isFilm ? 'film' : 'dizi';
                    const badgeText = isFilm ? 'Film' : (p.seriesType || 'Dizi');
                    const linkUrl = `/${p.slug || p.id}`;
                    const title = p.name || 'İsimsiz Yapım';
                    const year = p.releaseYear || '';
                    const role = cleanRoleName(p.characterName, title);
                    const category = p.category || '';
                    const poster = p.posterUrl || `/media/image/${p.id}?v=2`;

                    return `
                        <a href=\"${linkUrl}\" class=\"actor-prod-card\" title=\"${escapeHtml(title)} izle\">
                            <div class=\"actor-prod-poster\">
                                <span class=\"actor-prod-badge ${badgeClass}\">${badgeText}</span>
                                ${year ? `<span class=\"actor-prod-year\">${year}</span>` : ''}
                                <img src=\"${poster}\" alt=\"${escapeHtml(title)}\" loading=\"lazy\" decoding=\"async\"
                                     onerror=\"this.style.display='none';\">
                            </div>
                            <div class=\"actor-prod-info\">
                                <div class=\"actor-prod-title\">${escapeHtml(title)}</div>
                                ${role ? `<div class=\"actor-prod-role\"><i class=\"fas fa-user-tag\" style=\"font-size:0.7rem; margin-right:4px;\"></i>${escapeHtml(role)}</div>` : ''}
                                ${category ? `<div class=\"actor-prod-category\">${escapeHtml(category)}</div>` : ''}
                            </div>
                        </a>
                    `;
                }).join('')}
            </div>
        `;
    } else {
        prodsHtml = `<div class=\"actor-empty-prod\">Platformumuzda bu oyuncunun yer aldığı başka bir yapım henüz bulunmuyor.</div>`;
    }

    modalBody.innerHTML = `
        <div class=\"actor-header-row\">
            <div class=\"actor-modal-photo-wrap\">
                <img src=\"${photo}\" alt=\"${escapeHtml(name)}\" decoding=\"async\"
                     onerror=\"this.onerror=null; this.src='${defaultAvatarSvg}'\">
            </div>
            <div class=\"actor-header-details\">
                <h2>${escapeHtml(name)}</h2>
                <div class=\"actor-badges\">
                    ${badgesHtml.join('')}
                </div>
            </div>
        </div>

        <div class=\"actor-modal-section-title\">
            <i class=\"fas fa-book-open\"></i> Biyografi
        </div>
        ${bioHtml}

        <div class=\"actor-modal-section-title\">
            <i class=\"fas fa-tv\"></i> Platformda Yer Aldığı Yapımlar
            <span class=\"count-badge\">${prods.length} Yapım</span>
        </div>
        ${prodsHtml}
    `;
}

function formatBirthDate(birthStr, deathStr) {
    if (!birthStr) return null;
    const months = ['Ocak', 'Şubat', 'Mart', 'Nisan', 'Mayıs', 'Haziran', 'Temmuz', 'Ağustos', 'Eylül', 'Ekim', 'Kasım', 'Aralık'];
    try {
        const parts = birthStr.split('-');
        if (parts.length < 3) return birthStr;
        const year = parseInt(parts[0], 10);
        const monthIndex = parseInt(parts[1], 10) - 1;
        const day = parseInt(parts[2], 10);
        const formattedDate = `${day} ${months[monthIndex] || ''} ${year}`;

        if (deathStr) {
            const dParts = deathStr.split('-');
            const dYear = parseInt(dParts[0], 10);
            const ageAtDeath = dYear - year;
            return `${formattedDate} (${ageAtDeath > 0 ? ageAtDeath + ' yaşında vefat etti' : ''})`;
        } else {
            const today = new Date();
            let age = today.getFullYear() - year;
            const m = today.getMonth() - monthIndex;
            if (m < 0 || (m === 0 && today.getDate() < day)) {
                age--;
            }
            return `${formattedDate} (${age} yaşında)`;
        }
    } catch (e) {
        return birthStr;
    }
}

function escapeHtml(text) {
    if (!text) return '';
    return String(text)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#039;');
}

function getCountryName(code) {
    if (!code) return null;
    const countries = {
        'kr': 'Güney Kore',
        'jp': 'Japonya',
        'th': 'Tayland',
        'cn': 'Çin',
        'tw': 'Tayvan',
        'ph': 'Filipinler',
        'id': 'Endonezya',
        'my': 'Malezya',
        'sg': 'Singapur',
        'be': 'Belçika',
        'us': 'USA',
        'ch': 'İsviçre',
        'hk': 'Hong Kong',
        'ca': 'Kanada',
        'es': 'İspanya',
        'in': 'Hindistan',
        'vn': 'Vietnam',
        'kh': 'Kamboçya',
        'ee': 'Estonya',
        'de': 'Almanya',
        'fr': 'Fransa',
        'hr': 'Hırvatistan',
        'nl': 'Hollanda',
        'gb': 'UK',
        'at': 'Avusturya',
        'it': 'İtalya',
        'pl': 'Polonya',
        'ar': 'Arjantin',
        'br': 'Brezilya',
        'ie': 'İrlanda',
        'au': 'Avustralya',
        'pt': 'Portekiz',
        'prt': 'Portekiz',
        'tr': 'Türkiye',
        'ru': 'Rusya',
        'uk': 'UK',
        'usa': 'USA'
    };
    return countries[code.toLowerCase()] || code;
}

function setupDetailsToggle(data) {
    const detailsToggle = document.querySelector('.details-toggle');
    const detailsContainer = document.querySelector('.content-details-container');
    if (!detailsToggle) return;

    const isMovie = data.type === 'movie' || (data.isUpcoming && (data.category === 'Movie' || data.upcomingType === 'Movie'));

    if (isMovie) {
        // Film: Mevcut açılabilir / kapanabilir akordiyon davranışı
        detailsToggle.classList.remove('is-link');
        const icon = detailsToggle.querySelector('i');
        if (icon) {
            icon.className = 'fas fa-chevron-down';
        }
        const span = detailsToggle.querySelector('span');
        if (span) {
            span.textContent = 'İçerik Detayları';
        }

        detailsToggle.onclick = () => {
            detailsToggle.classList.toggle('active');
            if (detailsContainer) {
                detailsContainer.classList.toggle('open');
            }
        };
    } else {
        // Dizi ve Program: Açılabilir olmasın, tıklandığında dizi/program bilgi ekranına gitsin
        detailsToggle.classList.add('is-link');
        detailsToggle.classList.remove('active');
        if (detailsContainer) {
            detailsContainer.classList.remove('open');
            detailsContainer.style.display = 'none';
        }

        const icon = detailsToggle.querySelector('i');
        if (icon) {
            icon.className = 'fas fa-chevron-right';
        }

        const span = detailsToggle.querySelector('span');
        const isProgram = (data.seriesType === 'Program' || (data.seriesName && data.seriesName.toLowerCase().includes('program')));
        const label = isProgram ? 'Program Detayları' : 'Dizi Detayları';
        if (span) {
            span.textContent = label;
        }

        const rawSlug = data.seriesSlug || (data.type === 'series' ? data.slug : null);
        let targetUrl = null;
        if (data.isUpcoming) {
            targetUrl = rawSlug
                ? `/series/${encodeURIComponent(rawSlug.replace(/^\/+/, ''))}`
                : ((data.seriesId || data.id) ? `/series/${encodeURIComponent(data.seriesId || data.id)}` : null);
        } else {
            targetUrl = rawSlug
                ? `/${rawSlug.replace(/^\/+/, '')}`
                : (data.seriesId ? `/series/${data.seriesId}` : null);
        }

        if (targetUrl) {
            detailsToggle.setAttribute('title', `${label} sayfasına git`);
            detailsToggle.onclick = (e) => {
                e.preventDefault();
                if (e.ctrlKey || e.metaKey) {
                    window.open(targetUrl, '_blank');
                } else {
                    window.location.href = targetUrl;
                }
            };
            detailsToggle.onauxclick = (e) => {
                if (e.button === 1) {
                    e.preventDefault();
                    window.open(targetUrl, '_blank');
                }
            };
        }
    }
}
