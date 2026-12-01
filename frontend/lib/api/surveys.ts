/* ================================================================
 * Surveys API — typed wrappers for /api/v1/surveys (M11, D-12).
 *
 * Consumers list available surveys, view a survey with its questions,
 * and submit responses. Admin management of survey templates is
 * deferred to a later milestone.
 * ================================================================ */

import { api } from "./client";
import type { Page } from "@/types/page";
import type {
  SurveyResponseDTO,
  SurveySubmitRequest,
} from "@/types";

const BASE = "/api/v1/surveys";

export const surveysApi = {
  /** List active surveys available to the current user (paginated). */
  list(page = 0, size = 20): Promise<Page<SurveyResponseDTO>> {
    return api.get(`${BASE}/available?page=${page}&size=${size}`);
  },

  /** Get a single survey with its questions. */
  detail(id: string): Promise<SurveyResponseDTO> {
    return api.get(`${BASE}/${id}`);
  },

  /** Submit a response to a survey. One response per user per survey. */
  respond(id: string, data: SurveySubmitRequest): Promise<SurveyResponseDTO> {
    return api.post(`${BASE}/${id}/respond`, data);
  },
};
