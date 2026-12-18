"use client";

import { Alert, App, Button, Card, Input, Popconfirm, Select, Space, Tabs, Typography } from "antd";
import { QuestionTable } from "@/components/tables/QuestionTable";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { BulkBar } from "@/components/BulkBar";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { bulkSummary, dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, messagesApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { MessageReview, QueueItem, ThreadChannel } from "@/lib/types";

/** The Administration Department's approval queue for Users ↔ Company and Petition box messages. */
export default function MessagesPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message, modal } = App.useApp();
  const [kind, setKind] = useState<"messages" | "questions">("messages");
  const [review, setReview] = useState<MessageReview>("PENDING");
  const [channel, setChannel] = useState<ThreadChannel>();
  const [q, setQ] = useState("");
  const { page, size, setPaging, toFirst } = usePaging();
  const [selected, setSelected] = useState<number[]>([]);
  const moderate = can("messages:moderate") && review === "PENDING";

  const { data, loading, error, reload } = useRemote(
    () => messagesApi.queue({ channel, review, q: q || undefined, page, size }),
    [channel, review, q, page, size],
  );

  async function run(action: "approve" | "reject", ids: number[]) {
    try {
      if (ids.length === 1) {
        await (action === "approve" ? messagesApi.approve(ids[0]) : messagesApi.reject(ids[0]));
        message.success(t("common.done"));
      } else {
        const r = bulkSummary(await messagesApi.bulk(action, ids));
        (r.failed ? message.warning : message.success)(t("common.bulkDone", r) + (r.firstError ? ` — ${r.firstError}` : ""));
      }
      setSelected([]);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  const confirmMany = (action: "approve" | "reject") =>
    modal.confirm({
      title: t(action === "approve" ? "messages.approveConfirm" : "messages.rejectConfirm", { n: selected.length }),
      okText: t("common.confirm"),
      cancelText: t("common.cancel"),
      okButtonProps: { danger: action === "reject" },
      onOk: () => run(action, selected),
    });

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<QueueItem> = [
    {
      title: t("messages.text"),
      render: (_, r) => (
        <Typography.Paragraph style={{ margin: 0, whiteSpace: "pre-wrap" }} ellipsis={{ rows: 3, expandable: true, symbol: "more" }}>
          {r.message.text}
        </Typography.Paragraph>
      ),
    },
    {
      title: t("messages.sender"),
      width: 150,
      render: (_, r) => (r.message.sender === "SHOP" ? `${t("messages.fromShop")}: ${r.shopName}` : r.message.senderName),
    },
    {
      title: t("messages.thread"),
      width: 240,
      render: (_, r) => (
        <>
          <div>{r.thread.title}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {t(`messages.channel.${r.thread.channel}`)} · {r.shopName}
          </Typography.Text>
        </>
      ),
    },
    { title: t("common.status"), width: 100, render: (_, r) => <StatusTag value={r.message.review} /> },
    { title: t("messages.sentAt"), width: 150, render: (_, r) => dateTime(r.message.at) },
    {
      title: t("common.actions"),
      width: 160,
      fixed: "right",
      render: (_, r) =>
        moderate && (
          <Space size={4}>
            <Button size="small" type="primary" onClick={() => run("approve", [r.message.id])}>
              {t("messages.approve")}
            </Button>
            <Popconfirm title={t("messages.rejectConfirm", { n: 1 })} okButtonProps={{ danger: true }} onConfirm={() => run("reject", [r.message.id])}>
              <Button size="small" danger>
                {t("messages.reject")}
              </Button>
            </Popconfirm>
          </Space>
        ),
    },
  ];

  return (
    <Card>
      <Tabs
        activeKey={kind}
        onChange={(k) => setKind(k as "messages" | "questions")}
        items={[
          { key: "messages", label: t("messages.channel.USERS") },
          { key: "questions", label: t("nav.questions") },
        ]}
        style={{ marginBottom: 8 }}
      />
      {kind === "questions" ? <QuestionTable /> : null}
      {kind === "messages" ? <Alert type="info" showIcon message={t("messages.queueHint")} style={{ marginBottom: 12 }} /> : null}
      {kind !== "messages" ? null : (
      <>
      <Tabs
        activeKey={review}
        onChange={(k) => {
          setReview(k as MessageReview);
          setSelected([]);
          toFirst();
        }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search allowClear placeholder={t("threads.search")} style={{ width: 280 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
        <Select<ThreadChannel>
          allowClear
          placeholder={t("messages.channel")}
          style={{ width: 200 }}
          value={channel}
          onChange={(v) => { setChannel(v); toFirst(); }}
          options={(["USERS", "PETITION"] as const).map((c) => ({ value: c, label: t(`messages.channel.${c}`) }))}
        />
      </Space>
      <BulkBar count={selected.length} onClear={() => setSelected([])}>
        <Button size="small" type="primary" onClick={() => confirmMany("approve")}>
          {t("messages.approve")}
        </Button>
        <Button size="small" danger onClick={() => confirmMany("reject")}>
          {t("messages.reject")}
        </Button>
      </BulkBar>
      <HpTable<QueueItem>
        rowKey={(r) => r.message.id}
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        rowSelection={moderate ? { selectedRowKeys: selected, onChange: (k) => setSelected(k as number[]) } : undefined}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1100 }}
      />
      </>
      )}
    </Card>
  );
}
