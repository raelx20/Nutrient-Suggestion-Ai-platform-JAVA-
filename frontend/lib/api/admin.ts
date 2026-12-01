/* ================================================================
 * Admin API — typed contracts for admin-only endpoints.
 *
 * The type contracts below define the expected shape of future admin
 * endpoints. The corresponding API functions are NOT implemented yet
 * because the backend endpoints do not exist (D-22). Do not call these
 * functions until the backend implements the endpoints.
 * ================================================================ */

/* -------------------------------------------------------------- */
/* Type contracts for future admin endpoints                       */
/* -------------------------------------------------------------- */

export interface AdminDashboardMetrics {
  totalUsers: number;
  activeUsers: number;
  completedAssessments: number;
  totalRecommendations: number;
  productSelections: number;
  counsellorReferrals: number;
  totalSales: number;
  conversionRate: number;
}

export interface AdminUserListParams {
  q?: string;
  page?: number;
  size?: number;
  status?: string;
  role?: string;
}

export interface AdminUserSummary {
  id: string;
  email: string;
  fullName: string | null;
  status: string;
  verified: boolean;
  active: boolean;
  roles: string[];
  createdAt: string;
  lastLoginAt: string | null;
}

export interface AdminPaginatedResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/* -------------------------------------------------------------- */
/* Admin API functions                                              */
/* -------------------------------------------------------------- */

/*
 * NOTE: No API functions are exported yet. The following backend
 * endpoints do not exist (D-22), so calling them would fire doomed
 * requests on every admin page:
 *   - GET /api/v1/admin/dashboard/metrics
 *   - GET /api/v1/admin/users
 *   - GET /api/v1/admin/users/{id}
 *   - GET /api/v1/admin/search
 *
 * Add functions here as the backend implements each endpoint.
 */

export const adminApi = {
  /* No functions yet - endpoints not implemented on backend (D-22). */
};
