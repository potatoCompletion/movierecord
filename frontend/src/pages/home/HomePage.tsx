import { RecentRecordsSection, TopRatingsSection } from './CommunitySections';
import { BoxOfficeSection, NowPlayingSection, UpcomingSection } from './MovieRails';
import { SpotlightHero } from './SpotlightHero';
import styles from './HomePage.module.css';

/**
 * 홈(`/`). 서버 렌더링 홈과 같은 여섯 섹션을 같은 순서로 둔다. 섹션마다 API 를 따로 불러(GET /api/home/*)
 * 하나가 느리거나 비어도 나머지는 그대로 그린다.
 */
export function HomePage() {
  return (
    <div className={styles.page}>
      <title>무라벨</title>
      <h1 className="visually-hidden">무라벨 홈</h1>
      <SpotlightHero />
      <div className={styles.sections}>
        <BoxOfficeSection />
        <NowPlayingSection />
        <UpcomingSection />
        {/* 넓은 화면에서는 나란히 둔다(순위 목록은 좁고 감상평은 넓다). */}
        <div className={styles.community}>
          <TopRatingsSection />
          <RecentRecordsSection />
        </div>
      </div>
    </div>
  );
}
