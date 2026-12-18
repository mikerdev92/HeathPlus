"use client";

import { Card, DatePicker, Input, InputNumber, Select, Space, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import type { Dayjs } from "dayjs";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { auditApi } from "@/lib/api";
import type { AuditEntry } from "@/lib/types";

const ENTITIES = ["Product", "Order", "Shop", "Staff", "ShopRole", "Thread", "Feedback", "Message", "Account"];

export default function AuditPage() {
  const { t } = useI18n();
  const [action, setAction] = useState("");
  const [entityType, setEntityType] = useState<string>();
  const [entityId, setEntityId] = useState("");
  const [actorId, setActorId] = useState<number | null>(null);
  const [shopId, setShopId] = useState<number | null>(null);
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  const { page, size, setPaging, toFirst } = usePaging(50);

  const { data, loading, error, reload } = useRemote(
    () =>
      auditApi.list({
        action: action || undefined,
        entityType,
        entityId: entityId || undefined,
        actorId: actorId ?? undefined,
        shopId: shopId ?? undefined,
        from: range?.[0]?.startOf("day").toISOString(),
        to: range?.[1]?.endOf("day").toISOString(),
        page,
        size,
      }),
    [action, entityType, entityId, actorId, shopId, range, page, size],
  );
  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<AuditEntry> = [
    { title: t("audit.at"), dataIndex: "at", width: 150, render: dateTime },
    { title: t("audit.actor"), width: 150, render: (_, a) => (a.actorId ? `#${a.actorId} ${a.actorRoles ?? ""}` : "—") },
    { title: t("audit.action"), dataIndex: "action", width: 170 },
    { title: t("audit.entity"), width: 150, render: (_, a) => `${a.entityType}${a.entityId ? ` #${a.entityId}` : ""}` },
    { title: t("common.shopId"), dataIndex: "shopId", width: 90, render: (v) => v ?? "—" },
    { title: t("audit.detail"), dataIndex: "detail", ellipsis: true },
    {
      title: t("audit.requestId"),
      dataIndex: "requestId",
      width: 150,
      render: (v) => (v ? <Typography.Text copyable={{ text: v }} ellipsis style={{ maxWidth: 120 }}>{v}</Typography.Text> : "—"),
    },
  ];

  return (
    <Card>
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search allowClear placeholder={t("audit.actionPh")} style={{ width: 220 }} onSearch={(v) => { setAction(v.trim().toUpperCase()); toFirst(); }} />
        <Select allowClear placeholder={t("audit.entity")} style={{ width: 140 }} value={entityType} onChange={(v) => { setEntityType(v); toFirst(); }} options={ENTITIES.map((e) => ({ value: e, label: e }))} />
        <Input allowClear placeholder={t("audit.entityId")} style={{ width: 130 }} onPressEnter={(e) => { setEntityId(e.currentTarget.value.trim()); toFirst(); }} onChange={(e) => !e.target.value && setEntityId("")} />
        <InputNumber placeholder={t("audit.actor")} min={1} style={{ width: 120 }} value={actorId} onChange={(v) => { setActorId(v); toFirst(); }} />
        <InputNumber placeholder={t("common.shopId")} min={1} style={{ width: 120 }} value={shopId} onChange={(v) => { setShopId(v); toFirst(); }} />
        <DatePicker.RangePicker value={range} onChange={(v) => { setRange(v); toFirst(); }} />
      </Space>
      <HpTable<AuditEntry>
        rowKey="id"
        size="small"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.total ?? 0,
          showSizeChanger: true,
          pageSizeOptions: [20, 50, 100],
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1100 }}
      />
    </Card>
  );
}
