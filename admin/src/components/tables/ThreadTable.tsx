"use client";

import { App, Button, Card, Drawer, Empty, Input, Select, Space, Tabs, Tag, Typography } from "antd";
import { HpTable, SkelList } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useCallback, useEffect, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, threadsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Message, Thread, ThreadChannel, ThreadStatus } from "@/lib/types";

const STATUSES: ThreadStatus[] = ["WAITING", "DISCUSSING", "MEASURES", "SOLVED", "COMPLETED"];
const CHANNELS: ThreadChannel[] = ["USERS", "ADMIN", "PETITION"];

/** Suggestion Box conversations of every shop (or of [shopId]); open one to read it and, in the Admin box, reply. */
export function ThreadTable({ shopId }: { shopId?: number }) {
  const { t } = useI18n();
  const [tab, setTab] = useState<ThreadStatus | "">("");
  const [channel, setChannel] = useState<ThreadChannel>();
  const [q, setQ] = useState("");
  const { page, size, setPaging, toFirst } = usePaging();
  const [open, setOpen] = useState<Thread | null>(null);

  const { data, loading, error, reload } = useRemote(
    () => threadsApi.list({ shopId, channel, status: tab || undefined, q: q || undefined, page, size }),
    [shopId, channel, tab, q, page, size],
  );
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Thread> = [
    {
      title: t("threads.title"),
      dataIndex: "title",
      render: (v, r) => (
        <Button type="link" style={{ padding: 0, height: "auto", whiteSpace: "normal", textAlign: "left" }} onClick={() => setOpen(r)}>
          {v}
        </Button>
      ),
    },
    { title: t("messages.channel"), dataIndex: "channel", width: 170, render: (c: ThreadChannel) => t(`messages.channel.${c}`) },
    ...(shopId ? [] : [{ title: t("common.shopId"), dataIndex: "shopId", width: 90 }]),
    { title: t("threads.counterpart"), dataIndex: "counterpartName", width: 160 },
    {
      title: t("threads.last"),
      render: (_, r) => (
        <Typography.Text ellipsis style={{ maxWidth: 280 }}>
          {r.lastSender === "SHOP" ? t("threads.me") : r.lastSenderName}: {r.summary}
        </Typography.Text>
      ),
    },
    { title: t("threads.count"), dataIndex: "messages", width: 90, align: "right" },
    { title: t("common.status"), dataIndex: "status", width: 120, render: (v) => <StatusTag value={v} /> },
    { title: t("common.updated"), dataIndex: "lastAt", width: 150, render: dateTime },
  ];

  return (
    <Card>
      <Tabs
        activeKey={tab}
        onChange={(k) => {
          setTab(k as ThreadStatus | "");
          toFirst();
        }}
        items={(["", ...STATUSES] as const).map((s) => ({ key: s, label: `${s ? t(`status.${s}`) : t("common.all")} (${data?.counts[s || "ALL"] ?? 0})` }))}
      />
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search allowClear placeholder={t("threads.search")} style={{ width: 280 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
        <Select<ThreadChannel>
          allowClear
          placeholder={t("messages.channel")}
          style={{ width: 200 }}
          value={channel}
          onChange={(v) => { setChannel(v); toFirst(); }}
          options={CHANNELS.map((c) => ({ value: c, label: t(`messages.channel.${c}`) }))}
        />
      </Space>
      <HpTable<Thread>
        rowKey="id"
        columns={columns}
        dataSource={data?.page.items}
        loading={loading}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.page.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1100 }}
      />
      <ChatDrawer thread={open} onClose={() => setOpen(null)} onChanged={reload} />
    </Card>
  );
}

const PAGE = 30;

function ChatDrawer({ thread, onClose, onChanged }: { thread: Thread | null; onClose: () => void; onChanged: () => void }) {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [items, setItems] = useState<Message[]>([]);
  const [loading, setLoading] = useState(false);
  const [more, setMore] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [text, setText] = useState("");
  const [sending, setSending] = useState(false);
  const [status, setStatus] = useState<ThreadStatus>();

  const load = useCallback(
    async (before?: number) => {
      if (!thread) return;
      setLoading(true);
      try {
        const page = await threadsApi.messages(thread.id, { before, limit: PAGE });
        setItems((old) => (before ? [...page, ...old] : page));
        setMore(page.length === PAGE);
        setError(null);
      } catch (e) {
        setError(e);
      } finally {
        setLoading(false);
      }
    },
    [thread],
  );

  useEffect(() => {
    setItems([]);
    setText("");
    setStatus(thread?.status);
    if (thread) load();
  }, [thread, load]);

  const canReply = thread?.channel === "ADMIN" && thread.status !== "COMPLETED" && can("threads:reply");

  async function send() {
    if (!thread || !text.trim()) return;
    setSending(true);
    try {
      const m = await threadsApi.reply(thread.id, text.trim());
      setItems((old) => [...old, m]);
      setText("");
      onChanged();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setSending(false);
    }
  }

  async function changeStatus(s: ThreadStatus) {
    if (!thread) return;
    try {
      await threadsApi.setStatus(thread.id, s);
      setStatus(s);
      message.success(t("common.saved"));
      onChanged();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  return (
    <Drawer
      open={thread !== null}
      onClose={onClose}
      width={560}
      title={thread?.title}
      destroyOnHidden
      extra={
        thread &&
        can("threads:reply") && (
          <Select<ThreadStatus>
            aria-label={t("threads.setStatus")}
            style={{ width: 150 }}
            value={status}
            onChange={changeStatus}
            options={STATUSES.map((s) => ({ value: s, label: t(`status.${s}`) }))}
          />
        )
      }
      footer={
        canReply ? (
          <Space.Compact style={{ width: "100%" }}>
            <Input.TextArea
              value={text}
              onChange={(e) => setText(e.target.value)}
              placeholder={t("threads.replyPh")}
              autoSize={{ minRows: 1, maxRows: 4 }}
              maxLength={2000}
              onPressEnter={(e) => {
                if (!e.shiftKey) {
                  e.preventDefault();
                  send();
                }
              }}
            />
            <Button type="primary" loading={sending} disabled={!text.trim()} onClick={send}>
              {t("threads.send")}
            </Button>
          </Space.Compact>
        ) : (
          <Typography.Text type="secondary">{t("threads.replyOnlyAdmin")}</Typography.Text>
        )
      }
    >
      {thread && (
        <Typography.Paragraph type="secondary">
          {t(`messages.channel.${thread.channel}`)} · {thread.counterpartName} · {t("common.shopId")} {thread.shopId}
        </Typography.Paragraph>
      )}
      {error ? (
        <ErrorState error={error} onRetry={() => load()} />
      ) : (
        <>
          {loading && !items.length ? (
            <SkelList rows={5} avatar={false} />
          ) : (
            <>
          {more && (
            <div style={{ textAlign: "center", marginBottom: 12 }}>
              <Button size="small" onClick={() => load(items[0]?.id)}>
                {t("threads.older")}
              </Button>
            </div>
          )}
          {!items.length && !loading && <Empty />}
          {items.map((m) => {
            const mine = m.sender === "SHOP";
            return (
              <div key={m.id} style={{ display: "flex", justifyContent: mine ? "flex-end" : "flex-start", marginBottom: 10 }}>
                <div style={{ maxWidth: "80%", background: mine ? "var(--hp-bubble-mine)" : "var(--hp-bubble)", borderRadius: 8, padding: "8px 12px" }}>
                  <div style={{ fontSize: 12, color: "var(--hp-text-3)" }}>
                    {mine ? t("threads.me") : m.senderName} · {dateTime(m.at)}
                  </div>
                  <div style={{ whiteSpace: "pre-wrap", wordBreak: "break-word" }}>{m.text}</div>
                  {m.review === "PENDING" && <Tag color="gold">{t("threads.pendingNote")}</Tag>}
                  {m.review === "REJECTED" && <Tag color="red">{t("threads.rejectedNote")}</Tag>}
                </div>
              </div>
            );
          })}
            </>
          )}
        </>
      )}
    </Drawer>
  );
}
