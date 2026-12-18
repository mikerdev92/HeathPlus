"use client";

import { BellOutlined, CheckOutlined, ReloadOutlined } from "@ant-design/icons";
import { App, Badge, Button, Card, List, Segmented, Space, Typography } from "antd";
import { SkelList } from "@/components/skeletons";
import dayjs from "dayjs";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { notificationsApi } from "@/lib/api";
import { describe } from "@/lib/notifications";
import type { AppNotification } from "@/lib/types";

export default function NotificationsPage() {
  const { t } = useI18n();
  const { message } = App.useApp();
  const router = useRouter();
  const [filter, setFilter] = useState<"all" | "unread">("all");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => notificationsApi.list({ unread: filter === "unread", page, size }), [filter, page, size]);

  // "Mark all as read" under the bell refreshes this page too.
  useEffect(() => {
    window.addEventListener("hp-notifications-read", reload);
    return () => window.removeEventListener("hp-notifications-read", reload);
  }, [reload]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  async function open(n: AppNotification) {
    if (!n.read) {
      await notificationsApi.read(n.id).catch(() => undefined);
      window.dispatchEvent(new Event("hp-notifications"));
    }
    const href = describe(n, t).href;
    if (href) router.push(href);
    else reload();
  }

  async function readAll() {
    try {
      await notificationsApi.readAll();
      window.dispatchEvent(new Event("hp-notifications"));
      reload();
    } catch (e) {
      message.error((e as Error).message);
    }
  }

  return (
    <Card
      title={<Space><BellOutlined />{t("notif.title")}{!!data?.unread && <Badge count={data.unread} overflowCount={999} />}</Space>}
      extra={
        <Space wrap>
          <Segmented
            value={filter}
            onChange={(v) => { setFilter(v as "all" | "unread"); toFirst(); }}
            options={[{ value: "all", label: t("notif.all") }, { value: "unread", label: t("notif.unread") }]}
          />
          <Button icon={<CheckOutlined />} disabled={!data?.unread} onClick={readAll}>{t("notif.markAllRead")}</Button>
          <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>{t("common.refresh")}</Button>
        </Space>
      }
    >
      {loading && !data ? (
        <SkelList rows={8} />
      ) : (
      <List
        loading={false}
        dataSource={data?.items}
        locale={{ emptyText: t(filter === "unread" ? "notif.emptyUnread" : "notif.empty") }}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          onChange: (p, s) => setPaging({ page: s !== size ? 1 : p, size: s }),
        }}
        renderItem={(n) => {
          const d = describe(n, t);
          return (
            <List.Item
              style={{ cursor: "pointer" }}
              onClick={() => open(n)}
              extra={<Typography.Text type="secondary">{dayjs(n.createdAt).format("YYYY-MM-DD HH:mm")}</Typography.Text>}
            >
              <List.Item.Meta
                avatar={<Badge dot={!n.read}><BellOutlined style={{ fontSize: 18, color: n.read ? "var(--hp-text-4)" : "var(--hp-link)" }} /></Badge>}
                title={<Typography.Text strong={!n.read} type={n.read ? "secondary" : undefined}>{d.title}</Typography.Text>}
                description={d.text}
              />
            </List.Item>
          );
        }}
      />
      )}
    </Card>
  );
}
