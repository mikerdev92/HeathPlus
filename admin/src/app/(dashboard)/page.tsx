"use client";

import { ReloadOutlined } from "@ant-design/icons";
import { Button, Card, Col, Row, Segmented, Skeleton, Space, Statistic, Table, Typography } from "antd";
import dayjs from "dayjs";
import Link from "next/link";
import { useState } from "react";
import { BarChart, LineChart } from "@/components/Charts";
import { ErrorState } from "@/components/ErrorState";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { dashboardApi } from "@/lib/api";
import type { DateRange, TopShop } from "@/lib/types";

const RANGES: DateRange[] = ["TODAY", "LAST_7_DAYS", "THIS_WEEK", "THIS_MONTH", "LAST_30_DAYS"];
const sum = (m: Record<string, number> | undefined, ...keys: string[]) => keys.reduce((s, k) => s + (m?.[k] ?? 0), 0);
const money = (v: number) => `¥${Number(v).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;

export default function DashboardPage() {
  const { t } = useI18n();
  const [range, setRange] = useState<DateRange>("LAST_30_DAYS");
  const { data, loading, error, reload } = useRemote(() => dashboardApi.get(range), [range]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  if (!data) return <Skeleton active paragraph={{ rows: 12 }} />;

  const allShops = Object.values(data.shops).reduce((a, b) => a + b, 0);
  const allOrders = Object.values(data.orders).reduce((a, b) => a + b, 0);
  const kpis = [
    { title: t("dashboard.shops"), value: data.shops.ACTIVE ?? 0, foot: t("dashboard.shopsOf", { n: allShops }), href: "/shops" },
    { title: t("dashboard.selling"), value: data.listings.SELLING ?? 0, href: "/listings" },
    {
      title: t("dashboard.ordersOpen"),
      value: sum(data.orders, "NOT_PROCESSED", "PAID", "ACCEPTED", "PROGRESSING", "REQUEST"),
      foot: t("dashboard.ordersAll", { n: allOrders.toLocaleString() }),
      href: "/orders",
    },
    { title: t("dashboard.reviewQueue"), value: data.submissions.REVIEWING ?? 0, href: "/review", warn: true },
    { title: t("dashboard.reviewsPending"), value: data.reviews.UNDER_REVIEW ?? 0, href: "/reviews", warn: true },
    { title: t("dashboard.messagesPending"), value: data.pendingMessages, href: "/messages", warn: true },
  ];
  const o = data.orderStats;
  const s = data.salesStats;

  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Space wrap style={{ justifyContent: "space-between", width: "100%" }}>
        <Segmented<DateRange> value={range} onChange={setRange} options={RANGES.map((r) => ({ value: r, label: t(`range.${r}`) }))} />
        <Space>
          <Typography.Text type="secondary">{t("dashboard.generated", { at: dayjs(data.generatedAt).format("HH:mm:ss") })}</Typography.Text>
          <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>
            {t("common.refresh")}
          </Button>
        </Space>
      </Space>

      <Row gutter={[16, 16]}>
        {kpis.map((k) => (
          <Col key={k.title} xs={24} sm={12} xl={4}>
            <Link href={k.href}>
              <Card hoverable size="small">
                <Statistic title={k.title} value={k.value} valueStyle={k.warn && k.value > 0 ? { color: "#d46b08" } : undefined} />
                {k.foot && <Typography.Text type="secondary">{k.foot}</Typography.Text>}
              </Card>
            </Link>
          </Col>
        ))}
      </Row>

      <Row gutter={[16, 16]}>
        <Col xs={24} xl={12}>
          <Card title={t("dashboard.ordersChart")} extra={`${o.periodStart} – ${o.periodEnd}`} loading={loading}>
            <BarChart
              labels={o.points.map((p) => p.label)}
              series={[
                { name: t("dashboard.submitted"), color: "#0b7a75", values: o.points.map((p) => p.submitted) },
                { name: t("dashboard.completed"), color: "#52c41a", values: o.points.map((p) => p.completed) },
                { name: t("dashboard.canceled"), color: "#ff7875", values: o.points.map((p) => p.canceled) },
              ]}
            />
            <Row gutter={16} style={{ marginTop: 12 }}>
              <Col span={6}><Statistic title={t("dashboard.submitted")} value={o.submitted.orders} suffix={<small>{t("dashboard.items", { n: o.submitted.products })}</small>} /></Col>
              <Col span={6}><Statistic title={t("dashboard.completed")} value={o.completed.orders} /></Col>
              <Col span={6}><Statistic title={t("dashboard.canceled")} value={o.canceled.orders} /></Col>
              <Col span={6}><Statistic title={t("dashboard.deliveryFee")} value={money(o.deliveryFee)} /></Col>
            </Row>
          </Card>
        </Col>
        <Col xs={24} xl={12}>
          <Card title={t("dashboard.salesChart")} extra={`${s.periodStart} – ${s.periodEnd}`} loading={loading}>
            <LineChart labels={s.points.map((p) => p.label)} series={{ name: t("dashboard.turnover"), color: "#1677ff", values: s.points.map((p) => Number(p.amount)) }} />
            <Row gutter={16} style={{ marginTop: 12 }}>
              <Col span={12}><Statistic title={t("dashboard.turnover")} value={money(s.turnover)} /></Col>
              <Col span={12}><Statistic title={t("dashboard.orders")} value={s.orders} /></Col>
            </Row>
          </Card>
        </Col>
      </Row>

      <Card title={t("dashboard.topShops")}>
        <Table<TopShop>
          rowKey="shopId"
          size="small"
          pagination={false}
          loading={loading}
          dataSource={data.topShops}
          columns={[
            { title: "#", width: 50, render: (_, __, i) => i + 1 },
            { title: t("shops.name"), dataIndex: "name", render: (v, r) => <Link href={`/shops/${r.shopId}`}>{v}</Link> },
            { title: t("dashboard.orders"), dataIndex: "orders", align: "right" },
            { title: t("dashboard.turnover"), dataIndex: "turnover", align: "right", render: money },
          ]}
        />
      </Card>
    </Space>
  );
}
