"use client";

import { Card, Col, Row, Statistic } from "antd";
import { useI18n } from "@/i18n/I18nProvider";

// TODO: replace placeholder values with an analytics endpoint (Application Insights / reporting service).
export default function DashboardPage() {
  const { t } = useI18n();
  const stats = [
    { title: t("dashboard.totalUsers"), value: 0 },
    { title: t("dashboard.activeToday"), value: 0 },
    { title: t("dashboard.translations"), value: 0 },
    { title: t("dashboard.p95"), value: 0, suffix: "ms" },
  ];
  return (
    <Row gutter={[16, 16]}>
      {stats.map((s) => (
        <Col key={s.title} xs={24} sm={12} xl={6}>
          <Card>
            <Statistic title={s.title} value={s.value} suffix={s.suffix} />
          </Card>
        </Col>
      ))}
    </Row>
  );
}
