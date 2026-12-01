/* ================================================================
 * Auth API — typed wrappers for /api/v1/auth endpoints.
 * ================================================================ */

import { api, setTokens, clearTokens } from "./client";
import type {
  LoginRequest,
  RegisterRequest,
  RegisterResponse,
  TokenResponse,
  UserResponse,
  VerifyEmailRequest,
} from "@/types";

const BASE = "/api/v1/auth";

export const authApi = {
  /** Register a new consumer account. */
  register(data: RegisterRequest): Promise<RegisterResponse> {
    return api.post(`${BASE}/register`, data, { skipAuth: true });
  },

  /** Verify email with token. */
  verifyEmail(data: VerifyEmailRequest): Promise<{ message: string }> {
    return api.post(`${BASE}/verify-email`, data, { skipAuth: true });
  },

  /**
   * Login. D-40: the backend also sets an httpOnly refresh cookie; we keep only
   * the short-lived access token in memory and ignore the body's refreshToken.
   */
  async login(data: LoginRequest): Promise<TokenResponse> {
    const res = await api.post<TokenResponse>(`${BASE}/login`, data, {
      skipAuth: true,
    });
    setTokens(res.accessToken);
    return res;
  },

  /**
   * Refresh the access token. D-40: no body is sent - the httpOnly cookie
   * carries the refresh token, so JavaScript never sees it.
   */
  async refresh(): Promise<TokenResponse> {
    const res = await api.post<TokenResponse>(`${BASE}/refresh`, undefined, {
      skipAuth: true,
    });
    setTokens(res.accessToken);
    return res;
  },

  /** Get current user profile. */
  me(): Promise<UserResponse> {
    return api.get(`${BASE}/me`);
  },

  /** Logout — blacklist tokens and clear the httpOnly cookie server-side. */
  async logout(): Promise<void> {
    try {
      await api.post(`${BASE}/logout`, undefined);
    } finally {
      clearTokens();
    }
  },
};
