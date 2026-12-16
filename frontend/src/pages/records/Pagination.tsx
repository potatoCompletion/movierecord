import { Link } from 'react-router';
import { pageItems } from './listState';
import styles from './Pagination.module.css';

interface PaginationProps {
  /** 현재 페이지(0부터) */
  page: number;
  totalPages: number;
  hrefFor: (page: number) => string;
}

/** 번호·이전·다음 링크. 주소가 있는 링크라 새 탭으로 열거나 공유할 수 있다. 화면의 번호는 1부터다. */
export function Pagination({ page, totalPages, hrefFor }: PaginationProps) {
  if (totalPages <= 1) return null;
  return (
    <nav className={styles.pagination} aria-label="페이지">
      {page > 0 && (
        <Link className={styles.step} to={hrefFor(page - 1)} rel="prev">
          이전
        </Link>
      )}
      <ol className={styles.numbers}>
        {pageItems(page, totalPages).map((item, index) => (
          <li key={item === 'gap' ? `gap-${String(index)}` : item}>
            {item === 'gap' ? (
              <span className={styles.gap} aria-hidden="true">
                …
              </span>
            ) : (
              <Link
                className={styles.number}
                to={hrefFor(item)}
                aria-label={`${String(item + 1)}페이지`}
                aria-current={item === page ? 'page' : undefined}
              >
                {item + 1}
              </Link>
            )}
          </li>
        ))}
      </ol>
      {page < totalPages - 1 && (
        <Link className={styles.step} to={hrefFor(page + 1)} rel="next">
          다음
        </Link>
      )}
    </nav>
  );
}
