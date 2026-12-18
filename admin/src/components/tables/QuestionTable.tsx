"use client";

import { Alert, App, Button, Input, Space, Tabs, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { BulkBar } from "@/components/BulkBar";
import { ErrorState } from "@/components/ErrorState";
import { ReasonModal } from "@/components/ReasonModal";
import { ShopLink } from "@/components/DecideButtons";
import { StatusTag } from "@/components/StatusTag";
import { bulkSummary, dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, questionsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { AdminQuestion, MessageReview } from "@/lib/types";

/** Administration Department queue: shopper questions reach the shop only after approval. */
export function QuestionTable() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message, modal } = App.useApp();
  const [review, setReview] = useState<MessageReview>("PENDING");
  const [q, setQ] = useState("");
  const { page, size, setPaging, toFirst } = usePaging();
  const [selected, setSelected] = useState<number[]>([]);
  const [rejecting, setRejecting] = useState<number[] | null>(null);
  const moderate = can("messages:moderate") && review === "PENDING";

  const { data, loading, error, reload } = useRemote(
    () => questionsApi.list({ review, q: q || undefined, page, size }),
    [review, q, page, size],
  );

  async function run(action: "approve" | "reject", ids: number[], reason?: string) {
    try {
      if (ids.length === 1) {
        await questionsApi.decide(ids[0], action === "approve", reason);
        message.success(t(action === "approve" ? "questions.approved" : "questions.rejected"));
      } else {
        const r = bulkSummary(await questionsApi.bulk(action, ids, reason));
        (r.failed ? message.warning : message.success)(t("common.bulkDone", r) + (r.firstError ? ` — ${r.firstError}` : ""));
      }
      setSelected([]);
      setRejecting(null);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
      throw e;
    }
  }

  const approveMany = (ids: number[]) =>
    modal.confirm({
      title: t("questions.approveConfirm", { n: ids.length }),
      okText: t("common.confirm"),
      cancelText: t("common.cancel"),
      onOk: () => run("approve", ids).catch(() => undefined),
    });

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<AdminQuestion> = [
    {
      title: t("questions.product"),
      width: 220,
      render: (_, r) => (
        <>
          <div>{r.productName}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            <ShopLink id={r.shopId} /> {r.shopName ?? ""}
          </Typography.Text>
        </>
      ),
    },
    { title: t("questions.asker"), dataIndex: "userName", width: 140 },
    {
      title: t("questions.text"),
      render: (_, r) => (
        <>
          <Typography.Paragraph style={{ margin: 0, whiteSpace: "pre-wrap" }} ellipsis={{ rows: 3, expandable: true, symbol: "more" }}>
            {r.content}
          </Typography.Paragraph>
          {r.rejectReason && <Typography.Text type="danger">{r.rejectReason}</Typography.Text>}
        </>
      ),
    },
    { title: t("common.status"), width: 110, render: (_, r) => <StatusTag value={r.review} /> },
    { title: t("questions.askedAt"), width: 160, render: (_, r) => dateTime(r.askedAt) },
    {
      title: t("common.actions"),
      width: 160,
      fixed: "right",
      render: (_, r) =>
        moderate && (
          <Space size={4}>
            <Button size="small" type="primary" onClick={() => run("approve", [r.id]).catch(() => undefined)}>
              {t("messages.approve")}
            </Button>
            <Button size="small" danger onClick={() => setRejecting([r.id])}>
              {t("messages.reject")}
            </Button>
          </Space>
        ),
    },
  ];

  return (
    <>
      <Alert type="info" showIcon message={t("questions.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={review}
        onChange={(k) => {
          setReview(k as MessageReview);
          setSelected([]);
          toFirst();
        }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <Input.Search
        allowClear
        placeholder={t("questions.search")}
        style={{ width: 280, marginBottom: 12 }}
        onSearch={(v) => {
          setQ(v.trim());
          toFirst();
        }}
      />
      {moderate && (
        <BulkBar count={selected.length} onClear={() => setSelected([])}>
          <Button size="small" type="primary" onClick={() => approveMany(selected)}>
            {t("messages.approve")}
          </Button>
          <Button size="small" danger onClick={() => setRejecting(selected)}>
            {t("messages.reject")}
          </Button>
        </BulkBar>
      )}
      <HpTable<AdminQuestion>
        rowKey="id"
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
      <ReasonModal
        open={!!rejecting}
        title={t("questions.rejectTitle", { n: rejecting?.length ?? 0 })}
        required
        onCancel={() => setRejecting(null)}
        onSubmit={(reason) => run("reject", rejecting ?? [], reason).catch(() => undefined)}
      />
    </>
  );
}
