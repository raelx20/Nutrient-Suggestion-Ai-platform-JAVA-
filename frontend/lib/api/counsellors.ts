/* ================================================================
 * Counsellors API — typed wrappers for /api/v1/counsellors (M9, D-23).
 *
 * Public listing/detail let a consumer see available nutrition counsellors;
 * {@code /assigned} returns the counsellor assigned to the current user and is the
 * frontend half of the {@code counsellorRecommended} escalation flag. Admin
 * create/update/deactivate live under {@code /api/v1/admin/counsellors}.
 * ================================================================ */

import { api } from "./client";
import type { Page } from "@/types/page";
import type { CounsellorRequest, CounsellorResponse } from "@/types";

const PUBLIC = "/api/v1/counsellors";
const ADMIN = "/api/v1/admin/counsellors";

export const counsellorsApi = {
  /** List all active counsellors (paginated). */
  list(page = 0, size = 20): Promise<Page<CounsellorResponse>> {
    return api.get(`${PUBLIC}?page=${page}&size=${size}`);
  },

  /** Get a single counsellor detail. */
  detail(id: string): Promise<CounsellorResponse> {
    return api.get(`${PUBLIC}/${id}`);
  },

  /** The counsellor assigned to the current consumer, if any. */
  assigned(): Promise<CounsellorResponse> {
    return api.get(`${PUBLIC}/assigned`);
  },

  /** Create a counsellor (admin only). */
  create(data: CounsellorRequest): Promise<CounsellorResponse> {
    return api.post(ADMIN, data);
  },

  /** Update a counsellor (admin only). */
  update(id: string, data: CounsellorRequest): Promise<CounsellorResponse> {
    return api.put(`${ADMIN}/${id}`, data);
  },

  /** Soft-deactivate a counsellor (admin only). */
  deactivate(id: string): Promise<void> {
    return api.delete(`${ADMIN}/${id}`);
  },
};
