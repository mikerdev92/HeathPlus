/**
 * Role → permission matrix for the admin UI. It mirrors the backend checks (gateway: /api/admin/** needs ADMIN or
 * OPERATOR; services: shop status, user status, CID changes, payment confirmations, deposits, FAQ deletion and granting website access need ADMIN). The UI hides what a role cannot do;
 * the backend still enforces every call.
 */
export type Role = "USER" | "OPERATOR" | "ADMIN";

export const PERMISSIONS = [
  "dashboard:view",
  "shops:view",
  "shops:edit",
  "shops:status",
  "products:view",
  "products:moderate",
  "orders:view",
  "reviews:view",
  "reviews:moderate",
  "messages:view",
  "messages:moderate",
  "threads:reply",
  "users:view",
  "users:manage",
  "cids:view",
  "cids:manage",
  "notices:view",
  "notices:manage",
  "audit:view",
  "roles:view",
  "roles:manage",
  "system:view",
  "settings:view",
  "settings:manage",
  "finance:view",
  "finance:manage",
  "services:moderate",
  "faq:manage",
  "faq:delete",
] as const;

export type Permission = (typeof PERMISSIONS)[number];

const operator: Permission[] = [
  "dashboard:view",
  "shops:view",
  "shops:edit",
  "products:view",
  "products:moderate",
  "orders:view",
  "reviews:view",
  "reviews:moderate",
  "messages:view",
  "messages:moderate",
  "threads:reply",
  "users:view",
  "cids:view",
  "notices:view",
  "notices:manage",
  "audit:view",
  "roles:view",
  "system:view",
  "settings:view",
  "finance:view",
  "services:moderate",
  "faq:manage",
];

export const ROLE_MATRIX: Record<Role, Permission[]> = {
  USER: [],
  OPERATOR: operator,
  ADMIN: [...PERMISSIONS],
};

export function permissionsFor(roles: Role[]): Set<Permission> {
  return new Set(roles.flatMap((r) => ROLE_MATRIX[r] ?? []));
}

export const isStaff = (roles: Role[]) => roles.includes("ADMIN") || roles.includes("OPERATOR");
