import { StubTicket } from '../../../components/RecordStub/RecordStub';
import { posterUrlFromPath } from '../../../lib/imageUrl';
import { linkedContent, type RecordFormValues } from './formValues';
import styles from './RecordForm.module.css';

/**
 * 저장하면 목록에 놓일 티켓. 넓은 화면에서만 옆에 고정한다(좁은 화면에서는 입력란과 키보드를 가리므로 두지 않는다).
 * 입력란이 이미 값을 읽어 주므로 보조 기술에는 통째로 숨긴다.
 */
export function RecordPreview({ values }: { values: RecordFormValues }) {
  return (
    <aside className={styles.preview} aria-hidden="true">
      <StubTicket
        record={{
          ...values,
          title: values.title.trim() === '' ? '작품 제목' : values.title,
          thumbnailUrl: posterUrlFromPath(linkedContent(values)?.posterPath),
          emotions: [...values.emotions],
        }}
      />
      <p className={styles.previewNote}>저장하면 이런 티켓으로 남아요.</p>
    </aside>
  );
}
