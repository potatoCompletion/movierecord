import { useId, type ReactNode } from 'react';
import type { RecordEmotion } from '../../../api/generated/model';
import { FieldErrors } from '../../../components/FormField/FieldErrors';
import { EMOTION_LABELS } from '../../../lib/recordLabels';
import styles from './EmotionPicker.module.css';
import { EMOTION_ORDER, toggleEmotion } from './formValues';

interface EmotionPickerProps {
  legend: ReactNode;
  value: readonly RecordEmotion[];
  errors: readonly string[] | undefined;
  onChange: (value: RecordEmotion[]) => void;
}

/** 감정 여러 개 고르기. 색은 보조이고 이름과 체크 표시로 구분한다. "없음"은 다른 감정과 함께 고를 수 없다. */
export function EmotionPicker({ legend, value, errors, onChange }: EmotionPickerProps) {
  const id = useId();
  const errorId = `${id}-error`;
  const hintId = `${id}-hint`;
  const hasErrors = errors !== undefined && errors.length > 0;

  return (
    <fieldset
      className={styles.group}
      data-invalid={hasErrors || undefined}
      aria-describedby={hasErrors ? `${errorId} ${hintId}` : hintId}
    >
      <legend className={styles.legend}>{legend}</legend>
      <div className={styles.chips}>
        {EMOTION_ORDER.map((emotion, index) => (
          <label key={emotion} className={styles.chip} data-emotion={emotion}>
            <input
              type="checkbox"
              className="visually-hidden"
              name="emotions"
              value={emotion}
              checked={value.includes(emotion)}
              data-field={index === 0 ? 'emotions' : undefined}
              aria-invalid={hasErrors || undefined}
              onChange={() => {
                onChange(toggleEmotion(value, emotion));
              }}
            />
            <span className={styles.face}>
              <svg className={styles.check} viewBox="0 0 16 16" aria-hidden="true">
                <path d="M3 8.5l3.2 3.2L13 5" />
              </svg>
              {EMOTION_LABELS[emotion]}
            </span>
          </label>
        ))}
      </div>
      <FieldErrors id={errorId} errors={errors} />
      <p id={hintId} className={styles.hint}>
        여러 개 고를 수 있어요. ‘없음’은 혼자만 고를 수 있어요.
      </p>
    </fieldset>
  );
}
