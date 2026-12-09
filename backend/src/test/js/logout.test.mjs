// src/main/resources/static/js/logout.js 동작 테스트. Node 내장 테스트 러너만 쓴다(외부 패키지 없음).
//   node --test backend/src/test/js/*.test.mjs
// 브라우저 API(document, fetch, FormData, location)는 vm 컨텍스트에 최소한의 가짜로 넣는다.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const SCRIPT = readFileSync(
    fileURLToPath(new URL('../../main/resources/static/js/logout.js', import.meta.url)), 'utf8');

/** logout.js 를 가짜 브라우저 환경에서 실행하고, 폼 제출 결과(이동 경로, 폼 제출 횟수, fetch 호출)를 돌려준다. */
async function submitLogout(fetchImpl) {
    const calls = { fetch: [], assign: [], submit: 0, prevented: 0 };
    let submitListener;
    const form = {
        dataset: { apiLogout: '/api/auth/logout' },
        fields: [['_csrf', 'masked-token']],
        addEventListener(type, listener) {
            assert.equal(type, 'submit');
            submitListener = listener;
        },
        submit() {
            // 실제 브라우저처럼 submit 이벤트를 다시 발생시키지 않는다.
            calls.submit += 1;
        },
    };
    const context = {
        document: {
            querySelectorAll(selector) {
                assert.equal(selector, 'form[data-api-logout]');
                return [form];
            },
        },
        FormData: class {
            constructor(target) {
                return target.fields;
            }
        },
        URLSearchParams,
        fetch: (url, init) => {
            calls.fetch.push({ url, init });
            return fetchImpl();
        },
        window: { location: { assign: path => calls.assign.push(path) } },
    };
    vm.runInNewContext(SCRIPT, context);
    submitListener({ preventDefault: () => { calls.prevented += 1; } });
    // fetch 의 then/catch 가 끝날 때까지 기다린다.
    await new Promise(resolve => setImmediate(resolve));
    return calls;
}

test('API 로그아웃이 성공하면 홈으로 가고 폼은 다시 제출하지 않는다', async () => {
    const calls = await submitLogout(() => Promise.resolve({ ok: true, status: 204 }));

    assert.equal(calls.prevented, 1);
    assert.equal(calls.fetch.length, 1);
    assert.equal(calls.fetch[0].url, '/api/auth/logout');
    assert.equal(calls.fetch[0].init.method, 'POST');
    assert.equal(calls.fetch[0].init.credentials, 'same-origin');
    assert.equal(calls.fetch[0].init.body.toString(), '_csrf=masked-token');
    assert.deepEqual(calls.assign, ['/']);
    assert.equal(calls.submit, 0);
});

for (const status of [403, 429, 500, 502]) {
    test(`API 로그아웃이 ${status} 이면 홈으로 가지 않고 원래 폼(/auth/logout)을 한 번 제출한다`, async () => {
        const calls = await submitLogout(() => Promise.resolve({ ok: false, status }));

        assert.deepEqual(calls.assign, []);
        assert.equal(calls.submit, 1);
    });
}

test('네트워크 오류면 원래 폼을 한 번 제출한다', async () => {
    const calls = await submitLogout(() => Promise.reject(new TypeError('Failed to fetch')));

    assert.deepEqual(calls.assign, []);
    assert.equal(calls.submit, 1);
});
