// 헤더 로그아웃 버튼: 리프레시 토큰을 서버에서 폐기하려면 POST /api/auth/logout 을 불러야 한다.
// 리프레시 쿠키는 Path=/api/auth 라 폼 대상인 POST /auth/logout 으로는 전송되지 않기 때문이다.
// 폼의 _csrf 숨은 필드를 그대로 보내므로 CSRF 검사도 폼 제출과 같다. API 호출이 네트워크 오류로 실패하면
// 원래 폼 제출(쿠키 삭제 후 홈으로 이동)로 넘어간다.
(function () {
    document.querySelectorAll('form[data-api-logout]').forEach(form => {
        form.addEventListener('submit', event => {
            event.preventDefault();
            fetch(form.dataset.apiLogout, {
                method: 'POST',
                body: new URLSearchParams(new FormData(form)),
                credentials: 'same-origin'
            })
                .then(() => window.location.assign('/'))
                .catch(() => form.submit());
        });
    });
})();
