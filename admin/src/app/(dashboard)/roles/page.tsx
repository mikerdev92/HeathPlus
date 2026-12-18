"use client";

import { CheckOutlined } from "@ant-design/icons";
import { Button, Card, Collapse, Space, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import { useState } from "react";
import { AccessModal, AccessTag, NewStaffModal } from "@/components/AccessControls";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { accessApi, referenceApi, usersApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { PERMISSIONS, ROLE_MATRIX, type Permission } from "@/lib/rbac";
import type { Access, User } from "@/lib/types";

type StaffRow = Access & { user?: User };

/** Everyone who may use this website, with their profile (name, status) from user-service. */
function StaffAccounts() {
  const { t } = useI18n();
  const { can, session } = useAuth();
  const [changing, setChanging] = useState<StaffRow | null>(null);
  const [creating, setCreating] = useState(false);
  const { data, loading, error, reload } = useRemote(async (): Promise<StaffRow[]> => {
    const staff = await accessApi.staff();
    if (staff.length === 0) return [];
    // The user list returns at most 100 per page: ask in chunks.
    const chunks: number[][] = [];
    for (let i = 0; i < staff.length; i += 100) chunks.push(staff.slice(i, i + 100).map((a) => a.userId));
    const pages = await Promise.all(chunks.map((ids) => usersApi.list({ ids, netIds: [], page: 1, size: 100 })));
    const byId = new Map(pages.flatMap((p) => p.items).map((u) => [u.id, u]));
    return staff.map((a) => ({ ...a, user: byId.get(a.userId) }));
  }, []);
  const nameOf = (r: StaffRow) => r.user?.displayName ?? `#${r.userId}`;

  return (
    <Card
      title={t("access.staffTitle")}
      extra={
        can("roles:manage") && (
          <Button type="primary" onClick={() => setCreating(true)}>
            {t("access.newAccount")}
          </Button>
        )
      }
    >
      <Typography.Paragraph type="secondary">{t("access.staffHint")}</Typography.Paragraph>
      {error && !data ? (
        <ErrorState error={error} onRetry={reload} />
      ) : (
        <HpTable<StaffRow>
          rowKey="userId"
          size="small"
          loading={loading}
          dataSource={data}
          pagination={false}
          columns={[
            { title: t("users.name"), render: (_, r) => nameOf(r) },
            { title: t("access.signIn"), render: (_, r) => r.email ?? (r.cid ? `CID ${r.cid} · ${r.netId ?? ""}` : "—") },
            { title: t("access.level"), width: 130, render: (_, r) => <AccessTag level={r.level} /> },
            { title: t("users.status"), width: 110, render: (_, r) => (r.user ? <StatusTag value={r.user.status} /> : "—") },
            ...(can("roles:manage")
              ? [
                  {
                    title: t("users.actions"),
                    width: 120,
                    render: (_: unknown, r: StaffRow) => (
                      <Button size="small" disabled={String(r.userId) === session?.userId} onClick={() => setChanging(r)}>
                        {t("access.action")}
                      </Button>
                    ),
                  },
                ]
              : []),
          ]}
        />
      )}
      <AccessModal
        target={changing && { userId: changing.userId, name: nameOf(changing), level: changing.level, isAppUser: changing.cid !== null }}
        self={changing !== null && String(changing.userId) === session?.userId}
        onClose={() => setChanging(null)}
        onSaved={async () => {
          setChanging(null);
          await reload();
        }}
      />
      <NewStaffModal
        open={creating}
        onClose={() => setCreating(false)}
        onSaved={async () => {
          setCreating(false);
          await reload();
        }}
      />
    </Card>
  );
}

export default function RolesPage() {
  const { t } = useI18n();
  const { data, error, reload, loading } = useRemote(() => referenceApi.shopPermissions(), []);
  const roles = ["ADMIN", "OPERATOR"] as const;

  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <StaffAccounts />
      <Card title={t("roles.adminRoles")}>
        <Typography.Paragraph type="secondary">{t("roles.adminHint")}</Typography.Paragraph>
        <HpTable<{ perm: Permission }>
          rowKey="perm"
          size="small"
          pagination={false}
          dataSource={PERMISSIONS.map((perm) => ({ perm }))}
          columns={[
            { title: t("roles.permission"), dataIndex: "perm", render: (v) => <code>{v}</code> },
            ...roles.map((r) => ({
              title: r,
              width: 120,
              align: "center" as const,
              render: (_: unknown, row: { perm: Permission }) => (ROLE_MATRIX[r].includes(row.perm) ? <CheckOutlined style={{ color: "#52c41a" }} /> : null),
            })),
          ]}
        />
      </Card>
      <Card title={t("roles.shopPermissions")} loading={loading && !data}>
        <Typography.Paragraph type="secondary">{t("roles.shopHint")}</Typography.Paragraph>
        {error && !data ? (
          <ErrorState error={error} onRetry={reload} />
        ) : (
          <Collapse
            items={Object.entries(data ?? {}).map(([group, perms]) => ({
              key: group,
              label: `${group} (${perms.length})`,
              children: (
                <Space wrap>
                  {perms.map((p) => (
                    <Tag key={p}>{p}</Tag>
                  ))}
                </Space>
              ),
            }))}
          />
        )}
      </Card>
    </Space>
  );
}
