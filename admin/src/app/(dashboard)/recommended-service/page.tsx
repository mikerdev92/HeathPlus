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
import { recommendedApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { PreferentialReview, RecommendedRequest } from "@/lib/types";

/** Price per day of each position, as promotion-service charges it. */
const PER_DAY: Record<RecommendedRequest["position"], string> = { CHOICE_1: "1.8", CHOICE_2: "18.0" };

/** Admin website: the shops' Recommended service requests, each approved or rejected once. */
export default function RecommendedServicePage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [review, setReview] = useState<PreferentialReview>("PENDING");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => recommendedApi.list({ review, page, size }), [review, page, size]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<RecommendedRequest> = [
    {
      title: t("rec.position"),
      width: 170,
      render: (_, r) => t("rec.choice", { n: r.position === "CHOICE_2" ? 2 : 1, perDay: PER_DAY[r.position] }),
    },
    { title: t("common.shop"), width: 80, render: (_, r) => <ShopLink id={r.shopId} /> },
    {
      title: t("pref.period"),
      width: 210,
      render: (_, r) => (
        <>
          <div>{`${r.start} → ${r.end}`}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{t("rec.days", { n: r.days })}</Typography.Text>
        </>
      ),
    },
    {
      title: t("rec.products"),
      render: (_, r) => (
        <Typography.Paragraph style={{ margin: 0 }} ellipsis={{ rows: 2, tooltip: r.productNumbers.join(", ") }}>
          {r.productNumbers.join(", ")}
        </Typography.Paragraph>
      ),
    },
    { title: t("rec.amount"), width: 110, align: "right", render: (_, r) => money(r.amount) },
    { title: t("queue.requestedAt"), width: 150, render: (_, r) => dateTime(r.requestedAt) },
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
        can("services:moderate") && r.review === "PENDING" && (
          <DecideButtons
            name={t("rec.choice", { n: r.position === "CHOICE_2" ? 2 : 1, perDay: PER_DAY[r.position] })}
            decide={(ok, reason) => recommendedApi.decide(r.id, ok, reason)}
            onDone={reload}
          />
        ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("rec.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={review}
        onChange={(k) => { setReview(k as PreferentialReview); toFirst(); }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <HpTable<RecommendedRequest>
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
