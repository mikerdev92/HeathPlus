"use client";

import { BellOutlined, CheckOutlined } from "@ant-design/icons";
import { Badge, Button, Empty, List, Popover, Space, Typography } from "antd";
import { SkelList } from "@/components/skeletons";
import dayjs from "dayjs";
import relativeTime from "dayjs/plugin/relativeTime";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";
import { notificationsApi } from "@/lib/api";
import { describe } from "@/lib/notifications";
import type { AppNotification } from "@/lib/types";

dayjs.extend(relativeTime);

/** Polls the unread count every 30 s (and when the tab comes back); the newest notifications open under the bell. */
export function NotificationBell() {
  const { t } = useI18n();
  const router = useRouter();
  const [count, setCount] = useState(0);
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<AppNotification[] | null>(null);
  const [loading, setLoading] = useState(false);
  const latest = useRef<number | null>(null);

  const poll = useCallback(async () => {
    try {
      const u = await notificationsApi.unread();
      setCount(u.count);
      // Something new arrived while the list is open: show it.
      if (latest.current !== null && u.latestId !== latest.current) setItems(null);
      latest.current = u.latestId;
    } catch {
      // Optional; pages show their own errors.
    }
  }, []);

  useEffect(() => {
    poll();
    const id = window.setInterval(poll, 30_000);
    const onFocus = () => document.visibilityState === "visible" && poll();
    document.addEventListener("visibilitychange", onFocus);
    window.addEventListener("hp-notifications", poll);
    return () => {
      window.clearInterval(id);
      document.removeEventListener("visibilitychange", onFocus);
      window.removeEventListener("hp-notifications", poll);
    };
  }, [poll]);

  useEffect(() => {
    if (!open || items) return;
    setLoading(true);
    notificationsApi
      .list({ page: 1, size: 8 })
      .then((p) => { setItems(p.items); setCount(p.unread); })
      .catch(() => setItems([]))
      .finally(() => setLoading(false));
  }, [open, items]);

  async function openOne(n: AppNotification) {
    const d = describe(n, t);
    if (!n.read) {
      setItems((list) => list?.map((x) => (x.id === n.id ? { ...x, read: true } : x)) ?? null);
      notificationsApi.read(n.id).then((u) => setCount(u.count)).catch(() => undefined);
    }
    setOpen(false);
    if (d.href) router.push(d.href);
  }

  async function readAll() {
    const u = await notificationsApi.readAll();
    setCount(u.count);
    setItems((list) => list?.map((x) => ({ ...x, read: true })) ?? null);
    window.dispatchEvent(new Event("hp-notifications-read"));
  }

  const content = (
    <div style={{ width: 360 }}>
      <Space style={{ justifyContent: "space-between", width: "100%", marginBottom: 8 }}>
        <Typography.Text strong>{t("notif.title")}</Typography.Text>
        <Button size="small" type="link" icon={<CheckOutlined />} disabled={!count} onClick={readAll}>
          {t("notif.markAllRead")}
        </Button>
      </Space>
      {loading && !items ? (
        <SkelList rows={4} />
      ) : !items?.length ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t("notif.empty")} />
      ) : (
        <List
          size="small"
          dataSource={items}
          style={{ maxHeight: 420, overflowY: "auto" }}
          renderItem={(n) => {
            const d = describe(n, t);
            return (
              <List.Item style={{ cursor: "pointer", paddingInline: 8 }} onClick={() => openOne(n)}>
                <List.Item.Meta
                  avatar={<Badge dot={!n.read} offset={[-2, 6]}><BellOutlined style={{ fontSize: 16, color: n.read ? "var(--hp-text-4)" : "var(--hp-link)" }} /></Badge>}
                  title={<Typography.Text strong={!n.read} type={n.read ? "secondary" : undefined}>{d.title}</Typography.Text>}
                  description={
                    <>
                      <Typography.Paragraph type="secondary" ellipsis={{ rows: 2 }} style={{ marginBottom: 0 }}>{d.text}</Typography.Paragraph>
                      <Typography.Text type="secondary" style={{ fontSize: 12 }}>{dayjs(n.createdAt).fromNow()}</Typography.Text>
                    </>
                  }
                />
              </List.Item>
            );
          }}
        />
      )}
      <div style={{ textAlign: "center", borderTop: "1px solid var(--hp-split)", paddingTop: 8, marginTop: 8 }}>
        <Link href="/notifications" onClick={() => setOpen(false)}>{t("notif.viewAll")}</Link>
      </div>
    </div>
  );

  return (
    <Popover content={content} trigger="click" placement="bottomRight" open={open} onOpenChange={setOpen} arrow={false}>
      <Badge count={count} overflowCount={99} size="small">
        <Button type="text" icon={<BellOutlined />} aria-label={t("notif.title")} />
      </Badge>
    </Popover>
  );
}
