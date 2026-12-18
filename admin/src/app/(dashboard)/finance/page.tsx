"use client";

import { Alert, App, Badge, Button, Card, Input, Popconfirm, Tabs, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { errorText, financeApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Bill, BillStatus, Deposit, DepositStatus } from "@/lib/types";

const amount = (v: number, currency: string) => (currency === "USD" ? `$${Number(v).toFixed(2)}` : money(v));

/** Bills of every shop; outside payments wait in "Waiting for confirmation" until an admin confirms them. */
function Bills() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [status, setStatus] = useState<BillStatus>("WAITING_CONFIRM");
  const [q, setQ] = useState("");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => financeApi.bills({ status, q: q || undefined, page, size }), [status, q, page, size]);

  async function confirm(b: Bill) {
    try {
      await financeApi.confirmBill(b.number);
      message.success(t("common.done"));
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Bill> = [
    { title: t("finance.number"), dataIndex: "number", width: 170 },
    { title: t("common.shop"), width: 90, render: (_, b) => <ShopLink id={b.shopId} /> },
    { title: t("finance.kind"), width: 140, render: (_, b) => t(`finance.kind.${b.kind}` as MessageKey) },
    { title: t("finance.amount"), width: 120, align: "right", render: (_, b) => money(b.amount) },
    { title: t("finance.issuedAt"), width: 150, render: (_, b) => dateTime(b.issuedAt) },
    { title: t("finance.dueDate"), width: 110, dataIndex: "dueDate" },
    { title: t("finance.paidAt"), width: 150, render: (_, b) => dateTime(b.paidAt) },
    { title: t("finance.payMethod"), width: 130, render: (_, b) => (b.payMethod ? t(`finance.pay.${b.payMethod}` as MessageKey) : "—") },
    { title: t("common.status"), width: 160, render: (_, b) => <StatusTag value={b.status} /> },
    {
      title: t("common.actions"),
      width: 150,
      fixed: "right",
      render: (_, b) =>
        b.status === "WAITING_CONFIRM" &&
        can("finance:manage") && (
          <Popconfirm title={t("finance.confirmConfirm", { n: b.number })} onConfirm={() => confirm(b)}>
            <Button size="small" type="primary">
              {t("finance.confirm")}
            </Button>
          </Popconfirm>
        ),
    },
  ];

  const counts = data?.counts ?? {};
  return (
    <>
      <Alert type="info" showIcon message={t("finance.billsHint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={status}
        onChange={(k) => { setStatus(k as BillStatus); toFirst(); }}
        items={(["WAITING_CONFIRM", "WAITING_PAYMENT", "COMPLETED"] as const).map((s) => ({
          key: s,
          label: (
            <span>
              {t(`status.${s}`)} <Badge count={counts[s] ?? 0} overflowCount={9999} showZero color={s === "WAITING_CONFIRM" ? "gold" : "#bfbfbf"} />
            </span>
          ),
        }))}
      />
      <Input.Search allowClear placeholder={t("finance.number")} style={{ width: 280, marginBottom: 12 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
      <HpTable<Bill>
        rowKey="number"
        columns={columns}
        dataSource={data?.page.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.page.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1400 }}
      />
    </>
  );
}

/** Deposit requests; completing one adds the amount to the shop's wallet. */
function Deposits() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [status, setStatus] = useState<DepositStatus>("PENDING");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => financeApi.deposits({ status, page, size }), [status, page, size]);

  async function decide(d: Deposit, complete: boolean) {
    try {
      await financeApi.decideDeposit(d.id, complete);
      message.success(t("common.done"));
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Deposit> = [
    { title: t("finance.number"), dataIndex: "number", width: 170 },
    { title: t("common.shop"), width: 90, render: (_, d) => <ShopLink id={d.shopId} /> },
    {
      title: t("finance.amount"),
      width: 150,
      align: "right",
      render: (_, d) => (
        <>
          {amount(d.amount, d.currency)} {d.collateral && <Tag color="purple">{t("finance.collateral")}</Tag>}
        </>
      ),
    },
    { title: t("finance.method"), width: 140, render: (_, d) => t(`finance.pay.${d.method}` as MessageKey) },
    { title: t("queue.requestedAt"), width: 150, render: (_, d) => dateTime(d.requestedAt) },
    { title: t("common.status"), width: 110, render: (_, d) => <StatusTag value={d.status} /> },
    {
      title: t("common.actions"),
      width: 200,
      fixed: "right",
      render: (_, d) =>
        d.status === "PENDING" &&
        can("finance:manage") && (
          <Typography.Text>
            <Popconfirm
              title={t("finance.completeConfirm", { amount: Number(d.amount).toFixed(2), currency: d.currency, shop: d.shopId })}
              onConfirm={() => decide(d, true)}
            >
              <Button size="small" type="primary" style={{ marginRight: 4 }}>
                {t("finance.complete")}
              </Button>
            </Popconfirm>
            <Popconfirm title={t("finance.failConfirm", { n: d.number })} okButtonProps={{ danger: true }} onConfirm={() => decide(d, false)}>
              <Button size="small" danger>
                {t("finance.fail")}
              </Button>
            </Popconfirm>
          </Typography.Text>
        ),
    },
  ];

  return (
    <>
      <Alert type="info" showIcon message={t("finance.depositsHint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={status}
        onChange={(k) => { setStatus(k as DepositStatus); toFirst(); }}
        items={(["PENDING", "COMPLETED", "FAILED"] as const).map((s) => ({ key: s, label: t(`status.${s}`) }))}
      />
      <HpTable<Deposit>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1000 }}
      />
    </>
  );
}

/** Admin website: bills and deposits of every shop. Operators can look; only admins move money. */
export default function FinancePage() {
  const { t } = useI18n();
  const { can } = useAuth();
  return (
    <Card>
      {!can("finance:manage") && <Alert type="warning" showIcon message={t("finance.adminOnly")} style={{ marginBottom: 12 }} />}
      <Tabs
        type="card"
        destroyOnHidden
        items={[
          { key: "bills", label: t("finance.bills"), children: <Bills /> },
          { key: "deposits", label: t("finance.deposits"), children: <Deposits /> },
        ]}
      />
    </Card>
  );
}
