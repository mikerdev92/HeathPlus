"use client";

import { CheckOutlined } from "@ant-design/icons";
import { Card, Collapse, Space, Table, Tag, Typography } from "antd";
import { ErrorState } from "@/components/ErrorState";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { referenceApi } from "@/lib/api";
import { PERMISSIONS, ROLE_MATRIX, type Permission } from "@/lib/rbac";

export default function RolesPage() {
  const { t } = useI18n();
  const { data, error, reload, loading } = useRemote(() => referenceApi.shopPermissions(), []);
  const roles = ["ADMIN", "OPERATOR"] as const;

  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Card title={t("roles.adminRoles")}>
        <Typography.Paragraph type="secondary">{t("roles.adminHint")}</Typography.Paragraph>
        <Table<{ perm: Permission }>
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
