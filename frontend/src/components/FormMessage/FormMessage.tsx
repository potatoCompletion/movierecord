import type { ReactNode, Ref } from 'react';
import styles from './FormMessage.module.css';

type Tone = 'error' | 'info' | 'success';

const TONE_LEAD: Record<Tone, string> = { error: '오류', info: '안내', success: '완료' };

interface FormMessageProps {
  tone: Tone;
  children: ReactNode;
  /** 오류가 났을 때 포커스를 옮길 수 있게 받는다(tabIndex -1). */
  messageRef?: Ref<HTMLParagraphElement>;
}

/**
 * 폼 전체에 대한 안내(로그인 실패, 가입 완료 등). 색만으로 구분하지 않도록 앞에 짧은 머리말을 붙인다.
 * 라이브 영역(role)은 이 컴포넌트를 감싸는 쪽이 처음부터 두고, 내용만 바꾼다.
 */
export function FormMessage({ tone, children, messageRef }: FormMessageProps) {
  return (
    <p ref={messageRef} className={styles.message} data-tone={tone} tabIndex={-1}>
      <span className={styles.lead}>{TONE_LEAD[tone]}</span>
      <span>{children}</span>
    </p>
  );
}
