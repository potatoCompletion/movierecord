import type { MyStats } from '../../api/generated/model';
import { isApiError } from '../../api/http';
import { RequireUser } from '../../auth/RequireUser';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { NEW_RECORD_HREF } from '../../lib/contentLinks';
import { formatCount, formatRating } from '../../lib/format';
import { EmptyRecords } from '../records/RecordList';
import { EmotionSpectrum } from './EmotionSpectrum';
import { MonthlyChart } from './MonthlyChart';
import { useMyStats } from './myStatsQuery';
import styles from './StatsPage.module.css';
import { TasteMatch } from './TasteMatch';

/** 마이페이지의 첫 화면, 내 감상 통계(`/my-page`). */
export function StatsPage() {
  return <RequireUser pending={<StatsSkeleton />}>{(user) => <Stats userId={user.id} />}</RequireUser>;
}

function Stats({ userId }: { userId: number }) {
  const query = useMyStats(userId);
  if (query.isError) {
    return (
      <StatsLoadError
        error={query.error}
        retrying={query.isFetching}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }
  if (query.isPending) return <StatsSkeleton />;
  return (
    <>
      <title>내 통계 — 무라벨</title>
      {/* 눈에 보이는 제목은 아래 문장이 맡는다. */}
      <h1 className="visually-hidden">내 통계</h1>
      {query.data.totalCount === 0 ? (
        <EmptyRecords title="아직 기록된 감상평이 없어요">
          <ButtonRouterLink variant="primary" to={NEW_RECORD_HREF}>
            첫 감상평 등록하기
          </ButtonRouterLink>
        </EmptyRecords>
      ) : (
        <StatsBody stats={query.data} />
      )}
    </>
  );
}

function StatsBody({ stats }: { stats: MyStats }) {
  return (
    <>
      <StatHeadline yearlyCount={stats.yearlyCount} />
      <dl className={styles.facts}>
        <Fact term="전체" value={formatCount(stats.totalCount)} unit="편" />
        <Fact term="올해" value={formatCount(stats.yearlyCount)} unit="편" />
        <Fact term="이번 달" value={formatCount(stats.monthlyCount)} unit="편" />
        {stats.averageRating !== null && <Fact term="평균 별점" value={formatRating(stats.averageRating)} unit="점" />}
      </dl>
      <MonthlyChart counts={stats.monthlyCounts} />
      <div className={styles.pair}>
        <EmotionSpectrum distribution={stats.emotionDistribution} />
        {stats.tasteMatchRate !== null && <TasteMatch rate={stats.tasteMatchRate} totalCount={stats.totalCount} />}
      </div>
    </>
  );
}

/** 화면의 머리. 숫자만 명조 큰 글자다(design-direction 4-3). */
function StatHeadline({ yearlyCount }: { yearlyCount: number }) {
  return (
    <p className={styles.headline}>
      {yearlyCount === 0 ? (
        '올해는 아직 기록한 작품이 없어요'
      ) : (
        <>
          올해 <span className={styles.headlineNumber}>{formatCount(yearlyCount)}</span>편을 기록했어요
        </>
      )}
    </p>
  );
}

function Fact({ term, value, unit }: { term: string; value: string; unit: string }) {
  return (
    <div className={styles.fact}>
      <dt>{term}</dt>
      <dd>
        {value}
        <span className={styles.unit}>{unit}</span>
      </dd>
    </div>
  );
}

function StatsLoadError({ error, retrying, onRetry }: { error: unknown; retrying: boolean; onRetry: () => void }) {
  return (
    <>
      <title>통계를 불러오지 못했어요 — 무라벨</title>
      <ErrorState
        title="통계를 불러오지 못했어요"
        description={
          isApiError(error) && error.status === 0
            ? '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.'
            : '일시적인 오류예요. 잠시 뒤에 다시 시도해 주세요.'
        }
        actions={
          <Button variant="primary" loading={retrying} onClick={onRetry}>
            다시 시도
          </Button>
        }
      />
    </>
  );
}

function StatsSkeleton() {
  return (
    <div aria-busy="true">
      <title>불러오는 중 — 무라벨</title>
      <p role="status" className="visually-hidden">
        통계를 불러오는 중이에요
      </p>
      <Skeleton className={styles.headlineSkeleton} />
      <Skeleton className={styles.factsSkeleton} />
      <Skeleton className={styles.chartSkeleton} />
    </div>
  );
}
