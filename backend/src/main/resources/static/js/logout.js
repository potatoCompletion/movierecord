// 로그아웃 버튼(헤더, 마이페이지 사이드 메뉴): 리프레시 토큰을 서버에서 폐기하려면 POST /api/auth/logout 을 불러야 한다.
// 리프레시 쿠키는 Path=/api/auth 라 폼 대상인 POST /auth/logout 으로는 전송되지 않기 때문이다.
// 폼의 _csrf 숨은 필드를 그대로 보내므로 CSRF 검사도 폼 제출과 같다.
//
// API 가 성공(2xx)하면 홈으로 간다. 네트워크 오류이거나 2xx 가 아니면(CSRF 403, 레이트리밋 429, 5xx 등) 원래 폼 제출
// (POST /auth/logout: 인증 쿠키 3개를 지우고 홈으로)로 넘어가 적어도 브라우저의 로그인 상태는 끝낸다.
//
// 로그아웃하면 SPA 가 이 브라우저에 둔 감상평 임시 저장도 지운다(같은 기기를 쓰는 다른 사람에게 남지 않게).
// 키 이름은 frontend/src/lib/draftStorage.ts 와 같아야 한다(그쪽 테스트가 이 파일을 확인한다).
//
// form.submit() 은 submit 이벤트를 다시 발생시키지 않으므로 이 핸들러가 다시 불리지 않는다(루프 없음).
(function () {
    const DRAFT_KEY_PREFIX = 'movierecord:record-draft:';
    const DRAFTS_CLEARED_AT_KEY = 'movierecord:record-drafts-cleared-at';

    function clearRecordDrafts() {
        try {
            Object.keys(localStorage)
                .filter(key => key.startsWith(DRAFT_KEY_PREFIX))
                .forEach(key => localStorage.removeItem(key));
            // 다른 탭에 열려 있는 작성 화면이 로그아웃 뒤에 다시 임시 저장하지 않게 한다.
            localStorage.setItem(DRAFTS_CLEARED_AT_KEY, String(Date.now()));
        } catch (e) {
            // 저장소를 쓸 수 없는 브라우저에는 임시 저장도 없다.
        }
    }

    function fallback(form) {
        clearRecordDrafts();
        form.submit();
    }

    document.querySelectorAll('form[data-api-logout]').forEach(form => {
        form.addEventListener('submit', event => {
            event.preventDefault();
            fetch(form.dataset.apiLogout, {
                method: 'POST',
                body: new URLSearchParams(new FormData(form)),
                credentials: 'same-origin'
            })
                .then(response => {
                    if (response.ok) {
                        clearRecordDrafts();
                        window.location.assign('/');
                    } else {
                        fallback(form);
                    }
                })
                .catch(() => fallback(form));
        });
    });
})();
