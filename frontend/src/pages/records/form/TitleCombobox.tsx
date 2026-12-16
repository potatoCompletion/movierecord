import { useEffect, useId, useState, type KeyboardEvent, type Ref } from 'react';
import { MediaTypeBadge } from '../../../components/MediaTypeBadge/MediaTypeBadge';
import { yearOf } from '../../../lib/format';
import { safeImageUrl } from '../../../lib/imageUrl';
import styles from './TitlePicker.module.css';
import { useTitleSearch, type TitleOption, type TitleSearch } from './useTitleSearch';

const STATUS_TEXT: Readonly<Record<Exclude<TitleSearch['status'], 'found'>, string>> = {
  idle: '',
  loading: '작품을 찾고 있어요',
  empty: '찾는 작품이 없어요. 적은 제목 그대로 저장할 수 있어요.',
  failed: '작품을 검색하지 못했어요. 적은 제목 그대로 저장할 수 있어요.',
};

interface TitleComboboxProps {
  value: string;
  labelledBy: string;
  describedBy: string | undefined;
  invalid: boolean;
  inputRef: Ref<HTMLInputElement>;
  onChange: (title: string) => void;
  onSelect: (option: TitleOption) => void;
}

/**
 * 제목 입력 겸 작품 검색(WAI-ARIA combobox, 목록 자동완성). 포커스는 입력란에 두고 활성 항목은 aria-activedescendant 로 알린다.
 * 적은 글은 그대로 제목이 되므로, 항목을 고르지 않아도 저장할 수 있다.
 */
export function TitleCombobox({ value, labelledBy, describedBy, invalid, inputRef, onChange, onSelect }: TitleComboboxProps) {
  const id = useId();
  const listId = `${id}-list`;
  const optionId = (index: number) => `${id}-option-${String(index)}`;
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const { status, options } = useTitleSearch(value, open);
  const active = options[activeIndex];
  const activeId = active ? optionId(activeIndex) : undefined;

  useEffect(() => {
    if (activeId !== undefined) document.getElementById(activeId)?.scrollIntoView({ block: 'nearest' });
  }, [activeId]);

  function setPopup(next: boolean) {
    setOpen(next);
    setActiveIndex(-1);
  }

  function moveActive(direction: 1 | -1) {
    if (options.length === 0) return;
    // 처음 위 화살표는 마지막 항목으로 간다.
    const from = activeIndex < 0 && direction < 0 ? 0 : activeIndex;
    setActiveIndex((from + direction + options.length) % options.length);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    // 한글 조합을 끝내는 Enter·화살표는 고르기가 아니다. Safari 는 조합이 끝난 뒤에 keydown 을 보내 isComposing 이 false 이므로
    // keyCode 229 도 본다(대신할 표준 속성이 없다).
    // eslint-disable-next-line @typescript-eslint/no-deprecated
    if (event.nativeEvent.isComposing || event.keyCode === 229) return;
    switch (event.key) {
      case 'ArrowDown':
      case 'ArrowUp':
        event.preventDefault();
        if (open) moveActive(event.key === 'ArrowDown' ? 1 : -1);
        else setPopup(true);
        break;
      case 'Enter':
        event.preventDefault();
        if (active) onSelect(active);
        else setPopup(false);
        break;
      case 'Escape':
        if (!open) return;
        event.preventDefault();
        setPopup(false);
        break;
    }
  }

  return (
    <div className={styles.combobox}>
      <input
        ref={inputRef}
        type="text"
        role="combobox"
        className={styles.input}
        name="title"
        data-field="title"
        value={value}
        placeholder="영화나 드라마 제목"
        autoComplete="off"
        spellCheck={false}
        aria-labelledby={labelledBy}
        aria-describedby={describedBy}
        aria-required="true"
        aria-invalid={invalid || undefined}
        aria-autocomplete="list"
        aria-expanded={status === 'found'}
        aria-controls={status === 'found' ? listId : undefined}
        aria-activedescendant={activeId}
        onChange={(event) => {
          onChange(event.target.value);
          setPopup(true);
        }}
        onKeyDown={handleKeyDown}
        onBlur={() => {
          setPopup(false);
        }}
      />
      <p role="status" className="visually-hidden">
        {status === 'found' ? `작품 ${String(options.length)}개를 찾았어요. 위아래 화살표로 고를 수 있어요.` : STATUS_TEXT[status]}
      </p>
      {status === 'found' && (
        <ul
          id={listId}
          role="listbox"
          className={styles.popup}
          aria-labelledby={labelledBy}
          // 목록을 누르거나 스크롤바를 끌어도 입력란의 포커스를 잃지 않게 한다.
          onMouseDown={(event) => {
            event.preventDefault();
          }}
        >
          {options.map((option, index) => (
            <li
              key={`${option.mediaType}-${String(option.id)}`}
              id={optionId(index)}
              role="option"
              className={styles.option}
              aria-selected={index === activeIndex}
              onMouseMove={() => {
                setActiveIndex(index);
              }}
              onClick={() => {
                onSelect(option);
              }}
            >
              <OptionPoster url={option.posterUrl} />
              <span className={styles.optionText}>
                <span className={styles.optionTitle}>{option.title}</span>{' '}
                <span className={styles.optionMeta}>
                  <MediaTypeBadge mediaType={option.mediaType} /> {yearOf(option.releaseDate)}
                </span>
              </span>
            </li>
          ))}
        </ul>
      )}
      {status !== 'found' && status !== 'idle' && (
        <p className={`${styles.popup ?? ''} ${styles.popupStatus ?? ''}`} aria-hidden="true">
          {STATUS_TEXT[status]}
        </p>
      )}
    </div>
  );
}

function OptionPoster({ url }: { url: string | null | undefined }) {
  const src = safeImageUrl(url);
  return <span className={styles.optionPoster}>{src && <img src={src} alt="" width={185} height={278} loading="lazy" />}</span>;
}
