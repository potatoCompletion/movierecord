// src/main/resources/static/js/tmdb-search.js 동작 테스트. Node 내장 테스트 러너만 쓴다(외부 패키지 없음).
//   node --test backend/src/test/js/*.test.mjs
// 브라우저 API(document, fetch, setTimeout)는 vm 컨텍스트에 최소한의 가짜로 넣는다.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const SCRIPT = readFileSync(
    fileURLToPath(new URL('../../main/resources/static/js/tmdb-search.js', import.meta.url)), 'utf8');

const IMAGE_BASE = 'https://image.tmdb.org/t/p/w300';

/** 테스트에 필요한 만큼만 흉내 낸 DOM 요소. innerHTML 은 일부러 두지 않아 쓰면 바로 드러나게 한다. */
class FakeElement {
    constructor(tagName) {
        this.tagName = tagName.toUpperCase();
        this.children = [];
        this.parent = null;
        this.text = '';
        this.className = '';
        this.dataset = {};
        this.style = {};
        this.hidden = false;
        this.value = '';
        this.listeners = {};
        const classes = new Set();
        this.classList = {
            add: c => classes.add(c),
            remove: c => classes.delete(c),
            contains: c => classes.has(c),
        };
    }

    get textContent() {
        return this.text + this.children.map(c => c.textContent).join('');
    }

    set textContent(value) {
        this.replaceChildren();
        this.text = String(value);
    }

    appendChild(child) {
        child.parent = this;
        this.children.push(child);
        return child;
    }

    replaceChildren() {
        this.children.forEach(c => { c.parent = null; });
        this.children = [];
        this.text = '';
    }

    addEventListener(type, listener) {
        (this.listeners[type] ||= []).push(listener);
    }

    dispatch(type, event = {}) {
        (this.listeners[type] || []).forEach(l => l({ target: this, preventDefault() {}, ...event }));
    }

    contains(node) {
        for (let n = node; n; n = n.parent) {
            if (n === this) return true;
        }
        return false;
    }

    scrollIntoView() {}

    /** 클래스 이름 하나(".x")만 지원한다. */
    querySelectorAll(selector) {
        const cls = selector.replace(/^\./, '');
        const found = [];
        const walk = el => el.children.forEach(c => {
            if (c.className.split(' ').includes(cls)) found.push(c);
            walk(c);
        });
        walk(this);
        return found;
    }

    querySelector(selector) {
        return this.querySelectorAll(selector)[0] || null;
    }
}

/** tmdb-search.js 를 가짜 기록 폼에서 실행한다. fetch 는 그때의 검색 결과(setItems 로 바꿈)를 돌려준다. */
function setup(initialItems) {
    let items = initialItems;
    const ids = ['title', 'tmdbDropdown', 'thumbPreview', 'tmdbId', 'mediaType', 'posterPath'];
    const els = Object.fromEntries(ids.map(id => [id, new FakeElement(id === 'title' ? 'input' : 'div')]));
    els.tmdbDropdown.hidden = true;
    const fetchCalls = [];
    const context = {
        document: {
            getElementById: id => els[id] || null,
            createElement: tag => new FakeElement(tag),
            addEventListener() {},
        },
        fetch: url => {
            fetchCalls.push(url);
            return Promise.resolve({ json: () => Promise.resolve(items) });
        },
        // 디바운스 대기 없이 바로 실행한다.
        setTimeout: fn => { fn(); return 0; },
        clearTimeout() {},
        encodeURIComponent,
        String,
    };
    vm.runInNewContext(SCRIPT, context);
    return { els, fetchCalls, setItems: next => { items = next; } };
}

async function typeQuery(els, query) {
    els.title.value = query;
    els.title.dispatch('input');
    // fetch → json → render 의 then 이 끝날 때까지 기다린다.
    await new Promise(resolve => setImmediate(resolve));
}

test('검색 결과로 포스터·제목·연도·배지가 있는 드롭다운 항목을 만든다', async () => {
    const { els, fetchCalls } = setup([
        { id: 1, title: '영화 하나', posterPath: '/a.jpg', mediaType: 'movie', releaseDate: '2020-05-01' },
        { id: 2, title: '드라마', posterPath: null, mediaType: 'tv', releaseDate: null },
    ]);
    await typeQuery(els, '하나 둘');

    assert.deepEqual(fetchCalls, ['/api/tmdb/search?query=' + encodeURIComponent('하나 둘')]);
    const dropdown = els.tmdbDropdown;
    assert.equal(dropdown.hidden, false);
    const rows = dropdown.querySelectorAll('.tmdb-item');
    assert.equal(rows.length, 2);

    const [first, second] = rows;
    assert.equal(first.dataset.index, 0);
    const img = first.querySelector('.tmdb-item-poster').children[0];
    assert.equal(img.tagName, 'IMG');
    assert.equal(img.src, IMAGE_BASE + '/a.jpg');
    assert.equal(img.alt, '');
    assert.equal(first.querySelector('.tmdb-item-title').textContent, '영화 하나');
    assert.equal(first.querySelector('.tmdb-item-meta').textContent, '2020 · 영화');
    assert.equal(first.querySelector('.tmdb-badge').textContent, '영화');

    assert.equal(second.querySelector('.no-poster').textContent, '?');
    assert.equal(second.querySelector('.tmdb-item-meta').textContent, '— · TV');
});

test('외부 값에 HTML 이 섞여 있어도 요소로 만들지 않고 텍스트로만 넣는다', async () => {
    const title = '<img src=x onerror="alert(1)">제목';
    const { els } = setup([
        { id: 3, title, posterPath: null, mediaType: 'movie', releaseDate: '<b>1999</b>' },
    ]);
    await typeQuery(els, 'x');

    const row = els.tmdbDropdown.querySelector('.tmdb-item');
    const titleEl = row.querySelector('.tmdb-item-title');
    assert.equal(titleEl.textContent, title);
    assert.equal(titleEl.children.length, 0);
    // 항목 안의 요소는 정해진 구조뿐이다(제목·연도 값에서 생긴 요소가 없다).
    const tags = [];
    const walk = el => el.children.forEach(c => { tags.push(c.tagName + '.' + c.className); walk(c); });
    walk(row);
    assert.deepEqual(tags, [
        'DIV.tmdb-item-poster', 'SPAN.no-poster',
        'DIV.tmdb-item-info', 'SPAN.tmdb-item-title', 'SPAN.tmdb-item-meta', 'SPAN.tmdb-badge',
    ]);
    assert.equal(row.querySelector('.tmdb-item-meta').textContent, '<b>1 · 영화');
});

test('항목을 클릭하면 폼 hidden 필드와 썸네일을 채우고 드롭다운을 닫는다', async () => {
    const { els } = setup([
        { id: 42, title: '선택작', posterPath: '/p.jpg', mediaType: 'tv', releaseDate: '2001-01-01' },
    ]);
    els.thumbPreview.textContent = '포스터 없음';
    await typeQuery(els, '선택');

    els.tmdbDropdown.querySelector('.tmdb-item').dispatch('click');

    assert.equal(els.tmdbId.value, 42);
    assert.equal(els.mediaType.value, 'tv');
    assert.equal(els.posterPath.value, '/p.jpg');
    assert.equal(els.title.value, '선택작');
    assert.equal(els.thumbPreview.style.backgroundImage, 'url("' + IMAGE_BASE + '/p.jpg")');
    assert.equal(els.thumbPreview.textContent, '');
    assert.equal(els.tmdbDropdown.hidden, true);
    assert.equal(els.tmdbDropdown.children.length, 0);
});

test('포스터 경로에 특수 문자가 있어도 썸네일 배경은 url("...") 문자열 하나다', async () => {
    const cases = [
        // 괄호·공백·작은따옴표는 큰따옴표 문자열 안에서 그대로 쓸 수 있다.
        ["/a (1) 'b'.jpg", "/a (1) 'b'.jpg"],
        ['/a"), url("//other.example/b.jpg', '/a%22), url(%22//other.example/b.jpg'],
        ['/a\\', '/a%5C'],
        ['/a\r\n\fb.jpg', '/a%0D%0A%0Cb.jpg'],
    ];
    for (const [posterPath, expected] of cases) {
        const { els } = setup([{ id: 8, title: '특수', posterPath, mediaType: 'movie' }]);
        await typeQuery(els, '특수');

        els.tmdbDropdown.querySelector('.tmdb-item').dispatch('click');

        assert.equal(els.thumbPreview.style.backgroundImage, 'url("' + IMAGE_BASE + expected + '")');
        // 폼으로 보내는 값은 바꾸지 않는다.
        assert.equal(els.posterPath.value, posterPath);
    }
});

test('포스터가 없는 항목을 고르면 썸네일에 안내 문구를 넣는다', async () => {
    const { els } = setup([{ id: 7, title: '무포스터', posterPath: null, mediaType: 'movie' }]);
    els.thumbPreview.style.backgroundImage = 'url(old)';
    await typeQuery(els, '무');

    els.tmdbDropdown.querySelector('.tmdb-item').dispatch('click');

    assert.equal(els.thumbPreview.style.backgroundImage, '');
    assert.equal(els.thumbPreview.textContent, '포스터 없음');
    assert.equal(els.posterPath.value, '');
});

test('결과가 비면 드롭다운을 숨기고 이전 항목을 지운다', async () => {
    const { els, setItems } = setup([{ id: 1, title: 'a', mediaType: 'movie' }]);
    await typeQuery(els, 'a');
    assert.equal(els.tmdbDropdown.children.length, 1);

    setItems([]);
    await typeQuery(els, 'ab');

    assert.equal(els.tmdbDropdown.hidden, true);
    assert.equal(els.tmdbDropdown.children.length, 0);
});

test('공백만 입력하면 검색하지 않고 드롭다운을 닫는다', async () => {
    const { els, fetchCalls } = setup([{ id: 1, title: 'a', mediaType: 'movie' }]);
    await typeQuery(els, 'a');

    await typeQuery(els, '   ');

    assert.equal(fetchCalls.length, 1);
    assert.equal(els.tmdbDropdown.hidden, true);
    assert.equal(els.tmdbDropdown.children.length, 0);
});
