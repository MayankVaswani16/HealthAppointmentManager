import axios, { AxiosError, type AxiosInstance } from "axios";

/**
 * The single HTTP client.
 *
 * Two things it owns that the rest of the app therefore never thinks about:
 *
 *  1. Attaching the access token to every request.
 *  2. Transparently refreshing it on a 401 and replaying the failed request,
 *     so a 15-minute token expiry is invisible rather than an abrupt logout
 *     halfway through filling in a symptom form.
 */

const ACCESS_KEY = "clinic.accessToken";
const REFRESH_KEY = "clinic.refreshToken";
const USER_KEY = "clinic.user";

export type Role = "PATIENT" | "DOCTOR" | "ADMIN";

export interface UserSummary {
  id: string;
  email: string;
  fullName: string | null;
  role: Role;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  accessTokenExpiresAt: string;
  user: UserSummary;
}

/** Mirrors the ApiError record the backend returns for every failure. */
export interface ApiError {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path: string;
  details?: { field: string; message: string }[];
}

export const tokens = {
  access: () => localStorage.getItem(ACCESS_KEY),
  refresh: () => localStorage.getItem(REFRESH_KEY),
  user: (): UserSummary | null => {
    const raw = localStorage.getItem(USER_KEY);
    return raw ? (JSON.parse(raw) as UserSummary) : null;
  },
  save: (auth: AuthResponse) => {
    localStorage.setItem(ACCESS_KEY, auth.accessToken);
    localStorage.setItem(REFRESH_KEY, auth.refreshToken);
    localStorage.setItem(USER_KEY, JSON.stringify(auth.user));
  },
  clear: () => {
    localStorage.removeItem(ACCESS_KEY);
    localStorage.removeItem(REFRESH_KEY);
    localStorage.removeItem(USER_KEY);
  },
};

export const api: AxiosInstance = axios.create({
  baseURL: "/api/v1",
  headers: { "Content-Type": "application/json" },
});

api.interceptors.request.use((config) => {
  const token = tokens.access();
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

/*
  Refresh coordination.

  Several queries can 401 at the same moment when a token expires. Without a
  shared promise each would fire its own refresh, and because the backend
  rotates refresh tokens on use, all but the first would be rejected — logging
  the user out precisely when the refresh was supposed to prevent that.
*/
let refreshInFlight: Promise<string> | null = null;

async function refreshAccessToken(): Promise<string> {
  const refreshToken = tokens.refresh();
  if (!refreshToken) {
    throw new Error("No refresh token");
  }
  // Bare axios, not `api`: this must not recurse through the interceptor.
  const { data } = await axios.post<AuthResponse>("/api/v1/auth/refresh", {
    refreshToken,
  });
  tokens.save(data);
  return data.accessToken;
}

api.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const original = error.config as (typeof error.config & { _retried?: boolean }) | undefined;
    const status = error.response?.status;

    const isAuthCall = original?.url?.includes("/auth/");
    if (status !== 401 || !original || original._retried || isAuthCall) {
      return Promise.reject(error);
    }

    original._retried = true;
    try {
      refreshInFlight = refreshInFlight ?? refreshAccessToken();
      const fresh = await refreshInFlight;
      refreshInFlight = null;
      original.headers = original.headers ?? {};
      original.headers.Authorization = `Bearer ${fresh}`;
      return api.request(original);
    } catch (refreshFailure) {
      refreshInFlight = null;
      tokens.clear();
      // Full reload rather than a router navigate: it guarantees no stale
      // authenticated state survives anywhere in the tree.
      window.location.href = "/login";
      return Promise.reject(refreshFailure);
    }
  },
);

/**
 * Extracts a human-readable message from a backend failure.
 *
 * Field-level validation detail is preferred when present, because "Password
 * must be at least 8 characters" helps and "Request validation failed" does not.
 */
export function errorMessage(error: unknown, fallback = "Something went wrong"): string {
  if (axios.isAxiosError(error)) {
    const data = error.response?.data as ApiError | undefined;
    if (data?.details?.length) {
      return data.details.map((d) => d.message).join(". ");
    }
    if (data?.message) {
      return data.message;
    }
    if (!error.response) {
      return "Cannot reach the server. Is the backend running?";
    }
  }
  return fallback;
}

export function errorCode(error: unknown): string | null {
  if (axios.isAxiosError(error)) {
    return (error.response?.data as ApiError | undefined)?.code ?? null;
  }
  return null;
}
