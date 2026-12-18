"use client";

import { DownloadOutlined, LineChartOutlined, ReloadOutlined } from "@ant-design/icons";
import { App, Button, Card, Col, Input, Row, Select, Space, Statistic, Tooltip, Typography } from "antd";
import { HpTable, SkelBox } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import Link from "next/link";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { RangeFilter } from "@/components/RangeFilter";
import { StatusTag } from "@/components/StatusTag";
import { money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { statsApi } from "@/lib/api";
import type { RangeQuery, ShopStatsRow, ShopStatsSort, ShopStatus } from "@/lib/types";

const STATUSES: ShopStatus[] = ["ACTIVE", "SUSPENDED", "CLOSED"];
const SORT_OF: Record<string, ShopStatsSort> = {
  name: "NAME", submitted: "SUBMITTED", items: "ITEMS", completed: "COMPLETED", canceled: "CANCELED",
  cancelRate: "CANCEL_RATE", turnover: "TURNOVER", avgOrder: "AVG_ORDER", deliveryFees: "DELIVERY_FEES",
};
const pct = (v: number) => `${(v * 100).toFixed(1)}%`;

/** Quotes a CSV cell when needed; a leading = + - @ is escaped so spreadsheets do not run it as a formula. */
function cell(v: string | number): string {
  let s = String(v);
  if (typeof v === "string" && /^[=+\-@]/.test(s)) s = `'${s}`;
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}

export default function ShopStatsPage() {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [range, setRange] = useState<RangeQuery>({ range: "LAST_30_DAYS" });
  const [q, setQ] = useState("");
  const [status, setStatus] = useState<ShopStatus>();
  const [sort, setSort] = useState<{ field: ShopStatsSort; asc: boolean }>({ field: "TURNOVER", asc: false });
  const { page, size, setPaging, toFirst } = usePaging();
  const [exporting, setExporting] = useState(false);

  const query = { ...range, q: q || undefined, status, sort: sort.field, asc: sort.asc };
  const { data, loading, error, reload } = useRemote(
    () => statsApi.shops({ ...query, page, size }),
    [range.range, range.from, range.to, q, status, sort, page, size],
  );

  async function exportCsv() {
    setExporting(true);
    try {
      const rows: ShopStatsRow[] = [];
      for (let p = 1; ; p++) {
        const r = await statsApi.shops({ ...query, page: p, size: 500 });
        rows.push(...r.items);
        if (rows.length >= r.total || r.items.length === 0) break;
      }
      const head = ["ID", t("shops.name"), t("common.status"), t("dashboard.submitted"), t("stats.itemsCol"), t("dashboard.completed"),
        t("dashboard.canceled"), t("stats.cancelRate"), t("dashboard.turnover"), t("stats.avgOrder"), t("dashboard.deliveryFee")];
      const lines = rows.map((r) => [r.shopId, r.name, t(`status.${r.status}` as never) || r.status, r.submitted, r.items, r.completed,
        r.canceled, pct(r.cancelRate), r.turnover.toFixed(2), r.avgOrder.toFixed(2), r.deliveryFees.toFixed(2)].map(cell).join(","));
      const period = data ? `${data.periodStart}_${data.periodEnd}` : range.range;
      // BOM so Excel opens the Chinese names as UTF-8.
      const blob = new Blob(["﻿" + [head.map(cell).join(","), ...lines].join("\r\n")], { type: "text/csv;charset=utf-8" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = `shop-stats_${period}.csv`;
      a.click();
      URL.revokeObjectURL(a.href);
    } catch (e) {
      message.error((e as Error).message);
    } finally {
      setExporting(false);
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const so = (field: ShopStatsSort) => (sort.field === field ? (sort.asc ? "ascend" : "descend") : null);
  const columns: ColumnsType<ShopStatsRow> = [
    { title: "ID", dataIndex: "shopId", width: 64 },
    { title: t("shops.name"), dataIndex: "name", key: "name", sorter: true, sortOrder: so("NAME"), ellipsis: true, render: (v, r) => <Link href={`/shops/${r.shopId}?tab=stats`}>{v}</Link> },
    { title: t("common.status"), dataIndex: "status", width: 110, render: (v) => <StatusTag value={v} /> },
    { title: t("dashboard.submitted"), dataIndex: "submitted", key: "submitted", width: 100, align: "right", sorter: true, sortOrder: so("SUBMITTED") },
    { title: t("stats.itemsCol"), dataIndex: "items", key: "items", width: 90, align: "right", sorter: true, sortOrder: so("ITEMS") },
    { title: t("dashboard.completed"), dataIndex: "completed", key: "completed", width: 100, align: "right", sorter: true, sortOrder: so("COMPLETED") },
    { title: t("dashboard.canceled"), dataIndex: "canceled", key: "canceled", width: 100, align: "right", sorter: true, sortOrder: so("CANCELED") },
    {
      title: t("stats.cancelRate"), dataIndex: "cancelRate", key: "cancelRate", width: 110, align: "right", sorter: true, sortOrder: so("CANCEL_RATE"),
      render: (v: number, r) => <Typography.Text type={r.submitted >= 10 && v >= 0.15 ? "danger" : undefined}>{pct(v)}</Typography.Text>,
    },
    { title: t("dashboard.turnover"), dataIndex: "turnover", key: "turnover", width: 130, align: "right", sorter: true, sortOrder: so("TURNOVER"), render: money },
    { title: t("stats.avgOrder"), dataIndex: "avgOrder", key: "avgOrder", width: 120, align: "right", sorter: true, sortOrder: so("AVG_ORDER"), render: money },
    { title: t("dashboard.deliveryFee"), dataIndex: "deliveryFees", key: "deliveryFees", width: 120, align: "right", sorter: true, sortOrder: so("DELIVERY_FEES"), render: money },
    {
      key: "open", width: 56, fixed: "right",
      render: (_, r) => (
        <Tooltip title={t("stats.openShopStats")}>
          <Link href={`/shops/${r.shopId}?tab=stats`}><LineChartOutlined /></Link>
        </Tooltip>
      ),
    },
  ];

  const tot = data?.totals;
  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Space wrap style={{ justifyContent: "space-between", width: "100%" }}>
        <RangeFilter value={range} onChange={(r) => { setRange(r); toFirst(); }} />
        <Space>
          {data && <Typography.Text type="secondary">{data.periodStart === data.periodEnd ? data.periodStart : `${data.periodStart} – ${data.periodEnd}`}</Typography.Text>}
          <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>{t("common.refresh")}</Button>
        </Space>
      </Space>

      <Row gutter={[16, 16]}>
        {!data
          ? Array.from({ length: 6 }, (_, i) => (
              <Col key={i} xs={12} md={8} xl={4}>
                <div className="hp-skel-card">
                  <SkelBox width="50%" height={12} />
                  <div style={{ height: 12 }} />
                  <SkelBox width="70%" height={28} />
                </div>
              </Col>
            ))
          : [
              { title: t("stats.shopsCol"), value: tot?.shops ?? 0, foot: t("stats.activeOf", { n: tot?.activeShops ?? 0 }) },
              { title: t("dashboard.submitted"), value: tot?.submitted ?? 0, foot: t("dashboard.items", { n: (tot?.items ?? 0).toLocaleString() }) },
              { title: t("dashboard.completed"), value: tot?.completed ?? 0 },
              { title: t("dashboard.canceled"), value: tot?.canceled ?? 0, foot: tot?.submitted ? pct(tot.canceled / tot.submitted) : undefined },
              { title: t("dashboard.turnover"), value: money(tot?.turnover ?? 0) },
              { title: t("dashboard.deliveryFee"), value: money(tot?.deliveryFees ?? 0) },
            ].map((k) => (
              <Col key={k.title} xs={12} md={8} xl={4}>
                <Card size="small">
                  <Statistic title={k.title} value={k.value} />
                  {k.foot && <Typography.Text type="secondary">{k.foot}</Typography.Text>}
                </Card>
              </Col>
            ))}
      </Row>

      <Card
        title={t("nav.stats")}
        extra={
          <Space wrap>
            <Input.Search allowClear placeholder={t("stats.searchShop")} style={{ width: 220 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
            <Select<ShopStatus>
              allowClear
              placeholder={t("common.status")}
              style={{ width: 140 }}
              value={status}
              onChange={(v) => { setStatus(v); toFirst(); }}
              options={STATUSES.map((s) => ({ value: s, label: <StatusTag value={s} /> }))}
            />
            <Button icon={<DownloadOutlined />} loading={exporting} disabled={!data?.total} onClick={exportCsv}>{t("stats.exportCsv")}</Button>
          </Space>
        }
      >
        <HpTable<ShopStatsRow>
          rowKey="shopId"
          size="small"
          loading={loading}
          dataSource={data?.items}
          columns={columns}
          scroll={{ x: 1300 }}
          pagination={{ current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true, showTotal: (n) => t("common.total", { n }) }}
          onChange={(p, _f, s) => {
            const one = Array.isArray(s) ? s[0] : s;
            const field = one?.order ? SORT_OF[String(one.columnKey)] : undefined;
            const next = field ? { field, asc: one!.order === "ascend" } : { field: "TURNOVER" as ShopStatsSort, asc: false };
            if (next.field !== sort.field || next.asc !== sort.asc) { setSort(next); setPaging({ page: 1, size: p.pageSize ?? size }); }
            else setPaging({ page: p.current ?? 1, size: p.pageSize ?? size });
          }}
        />
      </Card>
    </Space>
  );
}
