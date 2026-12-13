/** Role → permission matrix for the admin UI. Keep in sync with backend role checks. */
export type Role = "USER" | "OPERATOR" | "ADMIN";

export type Permission =
  | "dashboard:view"
  | "users:view"
  | "users:manage"
  | "settings:view"
  | "settings:manage";

const matrix: Record<Role, Permission[]> = {
  USER: [],
  OPERATOR: ["dashboard:view", "users:view", "settings:view"],
  ADMIN: ["dashboard:view", "users:view", "users:manage", "settings:view", "settings:manage"],
};

export function permissionsFor(roles: Role[]): Set<Permission> {
  return new Set(roles.flatMap((r) => matrix[r] ?? []));
}

export const isStaff = (roles: Role[]) => roles.includes("ADMIN") || roles.includes("OPERATOR");
