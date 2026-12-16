import { cleanup } from '@testing-library/react';
import { afterEach, vi } from 'vitest';
import { resetHttpStateForTests } from '../api/http';

// jsdom 에 없는 브라우저 기능의 최소 대역. 스크롤 위치(ScrollRestoration)는 실제 브라우저에서 확인한다.
window.scrollTo = () => undefined;
Element.prototype.scrollIntoView = () => undefined;

// <dialog>: 열림 상태와 닫힘 이벤트만 흉내 낸다. 포커스 가두기·바깥 비활성·Esc 처리는 브라우저가 한다.
HTMLDialogElement.prototype.showModal = function showModal() {
  if (this.open) throw new DOMException('already open', 'InvalidStateError');
  this.setAttribute('open', '');
};
HTMLDialogElement.prototype.close = function close() {
  if (!this.open) return;
  this.removeAttribute('open');
  this.dispatchEvent(new Event('close'));
};

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  // fetch 래퍼의 모듈 상태(진행 중인 재발급, 세션 만료 리스너)와 CSRF 쿠키·재발급 시각을 테스트마다 비운다.
  resetHttpStateForTests();
  document.cookie = 'XSRF-TOKEN=; path=/; max-age=0';
  localStorage.clear();
});
