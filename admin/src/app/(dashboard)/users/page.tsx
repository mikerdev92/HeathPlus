"use client";

import { App, Button, Card, Input, Popconfirm, Table, Tag } from "antd";
import type { ColumnsType } from "antd/es/table";
import dayjs from "dayjs";
import { useCallback, useEffect, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";
import { usersApi, type PageResult, type User } from "@/lib/api";
import { useAuth } from "@/lib/auth";

export default function UsersPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [query, setQuery] = useState("");
  const [page, setPage] = useState({ current: 1, size: 20 });
  const [data, setData] = useState<PageResult<User>>({ items: [], total: 0, page: 1, size: 20 });
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setData(await usersApi.list({ q: query || undefined, page: page.current, size: page.size }));
    } catch (e) {
      message.error(e instanceof Error ? e.message : t("common.error"));
    } finally {
      setLoading(false);
    }
  }, [query, page, message, t]);

  useEffect(() => {
    load();
  }, [load]);

  async function toggle(user: User) {
    const next = user.status === "ACTIVE" ? "DISABLED" : "ACTIVE";
    try {
      await usersApi.setStatus(user.id, next);
      await load();
    } catch (e) {
      message.error(e instanceof Error ? e.message : t("common.error"));
    }
  }

  const columns: ColumnsType<User> = [
    { title: "ID", dataIndex: "id", width: 80 },
    { title: t("users.email"), dataIndex: "email" },
    { title: t("users.name"), dataIndex: "displayName" },
    { title: t("users.locale"), dataIndex: "locale", width: 100 },
    {
      title: t("users.status"),
      dataIndex: "status",
      width: 110,
      render: (s: User["status"]) => <Tag color={s === "ACTIVE" ? "green" : "red"}>{t(s === "ACTIVE" ? "users.ACTIVE" : "users.DISABLED")}</Tag>,
    },
    {
      title: t("users.createdAt"),
      dataIndex: "createdAt",
      width: 180,
      render: (v: string) => dayjs(v).format("YYYY-MM-DD HH:mm"),
    },
    ...(can("users:manage")
      ? [
          {
            title: t("users.actions"),
            key: "actions",
            width: 120,
            render: (_: unknown, u: User) => (
              <Popconfirm title={t(u.status === "ACTIVE" ? "users.disable" : "users.enable")} onConfirm={() => toggle(u)}>
                <Button size="small" danger={u.status === "ACTIVE"}>
                  {t(u.status === "ACTIVE" ? "users.disable" : "users.enable")}
                </Button>
              </Popconfirm>
            ),
          },
        ]
      : []),
  ];

  return (
    <Card>
      <Input.Search
        placeholder={t("users.search")}
        allowClear
        onSearch={(v) => {
          setQuery(v);
          setPage((p) => ({ ...p, current: 1 }));
        }}
        style={{ maxWidth: 360, marginBottom: 16 }}
      />
      <Table<User>
        rowKey="id"
        columns={columns}
        dataSource={data.items}
        loading={loading}
        pagination={{
          current: page.current,
          pageSize: page.size,
          total: data.total,
          showSizeChanger: true,
          onChange: (current, size) => setPage({ current, size }),
        }}
        scroll={{ x: 900 }}
      />
    </Card>
  );
}
