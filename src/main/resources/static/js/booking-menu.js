// 상세 페이지 "예매하기" 드롭다운.
// 마우스가 있는 기기는 CSS :hover 로 열리고, 여기서는 클릭·탭·키보드로 여닫는 동작과 aria-expanded 를 맡는다.
(function () {
    const menu = document.querySelector('[data-booking-menu]');
    if (!menu) return;

    const trigger = menu.querySelector('.booking-trigger');

    function setOpen(open) {
        menu.toggleAttribute('data-open', open);
        trigger.setAttribute('aria-expanded', String(open));
    }

    trigger.addEventListener('click', function () {
        setOpen(!menu.hasAttribute('data-open'));
    });

    document.addEventListener('click', function (event) {
        if (!menu.contains(event.target)) setOpen(false);
    });

    menu.addEventListener('keydown', function (event) {
        if (event.key === 'Escape' && menu.hasAttribute('data-open')) {
            setOpen(false);
            trigger.focus();
        }
    });

    menu.addEventListener('focusout', function (event) {
        if (!menu.contains(event.relatedTarget)) setOpen(false);
    });
})();
