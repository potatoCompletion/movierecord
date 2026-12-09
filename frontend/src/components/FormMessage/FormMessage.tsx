import type { ReactNode } from 'react';
import styles from './FormMessage.module.css';

type Tone = 'error' | 'info' | 'success';

const TONE_LEAD: Record<Tone, string> = { error: '오류', info: '안내', success: '완료' };

interface FormMessageProps {
  tone: Tone;
  children: ReactNode;
}

/**
 * 폼 전체에 대한 안내(로그인 실패, 가입 완료 등)의 보이는 부분. 색만으로 구분하지 않도록 앞에 짧은 머리말을 붙인다.
 * 라이브 영역 역할은 두지 않는다. 스크린리더 알림은 항상 마운트된 Announcer 가 맡는다(두 번 읽히지 않게).
 */
export function FormMessage({ tone, children }: FormMessageProps) {
  return (
    <p className={styles.message} data-tone={tone}>
      <span className={styles.lead}>{TONE_LEAD[tone]}</span>
      <span>{children}</span>
    </p>
  );
}
