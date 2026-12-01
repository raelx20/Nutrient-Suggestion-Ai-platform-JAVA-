/* ================================================================
 * Paginated response wrapper — mirrors Spring Boot Page<T> serialization.
 * ================================================================ */

export interface Page<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}
