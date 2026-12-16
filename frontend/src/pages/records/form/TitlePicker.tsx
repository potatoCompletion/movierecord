import { useId, useRef, useState } from 'react';
import { Button } from '../../../components/Button/Button';
import { FieldErrors } from '../../../components/FormField/FieldErrors';
import { MediaTypeBadge } from '../../../components/MediaTypeBadge/MediaTypeBadge';
import { posterUrlFromPath } from '../../../lib/imageUrl';
import { useFocusAfterRender } from '../../../lib/useFocusAfterRender';
import { linkedContent, TITLE_MAX, type RecordFormValues, type SelectedContent } from './formValues';
import { TitleCombobox } from './TitleCombobox';
import styles from './TitlePicker.module.css';
import type { TitleOption } from './useTitleSearch';

type TitleValues = Pick<RecordFormValues, 'title' | 'content'>;

interface TitlePickerProps {
  value: TitleValues;
  labelledBy: string;
  errors: readonly string[] | undefined;
  onChange: (value: TitleValues) => void;
}

/**
 * 작품 고르기. 고른 작품은 포스터와 함께 보이고, "다른 작품 고르기"를 누르면 제목을 고치거나 다시 검색한다.
 * 제목이 고른 작품과 달라지면 연결이 풀린다는 것을 바로 알리고, 되돌릴 수 있게 한다.
 */
export function TitlePicker({ value, labelledBy, errors, onChange }: TitlePickerProps) {
  const id = useId();
  const errorId = `${id}-error`;
  const hintId = `${id}-hint`;
  const titleId = `${id}-title`;
  const [editing, setEditing] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  const changeRef = useRef<HTMLButtonElement>(null);
  const focusAfterRender = useFocusAfterRender();
  const { content } = value;
  const linked = linkedContent(value);
  const hasErrors = errors !== undefined && errors.length > 0;

  function showSelected(next: TitleValues) {
    onChange(next);
    setEditing(false);
    focusAfterRender(() => changeRef.current);
  }

  function selectOption({ id: tmdbId, mediaType, posterPath, title }: TitleOption) {
    const name = title.slice(0, TITLE_MAX);
    showSelected({ title: name, content: { tmdbId, mediaType, posterPath: posterPath ?? null, title: name } });
  }

  if (linked && !editing) {
    return (
      <div className={styles.root}>
        <div className={styles.selected} data-invalid={hasErrors || undefined}>
          <SelectedPoster content={linked} />
          <div className={styles.selectedText}>
            <p id={titleId} className={styles.selectedTitle}>
              {linked.title}
            </p>
            <MediaTypeBadge mediaType={linked.mediaType} />
          </div>
          <Button
            ref={changeRef}
            data-field="title"
            aria-describedby={hasErrors ? `${titleId} ${errorId}` : titleId}
            onClick={() => {
              setEditing(true);
              focusAfterRender(() => {
                inputRef.current?.select();
                return inputRef.current;
              });
            }}
          >
            다른 작품 고르기
          </Button>
        </div>
        <FieldErrors id={errorId} errors={errors} />
      </div>
    );
  }

  return (
    <div className={styles.root}>
      <TitleCombobox
        value={value.title}
        labelledBy={labelledBy}
        describedBy={hasErrors ? `${errorId} ${hintId}` : hintId}
        invalid={hasErrors}
        inputRef={inputRef}
        onChange={(title) => {
          onChange({ title, content });
        }}
        onSelect={selectOption}
      />
      <FieldErrors id={errorId} errors={errors} />
      {content ? (
        <div className={styles.previous}>
          <p id={hintId} className={styles.hint}>
            {linked
              ? `지금은 「${content.title}」에 연결되어 있어요. 제목을 바꾸면 연결이 풀려요.`
              : `「${content.title}」 연결을 풀었어요. 목록에서 고르지 않으면 제목만 저장돼요.`}
          </p>
          <Button
            onClick={() => {
              showSelected({ title: content.title, content });
            }}
          >
            {linked ? '그대로 두기' : '되돌리기'}
          </Button>
        </div>
      ) : (
        <p id={hintId} className={styles.hint}>
          목록에서 고르면 포스터가 함께 저장돼요. 찾는 작품이 없으면 제목만 적어도 돼요.
        </p>
      )}
    </div>
  );
}

function SelectedPoster({ content }: { content: SelectedContent }) {
  const src = posterUrlFromPath(content.posterPath);
  return (
    <span className={styles.selectedPoster}>
      {src && <img src={src} alt="" width={342} height={513} decoding="async" />}
    </span>
  );
}
