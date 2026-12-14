import { fireEvent } from '@testing-library/react';

/**
 * 링크를 누르고, React(루트에 위임된 핸들러)까지 거친 뒤 기본 동작이 막혔는지 돌려준다.
 * true 면 라우터가 가로챈 것이고(전체 페이지 이동 없음), false 면 브라우저가 전체 페이지로 이동한다.
 * 문서 단계 리스너는 React 루트보다 뒤에 불리므로 거기서 확인하고, jsdom 의 페이지 이동은 막아 둔다.
 */
export function clickAndCheckPrevented(link: HTMLElement): boolean {
  let prevented: boolean | undefined;
  const listener = (event: MouseEvent) => {
    prevented = event.defaultPrevented;
    event.preventDefault();
  };
  document.addEventListener('click', listener);
  try {
    fireEvent.click(link);
  } finally {
    document.removeEventListener('click', listener);
  }
  if (prevented === undefined) throw new Error('클릭 이벤트가 문서까지 오지 않았습니다');
  return prevented;
}
