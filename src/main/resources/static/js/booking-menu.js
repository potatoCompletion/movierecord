// 상세 페이지 "예매하기" 드롭다운.
// 열림 상태는 data-open 하나로 다루고 aria-expanded 를 항상 함께 맞춘다.
// 마우스가 있는 기기는 들어가면 열고 나가면 닫는다. 클릭·탭·키보드로 연 메뉴는 고정(pinned)되어,
// 바깥 클릭, Escape, 포커스가 메뉴 밖으로 나갈 때, 또는 링크를 눌렀을 때 닫힌다.
// JS 가 없으면 CSS :hover 로만 열린다(data-enhanced 가 없을 때만 적용).
(function () {
    const menu = document.querySelector('[data-booking-menu]');
    if (!menu) return;

    const trigger = menu.querySelector('.booking-trigger');
    const canHover = window.matchMedia('(hover: hover)');
    let pinned = false;

    menu.setAttribute('data-enhanced', '');

    function setOpen(open) {
        menu.toggleAttribute('data-open', open);
        trigger.setAttribute('aria-expanded', String(open));
        if (!open) pinned = false;
    }

    trigger.addEventListener('click', function () {
        if (pinned) {
            setOpen(false);
            return;
        }
        pinned = true;
        setOpen(true);
    });

    menu.addEventListener('mouseenter', function () {
        if (canHover.matches) setOpen(true);
    });

    menu.addEventListener('mouseleave', function () {
        if (canHover.matches && !pinned) setOpen(false);
    });

    // 링크는 새 탭으로 열리므로, 돌아왔을 때 메뉴가 열린 채로 남지 않게 닫는다.
    menu.addEventListener('click', function (event) {
        if (event.target.closest('.booking-item')) setOpen(false);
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

    // relatedTarget 이 null 이면(페이지 빈 곳 클릭, 창 전환 등) 판단을 document 클릭 처리에 맡긴다.
    menu.addEventListener('focusout', function (event) {
        if (event.relatedTarget === null) return;
        if (!menu.contains(event.relatedTarget)) setOpen(false);
    });
})();
