/**
 * 전체 페이지 이동. 로그인·로그아웃 뒤 쿠키를 새로 읽은 화면을 받을 때 쓴다(로그인 뒤 돌아갈 주소는 Spring 이 주는 화면일 수도 있다).
 * 테스트가 jsdom 의 미구현 네비게이션 대신 이 객체를 바꿔 끼운다.
 */
export const browserNavigation = {
  assign(url: string): void {
    window.location.assign(url);
  },
};
