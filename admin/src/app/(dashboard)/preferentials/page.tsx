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
import { preferentialsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Preferential, PreferentialReview } from "@/lib/types";

/** Admin website: preferential entries (discount rate or bonus points) waiting for review. */
export default function PreferentialsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [review, setReview] = useState<PreferentialReview>("PENDING");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => preferentialsApi.list({ review, page, size }), [review, page, size]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Preferential> = [
    {
      title: t("queue.product"),
      render: (_, p) => (
        <>
          <div>{p.product.name}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{p.product.number}</Typography.Text>
        </>
      ),
    },
    { title: t("common.shop"), width: 80, render: (_, p) => <ShopLink id={p.product.shopId} /> },
    { title: t("pref.price"), width: 110, align: "right", render: (_, p) => money(p.price) },
    { title: t("pref.offer"), width: 130, render: (_, p) => t(`pref.type.${p.type}`, { v: p.value }) },
    { title: t("pref.period"), width: 200, render: (_, p) => `${p.start} → ${p.end}` },
    { title: t("queue.requestedAt"), width: 150, render: (_, p) => dateTime(p.addedAt) },
    {
      title: t("common.status"),
      width: 180,
      render: (_, p) => (
        <>
          <StatusTag value={review} />
          {p.rejectReason && <Typography.Paragraph type="secondary" style={{ margin: 0, fontSize: 12 }} ellipsis={{ rows: 2, tooltip: p.rejectReason }}>{p.rejectReason}</Typography.Paragraph>}
        </>
      ),
    },
    {
      title: t("common.actions"),
      width: 170,
      fixed: "right",
      render: (_, p) =>
        can("services:moderate") && review === "PENDING" && (
          <DecideButtons name={p.product.name} decide={(ok, reason) => preferentialsApi.decide(p.id, ok, reason)} onDone={reload} />
        ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("pref.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={review}
        onChange={(k) => { setReview(k as PreferentialReview); toFirst(); }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <HpTable<Preferential>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1150 }}
      />
    </Card>
  );
}
