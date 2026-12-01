import styles from "./CounsellorCard.module.css";
import type { CounsellorResponse } from "@/types";

export interface CounsellorCardProps {
  /** Backend-provided counsellor contact information. When absent the card
   *  renders the generic fallback copy. */
  counsellor?: CounsellorResponse | null;
  onContact?: () => void;
}

/**
 * Counsellor panel — shown when the backend reports
 * {@code healthProfile.counsellorRecommended = true}.
 * Renders backend-provided contact information (name, email, specialty,
 * qualification, phone) where available; falls back to generic copy otherwise.
 */
export function CounsellorCard({
  counsellor,
  onContact,
}: CounsellorCardProps) {
  return (
    <div className={styles.card} role="note">
      <div className={styles.icon} aria-hidden="true">
        <svg
          width="22"
          height="22"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="2"
          strokeLinecap="round"
          strokeLinejoin="round"
        >
          <circle cx="12" cy="8" r="4" />
          <path d="M20 21a8 8 0 1 0-16 0" />
        </svg>
      </div>
      <h4 className={styles.title}>
        {counsellor?.name ? `Talk to ${counsellor.name}` : "Talk to a nutrition counsellor"}
      </h4>
      {counsellor?.specialty && (
        <p className={styles.specialty}>{counsellor.specialty}</p>
      )}
      <p className={styles.body}>
        It may be better to speak with a nutrition counsellor before selecting a
        product. They can help you understand your results and choose what is right
        for you.
      </p>
      <div className={styles.contactInfo}>
        {counsellor?.email && (
          <span className={styles.contactItem}>
            <span className={styles.label}>Email</span>{counsellor.email}
          </span>
        )}
        {counsellor?.phone && (
          <span className={styles.contactItem}>
            <span className={styles.label}>Phone</span>{counsellor.phone}
          </span>
        )}
        {counsellor?.qualification && (
          <span className={styles.contactItem}>
            <span className={styles.label}>Qualification</span>{counsellor.qualification}
          </span>
        )}
      </div>
      {onContact && (
        <button type="button" className={styles.contact} onClick={onContact}>
          Contact a Counsellor
        </button>
      )}
    </div>
  );
}
