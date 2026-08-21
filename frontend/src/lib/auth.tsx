import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { api, tokens, type AuthResponse, type Role, type UserSummary } from "./api";

interface AuthState {
  user: UserSummary | null;
  isAuthenticated: boolean;
  login: (email: string, password: string) => Promise<UserSummary>;
  register: (input: RegisterInput) => Promise<UserSummary>;
  logout: () => Promise<void>;
}

export interface RegisterInput {
  email: string;
  password: string;
  fullName: string;
  phone?: string;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  // Seeded from localStorage so a page refresh does not bounce the user to
  // the login screen while a request is in flight.
  const [user, setUser] = useState<UserSummary | null>(() => tokens.user());

  const login = useCallback(async (email: string, password: string) => {
    const { data } = await api.post<AuthResponse>("/auth/login", { email, password });
    tokens.save(data);
    setUser(data.user);
    return data.user;
  }, []);

  const register = useCallback(async (input: RegisterInput) => {
    const { data } = await api.post<AuthResponse>("/auth/register", input);
    tokens.save(data);
    setUser(data.user);
    return data.user;
  }, []);

  const logout = useCallback(async () => {
    const refreshToken = tokens.refresh();
    try {
      if (refreshToken) {
        await api.post("/auth/logout", { refreshToken });
      }
    } catch {
      // Logout is best-effort. The server call revokes the refresh token, but
      // if it fails the local session must still be cleared - leaving a user
      // signed in because logout errored is the wrong failure mode.
    } finally {
      tokens.clear();
      setUser(null);
    }
  }, []);

  const value = useMemo<AuthState>(
    () => ({ user, isAuthenticated: user !== null, login, register, logout }),
    [user, login, register, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error("useAuth must be used inside an AuthProvider");
  }
  return context;
}

/** Where each role lands after signing in. */
export function homeFor(role: Role): string {
  switch (role) {
    case "ADMIN":
      return "/admin/doctors";
    case "DOCTOR":
      return "/doctor/schedule";
    default:
      return "/doctors";
  }
}

/**
 * Route guard.
 *
 * Mirrors the backend rules rather than replacing them — every endpoint
 * enforces its own authorisation. This exists so users are not shown doors
 * that will not open, not as a security boundary.
 */
export function RequireRole({ roles, children }: { roles: Role[]; children: ReactNode }) {
  const { user } = useAuth();
  const location = useLocation();

  if (!user) {
    return <Navigate to="/login" state={{ from: location.pathname }} replace />;
  }
  if (!roles.includes(user.role)) {
    return <Navigate to={homeFor(user.role)} replace />;
  }
  return <>{children}</>;
}
