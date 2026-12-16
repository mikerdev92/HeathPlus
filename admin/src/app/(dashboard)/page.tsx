"use client";

import { BarChartOutlined, ReloadOutlined } from "@ant-design/icons";
import { Alert, Button, Card, Col, Row, Skeleton, Space, Statistic, Table, Typography } from "antd";
import dayjs from "dayjs";
import Link from "next/link";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { RangeFilter } from "@/components/RangeFilter";
import { ShopPicker } from "@/components/ShopPicker";
import { StatsCharts } from "@/components/StatsCharts";
import { StatusTag } from "@/components/StatusTag";
import { money } from "@/components/format";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { dashboardApi } from "@/lib/api";
import type { RangeQuery, TopShop } from "@/lib/types";

const sum = (m: Record<string, number> | undefined, ...keys: string[]) => keys.reduce((s, k) => s + (m?.[k] ?? 0), 0);

export default function DashboardPage() {
  const { t } = useI18n();
  const [range, setRange] = useState<RangeQuery>({ range: "LAST_30_DAYS" });
  const [shopId, setShopId] = useState<number | null>(null);
  const { data, loading, error, reload } = useRemote(() => dashboardApi.get(range, shopId), [range.range, range.from, range.to, shopId]);

  const toolbar = (
    <Space wrap style={{ justifyContent: "space-between", width: "100%" }}>
      <Space wrap>
        <RangeFilter value={range} onChange={setRange} />
        <ShopPicker value={shopId} onChange={(id) => setShopId(id)} />
      </Space>
      <Space>
        {data && <Typography.Text type="secondary">{t("dashboard.generated", { at: dayjs(data.generatedAt).format("HH:mm:ss") })}</Typography.Text>}
        <Link href="/stats">
          <Button icon={<BarChartOutlined />}>{t("nav.stats")}</Button>
        </Link>
        <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>
          {t("common.refresh")}
        </Button>
      </Space>
    </Space>
  );

  if (error && !data) return <Space direction="vertical" size={16} style={{ width: "100%" }}>{toolbar}<ErrorState error={error} onRetry={reload} /></Space>;
  if (!data) return <Skeleton active paragraph={{ rows: 12 }} />;

  const shop = data.shop ?? null;
  const allShops = Object.values(data.shops).reduce((a, b) => a + b, 0);
  const allOrders = Object.values(data.orders).reduce((a, b) => a + b, 0);
  const kpis = [
    ...(shop ? [] : [{ title: t("dashboard.shops"), value: data.shops.ACTIVE ?? 0, foot: t("dashboard.shopsOf", { n: allShops }), href: "/shops" }]),
    { title: t("dashboard.selling"), value: data.listings.SELLING ?? 0, href: shop ? `/shops/${shop.id}?tab=listings` : "/listings" },
    {
      title: t("dashboard.ordersOpen"),
      value: sum(data.orders, "NOT_PROCESSED", "PAID", "ACCEPTED", "PROGRESSING", "REQUEST"),
      foot: t("dashboard.ordersAll", { n: allOrders.toLocaleString() }),
      href: shop ? `/shops/${shop.id}?tab=orders` : "/orders",
    },
    { title: t("dashboard.reviewQueue"), value: data.submissions.REVIEWING ?? 0, href: shop ? `/shops/${shop.id}?tab=review` : "/review", warn: true },
    { title: t("dashboard.reviewsPending"), value: data.reviews.UNDER_REVIEW ?? 0, href: shop ? `/shops/${shop.id}?tab=reviews` : "/reviews", warn: true },
    { title: t("dashboard.messagesPending"), value: data.pendingMessages, href: shop ? `/shops/${shop.id}?tab=threads` : "/messages", warn: true },
  ];

  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      {toolbar}
      {error && <Alert type="error" showIcon message={error.message} />}
      {shop && (
        <Alert
          type="info"
          showIcon
          message={
            <Space wrap>
              {t("stats.showingShop")}
              <Link href={`/shops/${shop.id}`}><Typography.Text strong>{shop.name}</Typography.Text></Link>
              <StatusTag value={shop.status} />
            </Space>
          }
          action={<Button size="small" onClick={() => setShopId(null)}>{t("stats.allShops")}</Button>}
        />
      )}

      <Row gutter={[16, 16]}>
        {kpis.map((k) => (
          <Col key={k.title} xs={24} sm={12} xl={shop ? 24 / 5 : 4}>
            <Link href={k.href}>
              <Card hoverable size="small">
                <Statistic title={k.title} value={k.value} valueStyle={k.warn && k.value > 0 ? { color: "#d46b08" } : undefined} />
                {k.foot && <Typography.Text type="secondary">{k.foot}</Typography.Text>}
              </Card>
            </Link>
          </Col>
        ))}
      </Row>

      <StatsCharts data={data} loading={loading} />

      {!shop && (
        <Card title={t("dashboard.topShops")} extra={<Link href="/stats">{t("stats.allShopsLink")}</Link>}>
          <Table<TopShop>
            rowKey="shopId"
            size="small"
            pagination={false}
            loading={loading}
            dataSource={data.topShops}
            onRow={(r) => ({ onClick: () => setShopId(r.shopId), style: { cursor: "pointer" } })}
            columns={[
              { title: "#", width: 50, render: (_, __, i) => i + 1 },
              { title: t("shops.name"), dataIndex: "name", render: (v, r) => <Link href={`/shops/${r.shopId}?tab=stats`} onClick={(e) => e.stopPropagation()}>{v}</Link> },
              { title: t("dashboard.orders"), dataIndex: "orders", align: "right" },
              { title: t("dashboard.turnover"), dataIndex: "turnover", align: "right", render: money },
            ]}
          />
          <Typography.Text type="secondary">{t("stats.rowHint")}</Typography.Text>
        </Card>
      )}
    </Space>
  );
}
