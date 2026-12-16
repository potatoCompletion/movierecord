(function () {
    const searchInput = document.getElementById('title');
    const dropdown = document.getElementById('tmdbDropdown');
    const thumbPreview = document.getElementById('thumbPreview');
    const tmdbIdInput = document.getElementById('tmdbId');
    const mediaTypeInput = document.getElementById('mediaType');
    const posterPathInput = document.getElementById('posterPath');

    if (!searchInput || !dropdown) return;

    const IMAGE_BASE = 'https://image.tmdb.org/t/p/w300';
    let debounceTimer;
    let activeIndex = -1;
    let currentItems = [];

    function search(query) {
        if (!query.trim()) {
            hideDropdown();
            return;
        }
        fetch('/api/tmdb/search?query=' + encodeURIComponent(query))
            .then(function (r) { return r.json(); })
            .then(function (items) { renderDropdown(items); })
            .catch(function () { hideDropdown(); });
    }

    function createSpan(className, text) {
        const span = document.createElement('span');
        span.className = className;
        span.textContent = text;
        return span;
    }

    // 외부(TMDB) 값은 HTML 문자열로 조립하지 않고 DOM 노드의 텍스트·속성으로만 넣는다.
    function createItem(item, i) {
        const el = document.createElement('div');
        el.className = 'tmdb-item';
        el.dataset.index = i;
        const year = item.releaseDate ? String(item.releaseDate).slice(0, 4) : '—';
        const badge = item.mediaType === 'tv' ? 'TV' : '영화';

        const poster = document.createElement('div');
        poster.className = 'tmdb-item-poster';
        if (item.posterPath) {
            const img = document.createElement('img');
            img.src = IMAGE_BASE + item.posterPath;
            img.alt = '';
            poster.appendChild(img);
        } else {
            poster.appendChild(createSpan('no-poster', '?'));
        }

        const meta = createSpan('tmdb-item-meta', year + ' · ');
        meta.appendChild(createSpan('tmdb-badge', badge));

        const info = document.createElement('div');
        info.className = 'tmdb-item-info';
        info.appendChild(createSpan('tmdb-item-title', item.title == null ? '' : String(item.title)));
        info.appendChild(meta);

        el.appendChild(poster);
        el.appendChild(info);
        el.addEventListener('click', function () { selectItem(item); });
        return el;
    }

    function renderDropdown(items) {
        currentItems = items;
        activeIndex = -1;
        dropdown.replaceChildren();
        if (!items.length) {
            dropdown.hidden = true;
            return;
        }
        items.forEach(function (item, i) {
            dropdown.appendChild(createItem(item, i));
        });
        dropdown.hidden = false;
    }

    function setActive(index) {
        const els = dropdown.querySelectorAll('.tmdb-item');
        els.forEach(function (el) { el.classList.remove('tmdb-item--active'); });
        if (index >= 0 && index < els.length) {
            els[index].classList.add('tmdb-item--active');
            els[index].scrollIntoView({ block: 'nearest' });
        }
        activeIndex = index;
    }

    // CSS url("...") 값. 문자열을 끝내거나 깨뜨리는 문자(큰따옴표·역슬래시·줄바꿈)만 퍼센트 인코딩한다.
    function cssUrl(url) {
        return 'url("' + url.replace(/["\\\r\n\f]/g, encodeURIComponent) + '")';
    }

    function selectItem(item) {
        if (tmdbIdInput) tmdbIdInput.value = item.id != null ? item.id : '';
        if (mediaTypeInput) mediaTypeInput.value = item.mediaType || '';
        if (posterPathInput) posterPathInput.value = item.posterPath || '';
        if (thumbPreview) {
            if (item.posterPath) {
                thumbPreview.style.backgroundImage = cssUrl(IMAGE_BASE + item.posterPath);
                thumbPreview.replaceChildren();
            } else {
                thumbPreview.style.backgroundImage = '';
                thumbPreview.textContent = '포스터 없음';
            }
        }
        searchInput.value = item.title || '';
        hideDropdown();
    }

    function hideDropdown() {
        dropdown.hidden = true;
        dropdown.replaceChildren();
        currentItems = [];
        activeIndex = -1;
    }

    searchInput.addEventListener('input', function () {
        clearTimeout(debounceTimer);
        debounceTimer = setTimeout(function () { search(searchInput.value); }, 300);
    });

    searchInput.addEventListener('keydown', function (e) {
        if (dropdown.hidden) return;
        const count = currentItems.length;
        if (e.key === 'ArrowDown') {
            e.preventDefault();
            setActive((activeIndex + 1) % count);
        } else if (e.key === 'ArrowUp') {
            e.preventDefault();
            setActive((activeIndex - 1 + count) % count);
        } else if (e.key === 'Enter' && activeIndex >= 0) {
            e.preventDefault();
            selectItem(currentItems[activeIndex]);
        } else if (e.key === 'Escape') {
            hideDropdown();
        }
    });

    document.addEventListener('click', function (e) {
        if (!dropdown.contains(e.target) && e.target !== searchInput) {
            hideDropdown();
        }
    });
})();
