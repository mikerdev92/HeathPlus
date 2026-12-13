/** Thin client for the HealthPLUS gateway. Mirrors the backend ApiResponse envelope. */

export type ApiResponse<T> = { success: boolean; data?: T; error?: { code: string; message: string } };
export type PageResult<T> = { items: T[]; total: number; page: number; size: number };
export type TokenPair = { accessToken: string; refreshToken: string; expiresIn: number };

export type User = {
  id: number;
  email: string;
  displayName: string;
  locale: string;
  status: "ACTIVE" | "DISABLED";
  createdAt: string;
};

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
  ) {
    super(message);
  }
}

const BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL ?? "http://localhost:8080";

export const tokenStorage = {
  get: () => (typeof window === "undefined" ? null : localStorage.getItem("hp.token")),
  set: (t: TokenPair) => {
    localStorage.setItem("hp.token", t.accessToken);
    localStorage.setItem("hp.refresh", t.refreshToken);
  },
  clear: () => {
    localStorage.removeItem("hp.token");
    localStorage.removeItem("hp.refresh");
  },
};

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const token = tokenStorage.get();
  const res = await fetch(`${BASE_URL}${path}`, {
    ...init,
    headers: {
      "Content-Type": "application/json",
      "Accept-Language": localStorage.getItem("hp.locale") ?? "en",
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...init.headers,
    },
  });
  const body = (await res.json().catch(() => null)) as ApiResponse<T> | null;
  if (!res.ok || !body?.success) {
    if (res.status === 401) tokenStorage.clear();
    throw new ApiError(res.status, body?.error?.code ?? `HTTP_${res.status}`, body?.error?.message ?? res.statusText);
  }
  return body.data as T;
}

export const authApi = {
  login: (email: string, password: string) =>
    api<TokenPair>("/api/auth/login", { method: "POST", body: JSON.stringify({ email, password }) }),
  logout: (refreshToken: string) =>
    api<void>("/api/auth/logout", { method: "POST", body: JSON.stringify({ refreshToken }) }),
};

export const usersApi = {
  list: (params: { q?: string; page: number; size: number }) => {
    const qs = new URLSearchParams({ page: String(params.page), size: String(params.size) });
    if (params.q) qs.set("q", params.q);
    return api<PageResult<User>>(`/api/admin/users?${qs}`);
  },
  setStatus: (id: number, status: User["status"]) =>
    api<User>(`/api/admin/users/${id}/status`, { method: "PATCH", body: JSON.stringify({ status }) }),
};
