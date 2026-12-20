"use client";

import { Alert, Card, Tabs, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { DecideButtons, ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { SERVICE_REQUEST_KIND, changesApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { AdminChange, MessageReview } from "@/lib/types";

/** Shop add / change / delete requests. Approve applies the original action; reject leaves live data unchanged. */
export default function ChangesPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [review, setReview] = useState<MessageReview>("PENDING");
  const { page, size, setPaging, toFirst } = usePaging();
  // Order service requests (Awaiting Service) are handled on their own page.
  const { data, loading, error, reload } = useRemote(
    () => changesApi.list({ review, exceptKind: SERVICE_REQUEST_KIND, page, size }),
    [review, page, size],
  );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<AdminChange> = [
    {
      title: t("changes.kind"),
      width: 200,
      render: (_, r) => {
        const key = `changes.kind.${r.kind}` as MessageKey;
        const label = t(key);
        return <Typography.Text>{label === key ? r.kind : label}</Typography.Text>;
      },
    },
    { title: t("common.shop"), width: 80, render: (_, r) => <ShopLink id={r.shopId} /> },
    {
      title: t("changes.summary"),
      render: (_, r) => (
        <>
          <Typography.Paragraph style={{ margin: 0 }} ellipsis={{ rows: 2, expandable: true, symbol: "more" }}>
            {r.summary || "—"}
          </Typography.Paragraph>
          {payloadText(r.payload) && (
            <Typography.Paragraph type="secondary" style={{ margin: "4px 0 0", fontSize: 12 }} ellipsis={{ rows: 4, expandable: true, symbol: "more" }}>
              {payloadText(r.payload)}
            </Typography.Paragraph>
          )}
        </>
      ),
    },
    { title: t("queue.requestedAt"), width: 150, render: (_, r) => dateTime(r.createdAt) },
    {
      title: t("common.status"),
      width: 180,
      render: (_, r) => (
        <>
          <StatusTag value={r.review} />
          {r.rejectReason && (
            <Typography.Paragraph type="secondary" style={{ margin: 0, fontSize: 12 }} ellipsis={{ rows: 2, tooltip: r.rejectReason }}>
              {r.rejectReason}
            </Typography.Paragraph>
          )}
        </>
      ),
    },
    {
      title: t("common.actions"),
      width: 170,
      fixed: "right",
      render: (_, r) =>
        can("products:moderate") && r.review === "PENDING" && (
          <DecideButtons name={r.summary || r.kind} decide={(ok, reason) => changesApi.decide(r.id, ok, reason)} onDone={reload} />
        ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("changes.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={review}
        onChange={(k) => { setReview(k as MessageReview); toFirst(); }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <HpTable<AdminChange>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1100 }}
      />
    </Card>
  );
}

const PAYLOAD_FIELDS = [
  "currency", "priceNumber", "priceApprovalNumber", "priceApprovalDate", "price", "stock",
  "additionalInfo", "recommended", "noDuplication", "collateralDate", "minBuyCount", "searchWords",
  "reason", "name", "phone",
] as const;

function payloadText(payload: Record<string, unknown> | null | undefined): string {
  if (!payload) return "";
  const lines = PAYLOAD_FIELDS.flatMap((k) => {
    const v = payload[k];
    if (v == null || v === "") return [];
    return [`${k}: ${typeof v === "object" ? JSON.stringify(v) : String(v)}`];
  });
  return lines.join(" · ");
}
