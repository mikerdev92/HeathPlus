"use client";

import { Button, Card, Dropdown, Input, Rate, Select, Space, Tag, Tooltip } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import Link from "next/link";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { ShopEditModal, ShopStatusModal, shopActionKey } from "@/components/ShopDialogs";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { shopsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Shop, ShopStatus } from "@/lib/types";

const STATUSES: ShopStatus[] = ["ACTIVE", "SUSPENDED", "CLOSED"];

export default function ShopsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [q, setQ] = useState("");
  const [status, setStatus] = useState<ShopStatus>();
  const [running, setRunning] = useState<"running" | "stopped">();
  const [sort, setSort] = useState<{ field: string; asc: boolean }>({ field: "id", asc: false });
  const { page, size, setPaging, toFirst } = usePaging();
  const [editing, setEditing] = useState<Shop | null>(null);
  const [changing, setChanging] = useState<{ shop: Shop; status: ShopStatus } | null>(null);

  const { data, loading, error, reload } = useRemote(
    () => shopsApi.list({ q: q || undefined, status, stopped: running === undefined ? undefined : running === "stopped", sort: sort.field, asc: sort.asc, page, size }),
    [q, status, running, sort, page, size],
  );
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Shop> = [
    { title: "ID", dataIndex: "id", width: 70, sorter: true },
    { title: t("shops.name"), dataIndex: "name", sorter: true, render: (v, s) => <Link href={`/shops/${s.id}`}>{v}</Link> },
    { title: t("shops.owner"), dataIndex: "ownerName", width: 120 },
    { title: t("shops.phone"), dataIndex: "phone", width: 130 },
    { title: t("shops.address"), dataIndex: "address", ellipsis: true, render: (v: string, s) => [s.province, s.city, s.district, v].filter(Boolean).join(" · ") },
    {
      title: t("shops.rating"),
      dataIndex: "rating",
      width: 170,
      sorter: true,
      render: (v) => (
        <Tooltip title={Number(v).toFixed(2)}>
          <Rate disabled allowHalf value={Math.round(Number(v) * 2) / 2} style={{ fontSize: 13 }} />
        </Tooltip>
      ),
    },
    { title: t("shops.balance"), dataIndex: "balance", width: 130, align: "right", sorter: true, render: money },
    {
      title: t("common.status"),
      dataIndex: "status",
      width: 150,
      render: (v, s) => (
        <>
          <StatusTag value={v} />
          {s.operationStoppedAt && (
            <Tooltip title={t("shops.stoppedHint", { at: dateTime(s.operationStoppedAt), n: s.operationStopOrders ?? 0 })}>
              <Tag color="volcano">{t("shops.stopped")}</Tag>
            </Tooltip>
          )}
        </>
      ),
    },
    { title: t("common.created"), dataIndex: "createdAt", width: 150, sorter: true, render: dateTime },
    {
      title: t("common.actions"),
      width: 150,
      fixed: "right",
      render: (_, s) => (
        <Space size={4}>
          {can("shops:edit") && (
            <Button size="small" onClick={() => setEditing(s)}>
              {t("common.edit")}
            </Button>
          )}
          {can("shops:status") && (
            <Dropdown
              menu={{
                items: STATUSES.filter((x) => x !== s.status).map((x) => ({ key: x, label: t(shopActionKey[x]), danger: x !== "ACTIVE" })),
                onClick: ({ key }) => setChanging({ shop: s, status: key as ShopStatus }),
              }}
            >
              <Button size="small">{t("common.status")}</Button>
            </Dropdown>
          )}
        </Space>
      ),
    },
  ];

  return (
    <Card>
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search allowClear placeholder={t("shops.search")} style={{ width: 320 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
        <Select<ShopStatus>
          allowClear
          placeholder={t("common.status")}
          style={{ width: 140 }}
          value={status}
          onChange={(v) => { setStatus(v); toFirst(); }}
          options={STATUSES.map((s) => ({ value: s, label: t(`status.${s}`) }))}
        />
        <Select<"running" | "stopped">
          allowClear
          placeholder={t("shops.operation")}
          style={{ width: 170 }}
          value={running}
          onChange={(v) => { setRunning(v); toFirst(); }}
          options={[{ value: "running", label: t("shops.running") }, { value: "stopped", label: t("shops.stopped") }]}
        />
      </Space>
      <HpTable<Shop>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        onChange={(_, __, sorter) => {
          const s = Array.isArray(sorter) ? sorter[0] : sorter;
          setSort(s?.order ? { field: String(s.field), asc: s.order === "ascend" } : { field: "id", asc: false });
        }}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, sz) => setPaging({ page: p, size: sz }),
        }}
        scroll={{ x: 1300 }}
      />
      <ShopEditModal shop={editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); reload(); }} />
      <ShopStatusModal target={changing} onClose={() => setChanging(null)} onSaved={() => { setChanging(null); reload(); }} />
    </Card>
  );
}
