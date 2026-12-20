"use client";

import { Button, Card, DatePicker, Descriptions, Drawer, Input, Select, Space, Table, Tabs, Tag, Timeline, Typography } from "antd";
import { HpTable, SkelForm } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import type { Dayjs } from "dayjs";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { ordersApi } from "@/lib/api";
import type { Order, OrderItem, OrderStatus } from "@/lib/types";

const TABS: (OrderStatus | "")[] = ["", "NOT_PROCESSED", "PAID", "ACCEPTED", "PROGRESSING", "REQUEST", "CANCELED"];

/** Orders of every shop (or of [shopId]); read-only for the platform. Search, status tabs, date range, sort. */
export function OrderTable({ shopId }: { shopId?: number }) {
  const { t } = useI18n();
  const [tab, setTab] = useState<OrderStatus | "">("");
  const [q, setQ] = useState("");
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  const [sort, setSort] = useState("CREATED");
  const { page, size, setPaging, toFirst } = usePaging();
  const [viewing, setViewing] = useState<number | null>(null);

  const { data, loading, error, reload } = useRemote(
    () =>
      ordersApi.list({
        shopId,
        status: tab || undefined,
        q: q || undefined,
        sort,
        from: range?.[0]?.startOf("day").toISOString(),
        to: range?.[1]?.endOf("day").toISOString(),
        page,
        size,
      }),
    [shopId, tab, q, sort, range, page, size],
  );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  const all = data ? Object.values(data.counts).reduce((a, b) => a + b, 0) : 0;

  const columns: ColumnsType<Order> = [
    {
      title: t("orders.number"),
      dataIndex: "number",
      width: 130,
      render: (v, o) => (
        <Button type="link" style={{ padding: 0 }} onClick={() => setViewing(o.id)}>
          {v}
        </Button>
      ),
    },
    ...(shopId ? [] : [{ title: t("common.shopId"), dataIndex: "shopId", width: 90 }]),
    { title: t("orders.client"), dataIndex: "clientName", width: 130 },
    { title: t("orders.items"), width: 220, ellipsis: true, render: (_, o) => o.items.map((i) => `${i.name} ×${i.quantity}`).join(", ") },
    { title: t("orders.total"), dataIndex: "price", width: 110, align: "right", render: money },
    {
      title: t("common.status"),
      width: 200,
      render: (_, o) => (
        <Space size={2} wrap>
          <StatusTag value={o.status} />
          {o.badges.map((b) => (
            <Tag key={b} bordered={false}>
              {b.replace(/_/g, " ").toLowerCase()}
            </Tag>
          ))}
          <ProcessingTags o={o} />
        </Space>
      ),
    },
    { title: t("orders.payment"), dataIndex: "paymentMethod", width: 150, render: (v, o) => `${v} · ${t(o.paid ? "orders.paid" : "orders.unpaid")}` },
    { title: t("common.created"), dataIndex: "createdAt", width: 150, render: dateTime },
  ];

  return (
    <Card>
      <Tabs
        activeKey={tab}
        onChange={(k) => {
          setTab(k as OrderStatus | "");
          toFirst();
        }}
        items={TABS.map((s) => ({ key: s, label: `${s ? t(`status.${s}`) : t("common.all")} (${(s ? data?.counts[s] : all) ?? 0})` }))}
      />
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search
          allowClear
          placeholder={t("orders.search")}
          style={{ width: 300 }}
          onSearch={(v) => {
            setQ(v.trim());
            toFirst();
          }}
        />
        <DatePicker.RangePicker
          value={range}
          onChange={(v) => {
            setRange(v);
            toFirst();
          }}
        />
        <Select
          style={{ width: 150 }}
          value={sort}
          onChange={setSort}
          options={[
            { value: "CREATED", label: t("common.created") },
            { value: "UPDATED", label: t("common.updated") },
            { value: "ARRIVAL", label: t("orders.arrived") },
          ]}
        />
      </Space>
      <HpTable<Order>
        rowKey="id"
        columns={columns}
        dataSource={data?.page.items}
        loading={loading}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.page.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1200 }}
      />
      <OrderDrawer id={viewing} onClose={() => setViewing(null)} />
    </Card>
  );
}

export function OrderDrawer({ id, onClose }: { id: number | null; onClose: () => void }) {
  const { t } = useI18n();
  const { data, error, reload } = useRemote(() => (id ? ordersApi.get(id) : Promise.resolve(undefined)), [id]);
  return (
    <Drawer open={id !== null} onClose={onClose} width={680} title={data ? `${t("orders.number")} ${data.number}` : t("common.details")} destroyOnHidden>
      {error ? (
        <ErrorState error={error} onRetry={reload} />
      ) : !data || data.id !== id ? (
        <SkelForm fields={8} />
      ) : (
        <>
          <Descriptions column={2} size="small" bordered>
            <Descriptions.Item label={t("common.status")}>
              <StatusTag value={data.status} />
            </Descriptions.Item>
            <Descriptions.Item label={t("common.shopId")}>{data.shopId}</Descriptions.Item>
            <Descriptions.Item label={t("orders.client")}>{data.clientName}</Descriptions.Item>
            <Descriptions.Item label={t("orders.contact")}>
              {data.contactName} · {data.contactPhone}
              {data.contactPhone2 ? ` / ${data.contactPhone2}` : ""}
            </Descriptions.Item>
            <Descriptions.Item label={t("orders.address")} span={2}>
              {[data.province, data.city, data.district, data.address, data.building].filter(Boolean).join(" · ")}
            </Descriptions.Item>
            <Descriptions.Item label={t("orders.payment")}>
              {data.paymentMethod} · {t(data.paid ? "orders.paid" : "orders.unpaid")}
            </Descriptions.Item>
            <Descriptions.Item label={t("orders.delivery")}>{data.deliveryMethod}</Descriptions.Item>
            <Descriptions.Item label={t("orders.deliveryRequest")}>{dateTime(data.deliveryRequestAt)}</Descriptions.Item>
            <Descriptions.Item label={t("orders.arrived")}>{dateTime(data.arrivedAt)}</Descriptions.Item>
            {(data.printedAt || data.packedAt || data.shipmentNo || (data.refundedAmount ?? 0) > 0) && (
              <Descriptions.Item label={t("orders.processing")} span={2}>
                <ProcessingTags o={data} detailed />
              </Descriptions.Item>
            )}
            {(data.reason || data.additionalInfo || data.adminInfo) && (
              <Descriptions.Item label={t("orders.notes")} span={2}>
                {[data.reason, data.additionalInfo, data.adminInfo].filter(Boolean).join(" · ")}
              </Descriptions.Item>
            )}
          </Descriptions>
          <Table<OrderItem>
            style={{ marginTop: 16 }}
            rowKey="id"
            size="small"
            pagination={false}
            dataSource={data.items}
            columns={[
              { title: t("products.name"), dataIndex: "name" },
              { title: t("orders.qty"), dataIndex: "quantity", width: 60, align: "right" },
              { title: t("orders.unitPrice"), dataIndex: "unitPrice", width: 100, align: "right", render: money },
              { title: t("products.price"), dataIndex: "price", width: 100, align: "right", render: money },
            ]}
            summary={() => (
              <Table.Summary.Row>
                <Table.Summary.Cell index={0} colSpan={3}>
                  {t("orders.salesPrice")} {money(data.salesPrice)} + {t("orders.deliveryFee")} {money(data.deliveryFee)}
                </Table.Summary.Cell>
                <Table.Summary.Cell index={1} align="right">
                  <strong>{money(data.price)}</strong>
                </Table.Summary.Cell>
              </Table.Summary.Row>
            )}
          />
          <Typography.Title level={5} style={{ marginTop: 16 }}>
            {t("orders.timeline")}
          </Typography.Title>
          <Timeline
            items={(data.history ?? []).map((e) => ({
              children: (
                <>
                  <strong>{e.type.replace(/_/g, " ").toLowerCase()}</strong> · {dateTime(e.at)}
                  {e.note && <div style={{ color: "var(--hp-text-3)" }}>{e.note}</div>}
                </>
              ),
            }))}
          />
        </>
      )}
    </Drawer>
  );
}

/** Order processing marks: printed (×n), packed, shipment, refunded. */
function ProcessingTags({ o, detailed }: { o: Order; detailed?: boolean }) {
  const { t } = useI18n();
  return (
    <>
      {o.printedAt && (
        <Tag bordered={false} color="blue">
          {t("orders.printed")}
          {(o.printCount ?? 0) > 1 ? ` ×${o.printCount}` : ""}
          {detailed ? ` · ${dateTime(o.printedAt)}` : ""}
        </Tag>
      )}
      {o.packedAt && (
        <Tag bordered={false} color="cyan">
          {t("orders.packed")}
          {detailed ? ` · ${dateTime(o.packedAt)}${o.packedBy ? ` · ${o.packedBy}` : ""}` : ""}
        </Tag>
      )}
      {o.shipmentNo && (
        <Tag bordered={false} color="purple">
          {o.shipmentNo}
        </Tag>
      )}
      {(o.refundedAmount ?? 0) > 0 && (
        <Tag bordered={false} color="red">
          {t("orders.refunded")} {money(o.refundedAmount ?? 0)}
        </Tag>
      )}
    </>
  );
}
