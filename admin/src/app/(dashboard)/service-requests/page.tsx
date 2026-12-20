"use client";

import { Alert, Button, Card, Input, Tabs, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { DecideButtons, ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { OrderDrawer } from "@/components/tables/OrderTable";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { SERVICE_REQUEST_KIND, changesApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { AdminChange, MessageReview } from "@/lib/types";

/** The order number a service request is about: its summary starts with it ("O10000895 ORDER_AWAIT_SERVICE"). */
function orderNumber(r: AdminChange): string {
  return r.summary?.split(" ")[0] || `#${r.entityId ?? ""}`;
}

/**
 * Service requests: a shop set an order to Awaiting Service. Approving accepts the order (when it is not yet) and
 * starts its delivery; rejecting leaves the order as it is. Kept apart from the other change requests.
 */
export default function ServiceRequestsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [review, setReview] = useState<MessageReview>("PENDING");
  const [q, setQ] = useState("");
  const [viewing, setViewing] = useState<number | null>(null);
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(
    () => changesApi.list({ review, kind: SERVICE_REQUEST_KIND, q: q || undefined, page, size }),
    [review, q, page, size],
  );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<AdminChange> = [
    {
      title: t("service.order"),
      width: 180,
      render: (_, r) =>
        r.entityId ? (
          <Button type="link" style={{ padding: 0 }} onClick={() => setViewing(r.entityId)}>
            {orderNumber(r)}
          </Button>
        ) : (
          orderNumber(r)
        ),
    },
    { title: t("common.shop"), width: 160, render: (_, r) => <ShopLink id={r.shopId} /> },
    { title: t("queue.requestedAt"), width: 160, render: (_, r) => dateTime(r.createdAt) },
    {
      title: t("common.status"),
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
      width: 260,
      fixed: "right",
      render: (_, r) => (
        <>
          {r.entityId && (
            <Button size="small" style={{ marginRight: 8 }} onClick={() => setViewing(r.entityId)}>
              {t("service.view")}
            </Button>
          )}
          {can("products:moderate") && r.review === "PENDING" && (
            <DecideButtons name={orderNumber(r)} decide={(ok, reason) => changesApi.decide(r.id, ok, reason)} onDone={reload} />
          )}
        </>
      ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("service.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={review}
        onChange={(k) => { setReview(k as MessageReview); toFirst(); }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <Input.Search allowClear placeholder={t("queue.search")} style={{ width: 280, marginBottom: 12 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
      <HpTable<AdminChange>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 900 }}
      />
      <OrderDrawer id={viewing} onClose={() => { setViewing(null); }} />
    </Card>
  );
}
