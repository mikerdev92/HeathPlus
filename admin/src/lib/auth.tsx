"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { authApi, tokenStorage, type LoginCredentials } from "./api";
import { permissionsFor, type Permission, type Role } from "./rbac";

type Session = { userId: string; email: string | null; netId: string | null; roles: Role[] };
type Auth = {
  session: Session | null;
  ready: boolean;
  can: (p: Permission) => boolean;
  login: (c: LoginCredentials) => Promise<Session>;
  logout: () => Promise<void>;
};

const AuthContext = createContext<Auth | null>(null);

/** Decodes the JWT payload for UI decisions only; the backend enforces every permission. */
function decode(token: string | null): Session | null {
  if (!token) return null;
  try {
    const payload = JSON.parse(atob(token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
    // An expired access token still identifies the session while a refresh token exists; the client refreshes it.
    if (payload.exp * 1000 < Date.now() && !tokenStorage.refresh()) return null;
    return { userId: payload.sub, email: payload.email ?? null, netId: payload.netId ?? null, roles: payload.roles ?? [] };
  } catch {
    return null;
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    const sync = () => setSession(decode(tokenStorage.get()));
    sync();
    setReady(true);
    // Token refreshed or cleared by the API client (or in another tab).
    window.addEventListener("hp-token", sync);
    window.addEventListener("storage", sync);
    return () => {
      window.removeEventListener("hp-token", sync);
      window.removeEventListener("storage", sync);
    };
  }, []);

  const login = useCallback(async (c: LoginCredentials) => {
    const tokens = await authApi.login(c);
    const s = decode(tokens.accessToken);
    if (!s) throw new Error("Invalid token");
    tokenStorage.set(tokens);
    setSession(s);
    return s;
  }, []);

  const logout = useCallback(async () => {
    const refresh = localStorage.getItem("hp.refresh");
    if (refresh) await authApi.logout(refresh).catch(() => undefined);
    tokenStorage.clear();
    setSession(null);
  }, []);

  const value = useMemo<Auth>(() => {
    const perms = permissionsFor(session?.roles ?? []);
    return { session, ready, can: (p) => perms.has(p), login, logout };
  }, [session, ready, login, logout]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): Auth {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error("useAuth must be used inside AuthProvider");
  return ctx;
}
