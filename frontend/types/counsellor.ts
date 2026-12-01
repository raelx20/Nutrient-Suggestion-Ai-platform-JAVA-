/* ================================================================
 * Counsellor DTOs — mirrors Spring Boot com.vitaledge.web.dto.counsellor records (M9, D-23).
 * ================================================================ */

/** A nutrition counsellor returned by the backend, with contact information
 *  for the counsellor escalation card. */
export interface CounsellorResponse {
  id: string;
  userId: string | null;
  name: string | null;
  email: string | null;
  specialty: string | null;
  qualification: string | null;
  phone: string | null;
  active: boolean;
}

/** Request body for creating/updating a counsellor (admin only). */
export interface CounsellorRequest {
  userId: string;
  specialty: string;
  qualification?: string;
  phone?: string;
  active?: boolean;
}

/** ================================================================
 * Survey DTOs — mirrors Spring Boot com.vitaledge.web.dto.survey records (M11, D-12).
 * ================================================================ */

/** A single question within a survey. */
export interface SurveyQuestionResponse {
  id: string;
  questionText: string;
  questionType: string;
  options: string[] | null;
  required: boolean;
  questionOrder: number;
}

/** A survey with its questions, returned by the backend. */
export interface SurveyResponseDTO {
  id: string;
  title: string;
  description: string | null;
  questions: SurveyQuestionResponse[];
}

/** Request body for submitting a survey response. */
export interface SurveySubmitRequest {
  answers: Array<{ questionId: string; value: unknown }>;
}
