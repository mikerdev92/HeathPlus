"use client";

import { App, Button, Card, Descriptions, Drawer, Input, Popconfirm, Select, Space, Table, Tag } from "antd";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, shopsApi, usersApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { User, UserStatus } from "@/lib/types";

export default function UsersPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [q, setQ] = useState("");
  const [status, setStatus] = useState<UserStatus>();
  const { page, size, setPaging, toFirst } = usePaging();
  const [viewing, setViewing] = useState<User | null>(null);
  const { data, loading, error, reload } = useRemote(() => usersApi.list({ q: q || undefined, status, page, size }), [q, status, page, size]);

  async function toggle(user: User) {
    try {
      const updated = await usersApi.setStatus(user.id, user.status === "ACTIVE" ? "DISABLED" : "ACTIVE");
      message.success(t("common.saved"));
      if (viewing?.id === user.id) setViewing(updated);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  const toggleButton = (u: User) =>
    can("users:manage") && (
      <Popconfirm
        title={t(u.status === "ACTIVE" ? "users.disableConfirm" : "users.enableConfirm", { name: u.displayName })}
        okButtonProps={{ danger: u.status === "ACTIVE" }}
        onConfirm={() => toggle(u)}
      >
        <Button size="small" danger={u.status === "ACTIVE"}>
          {t(u.status === "ACTIVE" ? "users.disable" : "users.enable")}
        </Button>
      </Popconfirm>
    );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<User> = [
    { title: "ID", dataIndex: "id", width: 80 },
    {
      title: t("users.name"),
      dataIndex: "displayName",
      render: (v, u) => (
        <Button type="link" style={{ padding: 0 }} onClick={() => setViewing(u)}>
          {v}
        </Button>
      ),
    },
    { title: t("users.type"), width: 100, render: (_, u) => (u.cid ? <Tag>{t("users.appUser")}</Tag> : <Tag color="purple">{t("users.staff")}</Tag>) },
    { title: t("users.email"), dataIndex: "email", render: (v) => v ?? "—" },
    { title: t("users.cid"), dataIndex: "cid", width: 120, render: (v) => v ?? "—" },
    { title: t("users.netId"), dataIndex: "netId", width: 120, render: (v) => v ?? "—" },
    { title: t("users.mobile"), dataIndex: "mobile", width: 130, render: (v) => v ?? "—" },
    { title: t("users.locale"), dataIndex: "locale", width: 90 },
    { title: t("users.status"), dataIndex: "status", width: 100, render: (s) => <StatusTag value={s} /> },
    { title: t("users.createdAt"), dataIndex: "createdAt", width: 150, render: dateTime },
    { title: t("users.actions"), key: "actions", width: 110, fixed: "right", render: (_, u) => toggleButton(u) },
  ];

  return (
    <Card>
      <Space wrap style={{ marginBottom: 16 }}>
        <Input.Search placeholder={t("users.search")} allowClear onSearch={(v) => { setQ(v.trim()); toFirst(); }} style={{ width: 340 }} />
        <Select<UserStatus>
          allowClear
          placeholder={t("users.status")}
          style={{ width: 140 }}
          value={status}
          onChange={(v) => { setStatus(v); toFirst(); }}
          options={(["ACTIVE", "DISABLED"] as const).map((s) => ({ value: s, label: t(`status.${s}`) }))}
        />
      </Space>
      <Table<User>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1300 }}
      />
      <UserDrawer user={viewing} onClose={() => setViewing(null)} actions={viewing && toggleButton(viewing)} />
    </Card>
  );
}

function UserDrawer({ user, onClose, actions }: { user: User | null; onClose: () => void; actions: React.ReactNode }) {
  const { t } = useI18n();
  // The shop this user owns, if any (app users get one when they first open the shop pages).
  const { data: shops } = useRemote(
    () => (user?.cid ? shopsApi.list({ q: user.displayName, page: 1, size: 20 }) : Promise.resolve(undefined)),
    [user?.id],
  );
  const shop = shops?.items.find((s) => s.ownerUserId === user?.id);
  return (
    <Drawer open={user !== null} onClose={onClose} width={520} title={user?.displayName} extra={actions} destroyOnHidden>
      {user && (
        <Descriptions column={1} size="small" bordered>
          <Descriptions.Item label="ID">{user.id}</Descriptions.Item>
          <Descriptions.Item label={t("users.status")}>
            <StatusTag value={user.status} />
          </Descriptions.Item>
          <Descriptions.Item label={t("users.email")}>{user.email ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.cid")}>{user.cid ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.netId")}>{user.netId ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.mobile")}>{user.mobile ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.gender")}>{user.gender ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.birthday")}>{user.birthday ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.job")}>{user.job ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.locale")}>{user.locale}</Descriptions.Item>
          <Descriptions.Item label={t("users.createdAt")}>{dateTime(user.createdAt)}</Descriptions.Item>
          {shop && (
            <Descriptions.Item label={t("users.shop")}>
              <a href={`/shops/${shop.id}`}>{shop.name}</a>
            </Descriptions.Item>
          )}
        </Descriptions>
      )}
    </Drawer>
  );
}
