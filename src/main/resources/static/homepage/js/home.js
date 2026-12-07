import { initHero } from './hero.js?v=2';
import { initWeeklyBest } from './weeklyBest.js?v=2';
import { initFeaturedContent } from './featuredContent.js?v=5';
import { initSearch } from './search.js?v=2';

document.addEventListener('DOMContentLoaded', () => {
    initHero();
    initWeeklyBest();
    initFeaturedContent();
    initSearch();
});
