"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useState } from "react";
import { authApi, tokenStorage } from "./api";
import { permissionsFor, type Permission, type Role } from "./rbac";

type Session = { userId: string; email: string; roles: Role[] };
type Auth = {
  session: Session | null;
  ready: boolean;
  can: (p: Permission) => boolean;
  login: (email: string, password: string) => Promise<Session>;
  logout: () => Promise<void>;
};

const AuthContext = createContext<Auth | null>(null);

/** Decodes the JWT payload for UI decisions only; the backend enforces every permission. */
function decode(token: string | null): Session | null {
  if (!token) return null;
  try {
    const payload = JSON.parse(atob(token.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
    if (payload.exp * 1000 < Date.now()) return null;
    return { userId: payload.sub, email: payload.email, roles: payload.roles ?? [] };
  } catch {
    return null;
  }
}

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const [ready, setReady] = useState(false);

  useEffect(() => {
    setSession(decode(tokenStorage.get()));
    setReady(true);
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const tokens = await authApi.login(email, password);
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
