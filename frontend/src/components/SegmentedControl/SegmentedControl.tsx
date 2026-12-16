import { useId, type ReactNode } from 'react';
import { FieldErrors } from '../FormField/FieldErrors';
import styles from './SegmentedControl.module.css';

interface SegmentedControlProps<T extends string> {
  legend: ReactNode;
  name: string;
  options: Readonly<Record<T, string>>;
  /** 고르지 않았으면 null */
  value: T | null;
  errors?: readonly string[] | undefined;
  onChange: (value: T) => void;
}

/**
 * 2~3개 중 하나 고르기(design-direction 3-2). 네이티브 라디오라 화살표 키와 읽는 방식은 브라우저를 따른다.
 * data-field 는 오류가 났을 때 포커스를 옮길 라디오(고른 것, 없으면 첫 번째)에 단다.
 */
export function SegmentedControl<T extends string>({ legend, name, options, value, errors, onChange }: SegmentedControlProps<T>) {
  const errorId = useId();
  const hasErrors = errors !== undefined && errors.length > 0;
  const choices = Object.entries<string>(options) as [T, string][];
  const focusTarget = value ?? choices[0]?.[0];

  return (
    <fieldset
      className={styles.group}
      role="radiogroup"
      aria-required="true"
      aria-invalid={hasErrors || undefined}
      aria-describedby={hasErrors ? errorId : undefined}
    >
      <legend className={styles.legend}>{legend}</legend>
      <div className={styles.track}>
        {choices.map(([choice, label]) => (
          <label key={choice} className={styles.segment}>
            <input
              type="radio"
              className="visually-hidden"
              name={name}
              value={choice}
              checked={value === choice}
              data-field={choice === focusTarget ? name : undefined}
              onChange={() => {
                onChange(choice);
              }}
            />
            <span className={styles.face}>{label}</span>
          </label>
        ))}
      </div>
      <FieldErrors id={errorId} errors={errors} />
    </fieldset>
  );
}
