import { useState } from "react";
import styles from "./AssessmentInputs.module.css";

export interface CheckboxGroupProps {
  id: string;
  label: string;
  value: string[];
  options: string[];
  required?: boolean;
  onChange: (value: string[]) => void;
}

const OTHER = "other";
const OTHER_PREFIX = "other:";

/** Checkbox group for multi-select questions. When the options include
 * "other", a free-text field appears so the user can specify their own
 * answer; the typed text is stored alongside as "other:<text>". */
export function CheckboxGroup({
  id,
  label,
  value,
  options,
  required,
  onChange,
}: CheckboxGroupProps) {
  const hasOther = options.some((o) => o.toLowerCase() === OTHER);
  const [otherDraft, setOtherDraft] = useState(() => {
    const entry = value.find((v) => v.startsWith(OTHER_PREFIX));
    return entry ? entry.slice(OTHER_PREFIX.length) : "";
  });

  const otherChecked =
    value.some((v) => v.toLowerCase() === OTHER) ||
    value.some((v) => v.startsWith(OTHER_PREFIX));

  const toggle = (option: string) => {
    if (option.toLowerCase() === OTHER) {
      if (otherChecked) {
        setOtherDraft("");
        onChange(
          value.filter((v) => v.toLowerCase() !== OTHER && !v.startsWith(OTHER_PREFIX))
        );
      } else {
        onChange([...value, OTHER]);
      }
      return;
    }
    if (value.includes(option)) {
      onChange(value.filter((v) => v !== option));
    } else {
      onChange([...value, option]);
    }
  };

  const setOtherText = (text: string) => {
    setOtherDraft(text);
    const rest = value.filter((v) => !v.startsWith(OTHER_PREFIX));
    if (text.trim() === "") {
      onChange(rest);
    } else {
      onChange([...rest, `${OTHER_PREFIX}${text.trim()}`]);
    }
  };

  return (
    <div className={styles.field} role="group" aria-label={label}>
      <span className={styles.label}>
        {label}
        {required && <span className={styles.required} aria-hidden="true">*</span>}
      </span>
      <div className={styles.optionList}>
        {options.map((option) => (
          <label key={option} className={styles.option}>
            <input
              type="checkbox"
              name={id}
              checked={
                option.toLowerCase() === OTHER
                  ? otherChecked
                  : value.includes(option)
              }
              required={required && value.length === 0}
              onChange={() => toggle(option)}
            />
            <span className={styles.optionLabel}>{option}</span>
          </label>
        ))}
      </div>
      {hasOther && otherChecked && (
        <input
          id={`${id}-other`}
          className={styles.input}
          type="text"
          placeholder="Please specify…"
          aria-label="Please specify"
          value={otherDraft}
          onChange={(e) => setOtherText(e.target.value)}
        />
      )}
    </div>
  );
}
