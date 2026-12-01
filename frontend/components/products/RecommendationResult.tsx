"use client";

import { useEffect, useState } from "react";
import type { AssessmentDetailResponse, RecommendationResponse } from "@/types";
import { RecommendationCard } from "./RecommendationCard";
import { AlternativesList } from "./AlternativesList";
import { CounsellorCard } from "./CounsellorCard";
import { counsellorsApi } from "@/lib/api";
import type { CounsellorResponse } from "@/types";
import styles from "./RecommendationResult.module.css";

export interface RecommendationResultProps {
  data: AssessmentDetailResponse;
  onViewProduct?: (productId: string) => void;
  onContactCounsellor?: () => void;
}

/**
 * Renders the backend's recommendation result set:
 * counsellor guidance (when flagged, with the assigned counsellor's contact
 * information), the primary recommendation, and (on demand) alternatives.
 * Only consumer-safe fields are shown.
 */
export function RecommendationResult({
  data,
  onViewProduct,
  onContactCounsellor,
}: RecommendationResultProps) {
  const { healthProfile, recommendations } = data;
  const [showAlternatives, setShowAlternatives] = useState(false);
  const [assignedCounsellor, setAssignedCounsellor] =
    useState<CounsellorResponse | null>(null);
  const [counsellorLoading, setCounsellorLoading] = useState(false);

  // Fetch the assigned counsellor when the backend flags the consumer for
  // counsellor escalation (healthProfile.counsellorRecommended).
  useEffect(() => {
    if (!healthProfile?.counsellorRecommended || assignedCounsellor || counsellorLoading) {
      return;
    }
    setCounsellorLoading(true);
    counsellorsApi
      .assigned()
      .then((counsellor) => {
        setAssignedCounsellor(counsellor);
        setCounsellorLoading(false);
      })
      .catch(() => {
        // Escalation is a soft feature: a failure to load the assigned
        // counsellor must not block the recommendations themselves.
        setCounsellorLoading(false);
      });
  }, [healthProfile?.counsellorRecommended, assignedCounsellor, counsellorLoading]);

  const ranked = [...recommendations].sort((a, b) => a.rank - b.rank);
  const primary =
    ranked.find((r) => !r.excluded && r.safe) ??
    ranked.find((r) => !r.excluded);
  const alternatives: RecommendationResponse[] = ranked.filter(
    (r) => primary && r.id !== primary.id && !r.excluded
  );

  return (
    <div className={styles.stack}>
      {healthProfile?.counsellorRecommended && (
        <CounsellorCard
          counsellor={assignedCounsellor}
          onContact={onContactCounsellor}
        />
      )}

      {primary && (
        <RecommendationCard
          recommendation={primary}
          onViewProduct={onViewProduct}
          onShowAlternatives={
            alternatives.length > 0
              ? () => setShowAlternatives(true)
              : undefined
          }
        />
      )}

      {showAlternatives && (
        <AlternativesList
          alternatives={alternatives}
          onSelect={onViewProduct}
          onContactCounsellor={onContactCounsellor}
        />
      )}
    </div>
  );
}
