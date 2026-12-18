"use client";

import { ReloadOutlined } from "@ant-design/icons";
import { Button, Card, Progress, Space, Switch, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import dayjs from "dayjs";
import { useEffect, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { systemApi } from "@/lib/api";
import type { ServiceHealth } from "@/lib/types";

const na = (v: number | undefined, f: (n: number) => React.ReactNode = (n) => n) => (v === undefined || v < 0 ? "—" : f(v));

function uptime(s: number) {
  const d = Math.floor(s / 86400);
  const h = Math.floor((s % 86400) / 3600);
  const m = Math.floor((s % 3600) / 60);
  return d ? `${d}d ${h}h` : h ? `${h}h ${m}m` : `${m}m`;
}

export default function SystemPage() {
  const { t } = useI18n();
  const [auto, setAuto] = useState(true);
  const { data, loading, error, reload } = useRemote(() => systemApi.health(), []);

  useEffect(() => {
    if (!auto) return;
    const id = window.setInterval(reload, 10_000);
    return () => window.clearInterval(id);
  }, [auto, reload]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<ServiceHealth> = [
    { title: t("system.service"), dataIndex: "name", fixed: "left", width: 160 },
    { title: t("common.status"), dataIndex: "status", width: 110, render: (v) => <StatusTag value={v} /> },
    { title: t("system.latency"), dataIndex: "latencyMs", width: 110, align: "right", render: (v) => `${v} ms` },
    { title: t("system.cpu"), dataIndex: "cpu", width: 130, render: (v) => na(v, (n) => <Progress percent={Math.round(n * 100)} size="small" />) },
    {
      title: t("system.heap"),
      width: 160,
      render: (_, r) =>
        na(r.heapUsedMb, (u) => (
          <Progress percent={r.heapMaxMb && r.heapMaxMb > 0 ? Math.round((u / r.heapMaxMb) * 100) : 0} size="small" format={() => `${u}/${na(r.heapMaxMb)}`} />
        )),
    },
    { title: t("system.threads"), dataIndex: "threads", width: 90, align: "right", render: (v) => na(v) },
    { title: t("system.db"), width: 120, align: "right", render: (_, r) => na(r.dbActive, (a) => `${a} / ${na(r.dbMax)}`) },
    { title: t("system.requests"), dataIndex: "requests", width: 110, align: "right", render: (v) => na(v, (n) => n.toLocaleString()) },
    { title: t("system.avg"), dataIndex: "avgMs", width: 100, align: "right", render: (v) => na(v, (n) => n.toFixed(1)) },
    { title: t("system.max"), dataIndex: "maxMs", width: 100, align: "right", render: (v) => na(v, (n) => n.toFixed(0)) },
    { title: t("system.errors"), dataIndex: "serverErrors", width: 80, align: "right", render: (v) => na(v) },
    { title: t("system.uptime"), dataIndex: "uptimeS", width: 100, align: "right", render: (v) => na(v, uptime) },
  ];

  return (
    <Card
      title={t("nav.system")}
      extra={
        <Space>
          {data && <Typography.Text type="secondary">{t("system.checkedAt", { at: dayjs(data.checkedAt).format("HH:mm:ss") })}</Typography.Text>}
          <Switch checked={auto} onChange={setAuto} /> {t("system.autoRefresh")}
          <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>
            {t("common.refresh")}
          </Button>
        </Space>
      }
    >
      <Typography.Paragraph type="secondary">{t("system.hint")}</Typography.Paragraph>
      <HpTable<ServiceHealth> rowKey="name" columns={columns} dataSource={data?.services} pagination={false} loading={loading && !data} scroll={{ x: 1400 }} />
    </Card>
  );
}
