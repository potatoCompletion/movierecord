import styles from './SiteFooter.module.css';

/**
 * 서버 렌더링 화면 공통 푸터(backend 의 templates/fragments/layout.html `footer`)와 로고·문구·순서를 같게 둔다.
 * 로고는 헤더 로고처럼 Spring 정적 경로의 파일을 그대로 쓴다. width/height 는 원본 비율(273.42 × 35.52)에 맞춘 값이다.
 */
export function SiteFooter() {
  return (
    <footer className={styles.footer}>
      <div className={styles.attribution}>
        <img className={styles.logo} src="/images/tmdb-logo.svg" alt="TMDB" width={154} height={20} />
        <p>이 서비스는 TMDB API를 사용하지만, TMDB의 공식 인증이나 승인을 받은 서비스는 아닙니다.</p>
        <p lang="en">This product uses the TMDB API but is not endorsed or certified by TMDB.</p>
      </div>
      <small className={styles.copyright}>© potatoCompletion</small>
    </footer>
  );
}
