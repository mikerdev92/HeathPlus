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
import { classProductsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { ClassProduct, ClassProductStatus } from "@/lib/types";

/** Admin website: products shops put into classification services, approved before they show in the app. */
export default function ClassificationPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [status, setStatus] = useState<ClassProductStatus>("SUBMITTED");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => classProductsApi.list({ status, page, size }), [status, page, size]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<ClassProduct> = [
    {
      title: t("queue.product"),
      render: (_, c) => (
        <>
          <div>{c.productName}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>{c.productNo}</Typography.Text>
        </>
      ),
    },
    { title: t("classes.classification"), width: 220, dataIndex: "classification" },
    { title: t("common.shop"), width: 80, render: (_, c) => <ShopLink id={c.shopId} /> },
    { title: t("classes.addedAt"), width: 150, render: (_, c) => dateTime(c.addedAt) },
    {
      title: t("common.status"),
      width: 200,
      render: (_, c) => (
        <>
          <StatusTag value={c.status} />
          {c.rejectReason && <Typography.Paragraph type="secondary" style={{ margin: 0, fontSize: 12 }} ellipsis={{ rows: 2, tooltip: c.rejectReason }}>{c.rejectReason}</Typography.Paragraph>}
        </>
      ),
    },
    {
      title: t("common.actions"),
      width: 170,
      fixed: "right",
      render: (_, c) =>
        can("services:moderate") && c.status === "SUBMITTED" && (
          <DecideButtons name={c.productName} decide={(ok, reason) => classProductsApi.decide(c.id, ok, reason)} onDone={reload} />
        ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("classes.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={status}
        onChange={(k) => { setStatus(k as ClassProductStatus); toFirst(); }}
        items={(["SUBMITTED", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <HpTable<ClassProduct>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1000 }}
      />
    </Card>
  );
}
