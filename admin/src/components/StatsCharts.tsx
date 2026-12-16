"use client";

import { Card, Col, Row, Statistic } from "antd";
import { BarChart, LineChart } from "@/components/Charts";
import { money } from "@/components/format";
import { useI18n } from "@/i18n/I18nProvider";
import type { PlatformDashboard } from "@/lib/types";

/** Orders and sales charts with their totals, for the platform or one shop. */
export function StatsCharts({ data, loading }: { data: PlatformDashboard; loading: boolean }) {
  const { t } = useI18n();
  const o = data.orderStats;
  const s = data.salesStats;
  const period = o.periodStart === o.periodEnd ? o.periodStart : `${o.periodStart} – ${o.periodEnd}`;
  const per = t(`stats.per.${data.granularity ?? "DAY"}`);
  const cancelRate = o.submitted.orders ? (o.canceled.orders / o.submitted.orders) * 100 : 0;
  return (
    <Row gutter={[16, 16]}>
      <Col xs={24} xl={12}>
        <Card title={`${t("dashboard.ordersChart")} · ${per}`} extra={period} loading={loading}>
          <BarChart
            labels={o.points.map((p) => p.label)}
            series={[
              { name: t("dashboard.submitted"), color: "#0b7a75", values: o.points.map((p) => p.submitted) },
              { name: t("dashboard.completed"), color: "#52c41a", values: o.points.map((p) => p.completed) },
              { name: t("dashboard.canceled"), color: "#ff7875", values: o.points.map((p) => p.canceled) },
            ]}
          />
          <Row gutter={16} style={{ marginTop: 12 }}>
            <Col xs={12} md={6}><Statistic title={t("dashboard.submitted")} value={o.submitted.orders} suffix={<small>{t("dashboard.items", { n: o.submitted.products.toLocaleString() })}</small>} /></Col>
            <Col xs={12} md={6}><Statistic title={t("dashboard.completed")} value={o.completed.orders} /></Col>
            <Col xs={12} md={6}><Statistic title={t("dashboard.canceled")} value={o.canceled.orders} suffix={<small>{cancelRate.toFixed(1)}%</small>} /></Col>
            <Col xs={12} md={6}><Statistic title={t("dashboard.deliveryFee")} value={money(o.deliveryFee)} /></Col>
          </Row>
        </Card>
      </Col>
      <Col xs={24} xl={12}>
        <Card title={`${t("dashboard.salesChart")} · ${per}`} extra={period} loading={loading}>
          <LineChart labels={s.points.map((p) => p.label)} series={{ name: t("dashboard.turnover"), color: "#1677ff", values: s.points.map((p) => Number(p.amount)) }} />
          <Row gutter={16} style={{ marginTop: 12 }}>
            <Col xs={12} md={8}><Statistic title={t("dashboard.turnover")} value={money(s.turnover)} /></Col>
            <Col xs={12} md={8}><Statistic title={t("dashboard.orders")} value={s.orders} /></Col>
            <Col xs={12} md={8}><Statistic title={t("stats.avgOrder")} value={money(s.orders ? Number(s.turnover) / s.orders : 0)} /></Col>
          </Row>
        </Card>
      </Col>
    </Row>
  );
}
