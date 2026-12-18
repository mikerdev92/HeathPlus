"use client";

import { ReloadOutlined } from "@ant-design/icons";
import { Alert, Button, Card, Col, Row, Space, Statistic, Tag, Typography } from "antd";
import { HpTable, SkelDashboard } from "@/components/skeletons";
import { ErrorState } from "@/components/ErrorState";
import { dateTime, money } from "@/components/format";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { shopsApi } from "@/lib/api";
import type { ShopConsignor } from "@/lib/types";

/**
 * The shop page's Warehouse tab, read only: stock figures, goods and returns waiting, and the shop's consignors with
 * what they are owed. Shop staff run all of it in the app.
 */
export function ShopWarehousePanel({ shopId }: { shopId: number }) {
  const { t } = useI18n();
  const { data, loading, error, reload } = useRemote(() => shopsApi.warehouse(shopId), [shopId]);
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  if (!data) return <SkelDashboard />;
  const { storage: s, consignment: c } = data;
  const tile = (title: string, value: number | string, color?: string) => (
    <Col xs={12} md={6}>
      <Card size="small">
        <Statistic title={title} value={value} valueStyle={color ? { color } : undefined} />
      </Card>
    </Col>
  );
  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Space style={{ justifyContent: "space-between", width: "100%" }}>
        <Typography.Text type="secondary">{t("wh.readOnly")}</Typography.Text>
        <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>{t("common.refresh")}</Button>
      </Space>
      {error && <Alert type="error" showIcon message={error.message} />}
      <Typography.Title level={5} style={{ margin: 0 }}>{t("wh.stock")}</Typography.Title>
      <Row gutter={[12, 12]}>
        {tile(t("wh.products"), s.products)}
        {tile(t("wh.units"), s.totalUnits)}
        {tile(t("wh.low", { n: s.lowThreshold }), s.lowStock, s.lowStock ? "#d48806" : undefined)}
        {tile(t("wh.out"), s.outOfStock, s.outOfStock ? "#cf1322" : undefined)}
        {tile(t("wh.pendingReceipts"), s.pendingReceipts)}
        {tile(t("wh.pendingReturns"), s.returnsManaged ? s.pendingReturns : t("wh.returnsOff"))}
      </Row>
      <Typography.Title level={5} style={{ margin: 0 }}>{t("wh.consignment")}</Typography.Title>
      <Row gutter={[12, 12]}>
        {tile(t("wh.consignors"), c.consignors)}
        {tile(t("wh.consignedProducts"), c.products)}
        {tile(t("wh.pendingRequests"), c.pendingInventory + c.pendingPrice + c.pendingPayment)}
        {tile(t("wh.owed"), money(c.owed), c.owed > 0 ? "#cf1322" : undefined)}
      </Row>
      <HpTable<ShopConsignor>
        rowKey="id"
        size="small"
        dataSource={data.consignors}
        pagination={data.consignors.length > 20 ? { pageSize: 20 } : false}
        scroll={{ x: 800 }}
        locale={{ emptyText: t("wh.noConsignors") }}
        columns={[
          { title: t("wh.name"), dataIndex: "name", ellipsis: true },
          { title: "Net ID", dataIndex: "username" },
          { title: t("wh.phone"), dataIndex: "phone", render: (v) => v ?? "-" },
          { title: t("wh.commission"), dataIndex: "commissionRate", align: "right", render: (v: number) => `${Number(v).toFixed(2)}%` },
          { title: t("wh.consignedProducts"), dataIndex: "products", align: "right" },
          { title: t("wh.owed"), dataIndex: "balance", align: "right", render: (v: number) => money(v) },
          {
            title: t("common.status"),
            dataIndex: "status",
            render: (v: string) => <Tag color={v === "ACTIVE" ? "green" : "default"}>{t(v === "ACTIVE" ? "wh.active" : "wh.paused")}</Tag>,
          },
          { title: t("common.created"), dataIndex: "createdAt", render: (v: string) => dateTime(v) },
        ]}
      />
    </Space>
  );
}
