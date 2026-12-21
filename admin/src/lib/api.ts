/** Client for the HealthPLUS gateway. Mirrors the backend ApiResponse envelope; every admin page goes through it. */
import type {
  Access,
  AccessLevel,
  NewStaffAccount,
  ShopWarehouse,
  ShopPeople,
  UserShopLink,
  UserUpdate,
  Ad,
  AdKind,
  AdStatus,
  AuditEntry,
  Bill,
  BillStatus,
  ClassProduct,
  ClassProductStatus,
  Deposit,
  DepositStatus,
  Faq,
  FaqBody,
  MinPriceRequest,
  PhotoRequest,
  PhotoStatus,
  AdminMedia,
  MediaReviewStatus,
  Preferential,
  RecommendedRequest,
  PreferentialReview,
  PriceRequestStatus,
  BulkResult,
  CidStatus,
  RangeQuery,
  NotificationPage,
  UnreadCount,
  ShopStatsPage,
  ShopStatsSort,
  FeedbackSource,
  FeedbackStatus,
  IssuedCid,
  ListingStatus,
  Message,
  MessageReview,
  Notice,
  NoticeRequest,
  Order,
  OrderPage,
  OrderStatus,
  PageResult,
  DashboardQuery,
  PlatformDashboard,
  PlatformSettings,
  Product,
  ProductKind,
  QueueItem,
  AdminChange,
  AdminQuestion,
  ReviewPage,
  ReviewStatus,
  Shop,
  ShopStatus,
  ShopUpdate,
  SystemHealth,
  TabbedPage,
  Thread,
  ThreadChannel,
  ThreadPage,
  ThreadStatus,
  User,
  UserStatus,
  Review,
} from "./types";

export type { PageResult, User } from "./types";

export type ApiResponse<T> = { success: boolean; data?: T; error?: { code: string; message: string } };
export type TokenPair = { accessToken: string; refreshToken: string; expiresIn: number };

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
  ) {
    super(message);
  }
}

/**
 * The gateway. Set NEXT_PUBLIC_API_BASE_URL at build time (e.g. https://api.your-domain.com); left empty, the admin
 * calls port 8080 on the machine it was opened from, which fits a server that runs the gateway and the admin
 * side by side (http://localhost:3000 → http://localhost:8080, http://192.168.1.50:3000 → http://192.168.1.50:8080).
 */
function apiBaseUrl(): string {
  const configured = process.env.NEXT_PUBLIC_API_BASE_URL?.trim().replace(/\/+$/, "");
  if (configured) return configured;
  if (typeof window === "undefined") return "http://localhost:8080";
  return `${window.location.protocol}//${window.location.hostname}:8080`;
}

const BASE_URL = apiBaseUrl();

export const tokenStorage = {
  get: () => (typeof window === "undefined" ? null : localStorage.getItem("hp.token")),
  refresh: () => (typeof window === "undefined" ? null : localStorage.getItem("hp.refresh")),
  set: (t: TokenPair) => {
    localStorage.setItem("hp.token", t.accessToken);
    localStorage.setItem("hp.refresh", t.refreshToken);
    window.dispatchEvent(new Event("hp-token"));
  },
  clear: () => {
    localStorage.removeItem("hp.token");
    localStorage.removeItem("hp.refresh");
    window.dispatchEvent(new Event("hp-token"));
  },
};

/** One refresh at a time: parallel requests that hit 401 wait for the same new token. */
let refreshing: Promise<boolean> | null = null;

async function refreshTokens(): Promise<boolean> {
  const refreshToken = tokenStorage.refresh();
  if (!refreshToken) return false;
  refreshing ??= fetch(`${BASE_URL}/api/auth/sessions/actions/refresh`, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ refreshToken }),
  })
    .then(async (res) => {
      const body = (await res.json().catch(() => null)) as ApiResponse<TokenPair> | null;
      if (!res.ok || !body?.success || !body.data) return false;
      tokenStorage.set(body.data);
      return true;
    })
    .catch(() => false)
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

type Query = Record<string, string | number | boolean | null | undefined>;

function withQuery(path: string, query?: Query): string {
  if (!query) return path;
  const qs = new URLSearchParams();
  Object.entries(query).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== "") qs.set(k, String(v));
  });
  const s = qs.toString();
  return s ? `${path}?${s}` : path;
}

export async function api<T>(path: string, init: RequestInit = {}, retried = false): Promise<T> {
  const token = tokenStorage.get();
  let res: Response;
  try {
    res = await fetch(`${BASE_URL}${path}`, {
      ...init,
      headers: {
        "Content-Type": "application/json",
        "Accept-Language": localStorage.getItem("hp.locale") ?? "en",
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...init.headers,
      },
    });
  } catch {
    throw new ApiError(0, "NETWORK_ERROR", "Cannot reach the server. Check your connection and try again.");
  }
  if (res.status === 401 && !retried && !path.startsWith("/api/auth/") && (await refreshTokens())) {
    return api<T>(path, init, true);
  }
  const body = (await res.json().catch(() => null)) as ApiResponse<T> | null;
  if (!res.ok || !body?.success) {
    if (res.status === 401) tokenStorage.clear();
    if (res.status === 429) throw new ApiError(429, "RATE_LIMITED", "Too many requests. Please wait a moment.");
    throw new ApiError(res.status, body?.error?.code ?? `HTTP_${res.status}`, body?.error?.message ?? res.statusText);
  }
  return body.data as T;
}

const get = <T>(path: string, query?: Query) => api<T>(withQuery(path, query));
const send = <T>(method: string, path: string, body?: unknown) =>
  api<T>(path, { method, body: body === undefined ? undefined : JSON.stringify(body) });

/** API conventions §3: every workflow decision is sent as { decision: "APPROVED" | "REJECTED", reason }. */
const decisionOf = (approved: boolean) => (approved ? "APPROVED" : "REJECTED");

export const authApi = {
  /** Email (staff accounts) or CID + Net ID (app accounts given website access). */
  login: (c: LoginCredentials) => send<TokenPair>("POST", "/api/auth/sessions", c),
  logout: (refreshToken: string) => send<void>("POST", "/api/auth/sessions/actions/logout", { refreshToken }),
  /** The signed-in account's own password. Other sign-ins end; the answer is a new token pair for this browser. */
  changePassword: (currentPassword: string, newPassword: string, newPasswordConfirm: string) =>
    send<TokenPair>("PUT", "/api/auth/password", { currentPassword, newPassword, newPasswordConfirm }),
};

export type LoginCredentials = { email: string; password: string } | { cid: string; netId: string; password: string };

/** Who may use this website (auth-service). Reading: ADMIN and OPERATOR; changing: ADMIN. */
export const accessApi = {
  of: (userIds: number[]) => get<Access[]>("/api/admin/access", { userIds: userIds.join(",") }),
  staff: () => get<Access[]>("/api/admin/access/staff"),
  set: (userId: number, level: AccessLevel) => send<Access>("PUT", `/api/admin/access/${userId}`, { level }),
  create: (a: NewStaffAccount) => send<Access>("POST", "/api/admin/access/accounts", a),
  /** ADMIN only: a new password for any account; all of its sign-ins end. */
  resetPassword: (userId: number, password: string) => send<void>("PUT", `/api/admin/access/${userId}/password`, { password }),
};

export const usersApi = {
  /** ids / netIds keep only those users (one shop's owner and staff); both empty = nobody. */
  list: (q: { q?: string; status?: UserStatus; ids?: number[]; netIds?: string[]; page: number; size: number }) =>
    get<PageResult<User>>("/api/admin/users", { ...q, ids: q.ids?.join(","), netIds: q.netIds?.join(",") }),
  get: (id: number) => get<User>(`/api/admin/users/${id}`),
  update: (id: number, u: UserUpdate) => send<User>("PATCH", `/api/admin/users/${id}`, u),
  setStatus: (id: number, status: UserStatus) => send<User>("PUT", `/api/admin/users/${id}/status`, { status }),
};

export const cidsApi = {
  list: (q: { q?: string; status?: CidStatus; page: number; size: number }) => get<PageResult<IssuedCid>>("/api/admin/cids", q),
  issue: (cids: string[]) => send<{ issued: number; skipped: string[] }>("POST", "/api/admin/cids", { cids }),
  setStatus: (cid: string, status: "AVAILABLE" | "REVOKED") => send<IssuedCid>("PUT", `/api/admin/cids/${encodeURIComponent(cid)}/status`, { status }),
};

export const noticesApi = {
  list: (q: { q?: string; page: number; size: number }) => get<PageResult<Notice>>("/api/admin/notices", q),
  create: (n: NoticeRequest) => send<Notice>("POST", "/api/admin/notices", n),
  update: (id: number, n: NoticeRequest) => send<Notice>("PUT", `/api/admin/notices/${id}`, n),
  remove: (id: number) => send<void>("DELETE", `/api/admin/notices/${id}`),
};

export const dashboardApi = {
  get: (r: DashboardQuery | RangeQuery, shopId?: number | null) =>
    get<PlatformDashboard>("/api/admin/dashboard", { ...r, shopId: "shopId" in r ? r.shopId ?? shopId : shopId }),
};

export const locationsApi = {
  get: () => get<import("./locations").LocationCatalog>("/api/admin/locations"),
};

export const notificationsApi = {
  list: (q: { unread?: boolean; page: number; size: number }) => get<NotificationPage>("/api/admin/notifications", q),
  unread: () => get<UnreadCount>("/api/admin/notifications/unread"),
  read: (id: number) => send<UnreadCount>("PUT", `/api/admin/notifications/${id}/read`),
  readAll: () => send<UnreadCount>("POST", "/api/admin/notifications/actions/read-all"),
};

export const statsApi = {
  shops: (q: RangeQuery & { q?: string; status?: ShopStatus; sort: ShopStatsSort; asc: boolean; page: number; size: number }) =>
    get<ShopStatsPage>("/api/admin/stats/shops", q),
};

export const shopsApi = {
  list: (q: { q?: string; status?: ShopStatus; stopped?: boolean; sort?: string; asc?: boolean; page: number; size: number }) =>
    get<PageResult<Shop>>("/api/admin/shops", q),
  get: (id: number) => get<Shop>(`/api/admin/shops/${id}`),
  /** Shops the given users own (userIds) or work for as staff (netIds). */
  userLinks: (userIds: number[], netIds: string[]) =>
    get<UserShopLink[]>("/api/admin/shops/user-links", { userIds: userIds.join(","), netIds: netIds.join(",") }),
  /** A shop's owner and staff Net IDs. */
  people: (id: number) => get<ShopPeople>(`/api/admin/shops/${id}/people`),
  /** A shop's stock figures and consignors (read only). */
  warehouse: (id: number) => get<ShopWarehouse>(`/api/admin/shops/${id}/warehouse`),
  update: (id: number, s: ShopUpdate) => send<Shop>("PUT", `/api/admin/shops/${id}`, s),
  setStatus: (id: number, status: ShopStatus, reason?: string) => send<Shop>("PUT", `/api/admin/shops/${id}/status`, { status, reason }),
};

export type ProductAction = "approve" | "reject" | "ban" | "unban";

export const productsApi = {
  listings: (q: { shopId?: number; status?: ListingStatus; kind?: ProductKind; q?: string; sort?: string; asc?: boolean; page: number; size: number }) =>
    get<TabbedPage<Product>>("/api/admin/listings", q),
  submissions: (q: { shopId?: number; status?: ReviewStatus | ""; kind?: ProductKind; q?: string; page: number; size: number }) =>
    get<TabbedPage<Product>>("/api/admin/submissions", q),
  get: (id: number) => get<Product>(`/api/admin/products/${id}`),
  act: (id: number, action: ProductAction, reason?: string) =>
    action === "approve" || action === "reject"
      ? send<Product>("PUT", `/api/admin/products/${id}/decision`, { decision: decisionOf(action === "approve"), reason })
      : send<Product>("POST", `/api/admin/products/${id}/actions/${action}`, action === "ban" ? { reason } : undefined),
  bulk: (action: ProductAction, ids: number[], reason?: string) =>
    action === "approve" || action === "reject"
      ? send<BulkResult>("PUT", "/api/admin/products/decisions", { ids, decision: decisionOf(action === "approve"), reason })
      : send<BulkResult>("POST", `/api/admin/products/actions/${action}`, { ids, reason }),
};

export const ordersApi = {
  list: (q: { shopId?: number; status?: OrderStatus; q?: string; sort?: string; asc?: boolean; from?: string; to?: string; page: number; size: number }) =>
    get<OrderPage>("/api/admin/orders", q),
  get: (id: number) => get<Order>(`/api/admin/orders/${id}`),
};

export const reviewsApi = {
  list: (q: {
    shopId?: number;
    source?: FeedbackSource;
    status?: FeedbackStatus;
    q?: string;
    stars?: number;
    kind?: ProductKind;
    from?: string;
    to?: string;
    page: number;
    size: number;
  }) => get<ReviewPage>("/api/admin/reviews", q),
  approve: (id: number) => send<Review>("PUT", `/api/admin/reviews/${id}/decision`, { decision: "APPROVED" }),
  reject: (id: number, reason: string) => send<Review>("PUT", `/api/admin/reviews/${id}/decision`, { decision: "REJECTED", reason }),
  bulk: (action: "approve" | "reject", ids: number[], reason?: string) =>
    send<BulkResult>("PUT", "/api/admin/reviews/decisions", { ids, decision: decisionOf(action === "approve"), reason }),
};

export const messagesApi = {
  queue: (q: { channel?: ThreadChannel; review?: MessageReview; q?: string; page: number; size: number }) => get<PageResult<QueueItem>>("/api/admin/messages", q),
  approve: (id: number) => send<Message>("PUT", `/api/admin/messages/${id}/decision`, { decision: "APPROVED" }),
  reject: (id: number) => send<Message>("PUT", `/api/admin/messages/${id}/decision`, { decision: "REJECTED" }),
  bulk: (action: "approve" | "reject", ids: number[]) =>
    send<BulkResult>("PUT", "/api/admin/messages/decisions", { ids, decision: decisionOf(action === "approve") }),
};

/** A shop's Awaiting Service on an order: listed on the Service requests page, not on Change requests. */
export const SERVICE_REQUEST_KIND = "ORDER_AWAIT_SERVICE";

export const changesApi = {
  list: (q: { review?: MessageReview; kind?: string; exceptKind?: string; q?: string; page: number; size: number }) =>
    get<PageResult<AdminChange>>("/api/admin/changes", q),
  decide: (id: number, approved: boolean, reason?: string) =>
    send<AdminChange>("PUT", `/api/admin/changes/${id}/decision`, { decision: decisionOf(approved), reason }),
  bulk: (action: "approve" | "reject", ids: number[], reason?: string) =>
    send<BulkResult>("PUT", "/api/admin/changes/decisions", { ids, decision: decisionOf(action === "approve"), reason }),
};

export const questionsApi = {
  list: (q: { review?: MessageReview; q?: string; page: number; size: number }) => get<PageResult<AdminQuestion>>("/api/admin/questions", q),
  decide: (id: number, approved: boolean, reason?: string) =>
    send<AdminQuestion>("PUT", `/api/admin/questions/${id}/decision`, { decision: decisionOf(approved), reason }),
  bulk: (action: "approve" | "reject", ids: number[], reason?: string) =>
    send<BulkResult>("PUT", "/api/admin/questions/decisions", { ids, decision: decisionOf(action === "approve"), reason }),
};

export const threadsApi = {
  list: (q: { shopId?: number; channel?: ThreadChannel; status?: ThreadStatus; q?: string; page: number; size: number }) => get<ThreadPage>("/api/admin/threads", q),
  messages: (id: number, q: { before?: number; after?: number; limit?: number } = {}) => get<Message[]>(`/api/admin/threads/${id}/messages`, q),
  reply: (id: number, text: string) => send<Message>("POST", `/api/admin/threads/${id}/messages`, { text }),
  setStatus: (id: number, status: ThreadStatus) => send<Thread>("PUT", `/api/admin/threads/${id}/status`, { status }),
};

export const auditApi = {
  list: (q: { actorId?: number; action?: string; entityType?: string; entityId?: string; shopId?: number; from?: string; to?: string; page: number; size: number }) =>
    get<PageResult<AuditEntry>>("/api/admin/audit", q),
};

export const referenceApi = {
  shopPermissions: () => get<Record<string, string[]>>("/api/admin/permissions"),
};

export const settingsApi = {
  get: () => get<PlatformSettings>("/api/admin/settings"),
  update: (s: Omit<PlatformSettings, "updatedAt" | "updatedBy">) => send<PlatformSettings>("PUT", "/api/admin/settings", s),
};

export const systemApi = {
  health: () => get<SystemHealth>("/api/admin/system/health"),
};

type Paging = { page: number; size: number };

/** Bills and deposits of every shop. Confirming a payment and deciding a deposit are ADMIN only. */
export const financeApi = {
  bills: (q: { status?: BillStatus; q?: string } & Paging) => get<TabbedPage<Bill>>("/api/admin/bills", q),
  confirmBill: (number: string) => send<Bill>("POST", `/api/admin/bills/${encodeURIComponent(number)}/actions/confirm`),
  deposits: (q: { status?: DepositStatus } & Paging) => get<PageResult<Deposit>>("/api/admin/deposits", q),
  decideDeposit: (id: number, complete: boolean) => send<Deposit>("PUT", `/api/admin/deposits/${id}/decision`, { decision: decisionOf(complete) }),
};

export const adsApi = {
  list: (q: { kind?: AdKind; status?: AdStatus; q?: string } & Paging) => get<TabbedPage<Ad>>("/api/admin/ads", q),
  decide: (id: number, status: AdStatus, reason?: string) => send<Ad>("PUT", `/api/admin/ads/${id}/status`, { status, reason }),
};

/** Review queues where the decision is approve, or reject with a reason. */
export const classProductsApi = {
  list: (q: { status?: ClassProductStatus } & Paging) => get<PageResult<ClassProduct>>("/api/admin/classification-products", q),
  decide: (id: number, approve: boolean, reason?: string) => send<void>("PUT", `/api/admin/classification-products/${id}/decision`, { decision: decisionOf(approve), reason }),
};

export const recommendedApi = {
  list: (q: { review?: PreferentialReview } & Paging) => get<PageResult<RecommendedRequest>>("/api/admin/lowest-requests", q),
  decide: (id: number, approve: boolean, reason?: string) => send<void>("PUT", `/api/admin/lowest-requests/${id}/decision`, { decision: decisionOf(approve), reason }),
};

export const preferentialsApi = {
  list: (q: { review?: PreferentialReview } & Paging) => get<PageResult<Preferential>>("/api/admin/preferentials", q),
  decide: (id: number, approve: boolean, reason?: string) => send<void>("PUT", `/api/admin/preferentials/${id}/decision`, { decision: decisionOf(approve), reason }),
};

export const minPricesApi = {
  list: (q: { status?: PriceRequestStatus } & Paging) => get<PageResult<MinPriceRequest>>("/api/admin/min-price-requests", q),
  decide: (id: number, approve: boolean, reason?: string) => send<void>("PUT", `/api/admin/min-price-requests/${id}/decision`, { decision: decisionOf(approve), reason }),
};

export const photoRequestsApi = {
  list: (q: { status?: PhotoStatus; q?: string } & Paging) => get<PageResult<PhotoRequest>>("/api/admin/photo-requests", q),
  move: (id: number, status: PhotoStatus, expectedDate?: string, photographer?: { name: string; phone: string }) =>
    send<PhotoRequest>("PUT", `/api/admin/photo-requests/${id}/status`, {
      status, expectedDate, photographerName: photographer?.name, photographerPhone: photographer?.phone,
    }),
};

export const mediaApi = {
  list: (q: { status?: MediaReviewStatus; q?: string } & Paging) => get<PageResult<AdminMedia>>("/api/admin/media", q),
  decide: (key: string, approved: boolean, reason?: string) =>
    send<AdminMedia>("PUT", `/api/admin/media/${encodeURIComponent(key)}/decision`, { decision: decisionOf(approved), reason }),
};

/** Public files on the gateway (product pictures). */
export function publicUrl(path: string | null | undefined): string {
  if (!path) return "";
  if (/^https?:\/\//i.test(path)) return path;
  return `${BASE_URL}${path.startsWith("/") ? path : `/${path}`}`;
}

/** The shop app's FAQ. Deleting a question is ADMIN only. */
export const faqApi = {
  list: () => get<Faq[]>("/api/admin/faq"),
  create: (f: FaqBody) => send<Faq>("POST", "/api/admin/faq", f),
  update: (id: number, f: FaqBody) => send<Faq>("PUT", `/api/admin/faq/${id}`, f),
  remove: (id: number) => send<void>("DELETE", `/api/admin/faq/${id}`),
};

/** Message for a failed call, in the user's words. */
export function errorText(e: unknown, fallback: string): string {
  if (e instanceof ApiError) {
    if (e.status === 403) return "You do not have permission to do this.";
    return e.message || fallback;
  }
  return e instanceof Error ? e.message : fallback;
}
