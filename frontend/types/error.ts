/* ================================================================
 * Error DTOs — mirrors RFC 9457 Problem Details.
 * ================================================================ */

export interface ErrorDetail {
  field: string;
  message: string;
  code: string;
}

export interface ErrorResponse {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance: string;
  errors: ErrorDetail[];
}

/** Extracts a machine-readable error code from an RFC 9457 response. The code is
 *  the last path segment of the {@code type} URI (e.g.
 *  {@code https://api.vitaledge.local/probs/not_found} → {@code not_found}). */
export function errorCode(body: unknown): string {
  const r = body as Partial<ErrorResponse> | null;
  if (r?.type) {
    const parts = r.type.split("/");
    return parts[parts.length - 1] || "unknown_error";
  }
  return r?.title?.toLowerCase().replace(/\s+/g, "_") || "unknown_error";
}

/** Extracts a human-readable message from an RFC 9457 response. */
export function errorMessage(body: unknown): string {
  const r = body as Partial<ErrorResponse> | null;
  if (r?.detail) return r.detail;
  return r?.title || "An unexpected error occurred.";
}

/** Extracts structured validation details from an RFC 9457 response. */
export function errorDetails(body: unknown): ErrorDetail[] {
  const r = body as Partial<ErrorResponse> | null;
  if (r?.errors?.length) return r.errors;
  return [];
}

/** Extracts the HTTP status from an RFC 9457 response. */
export function errorStatus(body: unknown): number {
  const r = body as Partial<ErrorResponse> | null;
  if (r?.status) return r.status;
  return 0;
}
