import styles from './SiteFooter.module.css';

/**
 * 사이트 공통 푸터. 로고·문구·순서는 서버 렌더링 시절의 공통 푸터를 이어받았다.
 * 로고는 헤더 로고처럼 frontend/public/images/ 의 파일을 쓴다(nginx 가 /images/ 로 서빙). width/height 는 원본 비율(273.42 × 35.52)에 맞춘 값이다.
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
