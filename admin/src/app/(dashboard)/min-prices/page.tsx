"use client";

import { Alert, Card, Tabs, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { DecideButtons, ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { minPricesApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { MinPriceRequest, PriceRequestStatus } from "@/lib/types";

/** Admin website: shops' requests to change a product's minimum price. Approved requests leave the queue. */
export default function MinPricesPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [status, setStatus] = useState<PriceRequestStatus>("SUBMITTED");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => minPricesApi.list({ status, page, size }), [status, page, size]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<MinPriceRequest> = [
    {
      title: t("queue.product"),
      render: (_, r) => (
        <>
          <div>{r.productName}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{r.productNo}</Typography.Text>
        </>
      ),
    },
    { title: t("common.shop"), width: 80, render: (_, r) => <ShopLink id={r.shopId} /> },
    { title: t("minPrice.current"), width: 130, align: "right", render: (_, r) => money(r.currentMin) },
    { title: t("minPrice.requested"), width: 120, align: "right", render: (_, r) => <Typography.Text strong>{money(r.price)}</Typography.Text> },
    {
      title: t("minPrice.reason"),
      render: (_, r) => (
        <Typography.Paragraph style={{ margin: 0 }} ellipsis={{ rows: 2, expandable: true, symbol: "more" }}>
          {r.reason || "—"}
        </Typography.Paragraph>
      ),
    },
    { title: t("queue.requestedAt"), width: 150, render: (_, r) => dateTime(r.requestedAt) },
    {
      title: t("common.status"),
      width: 180,
      render: (_, r) => (
        <>
          <StatusTag value={r.status} />
          {r.rejectReason && <Typography.Paragraph type="secondary" style={{ margin: 0, fontSize: 12 }} ellipsis={{ rows: 2, tooltip: r.rejectReason }}>{r.rejectReason}</Typography.Paragraph>}
        </>
      ),
    },
    {
      title: t("common.actions"),
      width: 170,
      fixed: "right",
      render: (_, r) =>
        can("services:moderate") && r.status === "SUBMITTED" && (
          <DecideButtons name={r.productName} reasonRequired={false} decide={(ok, reason) => minPricesApi.decide(r.id, ok, reason)} onDone={reload} />
        ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("minPrice.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={status}
        onChange={(k) => { setStatus(k as PriceRequestStatus); toFirst(); }}
        items={(["SUBMITTED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <HpTable<MinPriceRequest>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1200 }}
      />
    </Card>
  );
}
