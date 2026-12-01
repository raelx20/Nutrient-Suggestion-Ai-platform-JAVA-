/* ================================================================
 * Base API client — centralized fetch wrapper with auth handling,
 * error parsing, token refresh, request timeouts, and cancellation.
 *
 * All API calls go through this module. Components never call
 * fetch() directly.
 * ================================================================ */

import type { ErrorResponse } from "@/types/error";
import { errorCode, errorDetails, errorMessage, errorStatus } from "@/types/error";

/** Thrown when the API returns an error response. */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details: ErrorResponse["errors"];

  constructor(status: number, body: unknown) {
    // RFC 9457 Problem Details body
    super(errorMessage(body));
    this.name = "ApiError";
    this.status = errorStatus(body) || status;
    this.code = errorCode(body);
    this.details = errorDetails(body);
  }
}

/* -------------------------------------------------------------- */
/* Token management (D-40).
 *
 * The REFRESH token is never held in JavaScript. It lives only in an
 * httpOnly cookie set by the backend, which the browser attaches to
 * /api/v1/auth/* automatically (same-origin via the Next.js rewrite).
 * The ACCESS token is kept in a module-level variable (memory only) -
 * it is short-lived and must be readable to build the Authorization
 * header. Nothing is written to sessionStorage or localStorage, so an
 * XSS payload cannot persist a session.
 * -------------------------------------------------------------- */

let accessToken: string | null = null;
let refreshPromise: Promise<void> | null = null;

/** No-op kept for call-site compatibility: tokens are no longer persisted. */
export function hydrateTokens(): void {
  /* intentionally empty - see D-40 note above */
}

export function setTokens(access: string): void {
  accessToken = access;
}

export function getAccessToken(): string | null {
  return accessToken;
}

export function clearTokens(): void {
  accessToken = null;
}

/* -------------------------------------------------------------- */
/* Request timeout and cancellation (D-26).
 *
 * Every fetch call gets an AbortController. A default timeout of 30s
 * aborts hung requests so the UI never blocks indefinitely.
 * Components can pass their own signal to coordinate cancellation
 * (e.g. unmounting a page cancels in-flight requests).
 * -------------------------------------------------------------- */

const DEFAULT_TIMEOUT_MS = 30000;

/** Set of in-flight abort controllers, keyed by request URL, so callers
 *  can cancel specific requests if needed. */
const activeControllers = new Map<string, AbortController>();

/** P4: in-flight GET promises, keyed by URL, for request deduplication.
 *  If a GET to the same URL is already in flight, return the same promise
 *  instead of issuing a duplicate request. */
const pendingRequests = new Map<string, Promise<unknown>>();

/** P4: short-lived response cache for GET requests.
 *  Keyed by URL, value is { data, expiresAt }. Entries expire after
 *  CACHE_TTL_MS. Avoids redundant fetches of the same data (e.g. product
 *  list re-rendered across components). */
const responseCache = new Map<string, { data: unknown; expiresAt: number }>();

/** P4: default cache TTL for GET responses (30s). Safe for read-heavy
 *  data that changes infrequently (product catalog, health checks). */
const CACHE_TTL_MS = 30_000;

/** Register an abort controller for a URL. */
function registerController(url: string, controller: AbortController): void {
  activeControllers.set(url, controller);
  controller.signal.addEventListener("abort", () => {
    activeControllers.delete(url);
  });
}

/** P4: deduplicate and cache a GET request. */
function dedupeAndCacheGet<T>(url: string, fetchFn: () => Promise<T>): Promise<T> {
  const now = Date.now();

  // 1. Return cached response if still fresh.
  const cached = responseCache.get(url);
  if (cached && cached.expiresAt > now) {
    return Promise.resolve(cached.data as T);
  }

  // 2. Return in-flight request if one exists (deduplication).
  const inFlight = pendingRequests.get(url);
  if (inFlight) {
    return inFlight as Promise<T>;
  }

  // 3. Issue the request. Register in pendingRequests BEFORE awaiting so
  //    concurrent callers for the same URL get deduplicated.
  const promise = (async () => {
    try {
      return await fetchFn();
    } finally {
      pendingRequests.delete(url);
    }
  })();
  pendingRequests.set(url, promise as Promise<unknown>);

  // Cache the result once it settles.
  promise.then(
    (data) => {
      responseCache.set(url, { data, expiresAt: now + CACHE_TTL_MS });
    },
    () => {
      // On error, don't cache; remove from pending so a retry can be issued.
      pendingRequests.delete(url);
      responseCache.delete(url);
    },
  );

  return promise as Promise<T>;
}

/** Abort all in-flight requests for a given URL. */
export function abortRequestsFor(url: string): void {
  const controller = activeControllers.get(url);
  if (controller) controller.abort();
}

/** Abort all in-flight requests. */
export function abortAllRequests(): void {
  for (const controller of activeControllers.values()) controller.abort();
  activeControllers.clear();
}

/* -------------------------------------------------------------- */
/* Core fetch wrapper                                              */
/* -------------------------------------------------------------- */

interface RequestOptions extends Omit<RequestInit, "body"> {
  body?: unknown;
  /** Skip Authorization header (for auth endpoints). */
  skipAuth?: boolean;
  /** Request timeout in milliseconds (default 30000). Set 0 to disable. */
  timeout?: number;
  /** AbortSignal for external cancellation (e.g. unmount). */
  signal?: AbortSignal;
}

async function tryRefreshToken(): Promise<boolean> {
  try {
    /* D-40: no body - the httpOnly refresh cookie rides along. */
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 10000);
    const res = await fetch("/api/v1/auth/refresh", {
      method: "POST",
      credentials: "include",
      headers: { "Content-Type": "application/json" },
      signal: controller.signal,
    });
    clearTimeout(timeoutId);

    if (!res.ok) {
      clearTokens();
      return false;
    }

    const data = await res.json();
    setTokens(data.accessToken);
    return true;
  } catch {
    clearTokens();
    return false;
  }
}

/**
 * Centralized API request function.
 * - Injects Authorization header when a token is available.
 * - Parses the standardized error response format.
 * - Attempts a single token refresh on 401.
 * - Enforces a request timeout (D-26) and supports AbortSignal cancellation.
 */
export async function apiRequest<T>(
  url: string,
  options: RequestOptions = {}
): Promise<T> {
  const { body, skipAuth, timeout = DEFAULT_TIMEOUT_MS, signal, ...init } = options;

  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    "X-Requested-With": "XMLHttpRequest",
    ...(init.headers as Record<string, string>),
  };

  if (!skipAuth && accessToken) {
    headers["Authorization"] = `Bearer ${accessToken}`;
  }

  /* Combine external signal with our timeout controller. */
  const timeoutController = new AbortController();
  let timeoutId: ReturnType<typeof setTimeout> | null = null;

  if (timeout > 0) {
    timeoutId = setTimeout(() => timeoutController.abort(), timeout);
  }

  const combinedSignal = AbortSignal.any([
    ...(signal ? [signal] : []),
    timeoutController.signal,
  ]);

  registerController(url, timeoutController);

  try {
    /* P4: deduplicate and cache pure GET reads (no body, no external signal). */
    const isGetRequest = init.method === "GET" && !body && !signal;

    const doFetch = async (): Promise<Response> => {
      let res = await fetch(url, {
        ...init,
        headers,
        signal: combinedSignal,
        body: body !== undefined ? JSON.stringify(body) : undefined,
      });

      /* Retry once with a refreshed token on 401. D-40: worth attempting even with
       * no in-memory access token - the httpOnly cookie alone can restore a session
       * (e.g. page reload, where memory was wiped). */
      if (res.status === 401 && !skipAuth) {
        /* Deduplicate concurrent refresh attempts. */
        if (!refreshPromise) {
          refreshPromise = tryRefreshToken().then((ok) => {
            refreshPromise = null;
            if (!ok) throw new ApiError(401, {
              type: "https://api.vitaledge.local/probs/authentication_error",
              title: "Authentication error",
              status: 401,
              detail: "Session expired. Please sign in again.",
              instance: url,
              errors: [],
            });
          });
        }

        await refreshPromise;

        /* Retry the original request with the new token. */
        if (accessToken) {
          headers["Authorization"] = `Bearer ${accessToken}`;
          res = await fetch(url, {
            ...init,
            headers,
            signal: combinedSignal,
            body: body !== undefined ? JSON.stringify(body) : undefined,
          });
        }
      }

      return res;
    };

    const res: Response = isGetRequest
      ? await dedupeAndCacheGet(url, doFetch)
      : await doFetch();

    /* Parse response */
    if (!res.ok) {
      let errorBody: unknown;
      try {
        errorBody = await res.json();
      } catch {
        errorBody = {
          type: "https://api.vitaledge.local/probs/network_error",
          title: "Network error",
          status: res.status,
          detail: "An unexpected error occurred. Please try again.",
          instance: url,
          errors: [],
        };
      }
      throw new ApiError(res.status, errorBody);
    }

    /* Handle 204 No Content */
    if (res.status === 204) {
      return undefined as T;
    }

    return res.json() as Promise<T>;
  } catch (err) {
    /* AbortError means the request was cancelled or timed out. */
    if (err instanceof DOMException && err.name === "AbortError") {
      if (timeoutController.signal.aborted) {
        throw new ApiError(0, {
          type: "https://api.vitaledge.local/probs/request_timeout",
          title: "Request timeout",
          status: 0,
          detail: `Request timed out after ${timeout}ms`,
          instance: url,
          errors: [],
        });
      }
      throw new ApiError(0, {
        type: "https://api.vitaledge.local/probs/request_cancelled",
        title: "Request cancelled",
        status: 0,
        detail: "Request was cancelled.",
        instance: url,
        errors: [],
      });
    }
    throw err;
  } finally {
    if (timeoutId) clearTimeout(timeoutId);
    activeControllers.delete(url);
  }
}

/* -------------------------------------------------------------- */
/* Convenience methods                                             */
/* -------------------------------------------------------------- */

export const api = {
  get<T>(url: string, options?: RequestOptions): Promise<T> {
    return apiRequest<T>(url, { ...options, method: "GET" });
  },
  post<T>(url: string, body?: unknown, options?: RequestOptions): Promise<T> {
    return apiRequest<T>(url, { ...options, method: "POST", body });
  },
  put<T>(url: string, body?: unknown, options?: RequestOptions): Promise<T> {
    return apiRequest<T>(url, { ...options, method: "PUT", body });
  },
  delete<T>(url: string, options?: RequestOptions): Promise<T> {
    return apiRequest<T>(url, { ...options, method: "DELETE" });
  },
};
