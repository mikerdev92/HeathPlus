"use client";

import { App, Button, Card, Col, DatePicker, Input, Popconfirm, Rate, Row, Select, Space, Statistic, Tabs, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import type { Dayjs } from "dayjs";
import { useState } from "react";
import { BulkBar } from "@/components/BulkBar";
import { ErrorState } from "@/components/ErrorState";
import { ReasonModal } from "@/components/ReasonModal";
import { StatusTag } from "@/components/StatusTag";
import { bulkSummary, dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, reviewsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { FeedbackSource, FeedbackStatus, ProductKind, Review } from "@/lib/types";

const TABS: (FeedbackStatus | "")[] = ["UNDER_REVIEW", "APPROVED", "REJECTED", ""];

/** Customer reviews of every shop (or of [shopId]) with the platform's moderation: approve / reject, one or many. */
export function ReviewTable({ shopId }: { shopId?: number }) {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message, modal } = App.useApp();
  const [tab, setTab] = useState<FeedbackStatus | "">("UNDER_REVIEW");
  const [source, setSource] = useState<FeedbackSource>();
  const [stars, setStars] = useState<number>();
  const [kind, setKind] = useState<ProductKind>();
  const [q, setQ] = useState("");
  const [range, setRange] = useState<[Dayjs | null, Dayjs | null] | null>(null);
  const { page, size, setPaging, toFirst } = usePaging();
  const [selected, setSelected] = useState<number[]>([]);
  const [rejecting, setRejecting] = useState<number[] | null>(null);
  const moderate = can("reviews:moderate");

  const { data, loading, error, reload } = useRemote(
    () =>
      reviewsApi.list({
        shopId,
        status: tab || undefined,
        source,
        stars,
        kind,
        q: q || undefined,
        from: range?.[0]?.format("YYYY-MM-DD"),
        to: range?.[1]?.format("YYYY-MM-DD"),
        page,
        size,
      }),
    [shopId, tab, source, stars, kind, q, range, page, size],
  );

  async function run(action: "approve" | "reject", ids: number[], reason?: string) {
    try {
      if (ids.length === 1) {
        if (action === "approve") await reviewsApi.approve(ids[0]);
        else await reviewsApi.reject(ids[0], reason ?? "");
        message.success(t("common.done"));
      } else {
        const r = bulkSummary(await reviewsApi.bulk(action, ids, reason));
        (r.failed ? message.warning : message.success)(t("common.bulkDone", r) + (r.firstError ? ` — ${r.firstError}` : ""));
      }
      setSelected([]);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
      throw e;
    }
  }

  const approveMany = (ids: number[]) =>
    modal.confirm({
      title: t("reviews.approveConfirm", { n: ids.length }),
      okText: t("common.confirm"),
      cancelText: t("common.cancel"),
      onOk: () => run("approve", ids).catch(() => undefined),
    });

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  const sum = data?.summary;

  const columns: ColumnsType<Review> = [
    {
      title: t("reviews.product"),
      width: 220,
      render: (_, r) => (
        <>
          <div>{r.productName}</div>
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            {r.orderNo} · {t(`reviews.source.${r.source}`)}
            {shopId ? "" : ` · ${t("common.shopId")} ${r.shopId}`}
          </Typography.Text>
        </>
      ),
    },
    { title: t("reviews.user"), dataIndex: "userName", width: 110 },
    { title: t("reviews.rating"), dataIndex: "rating", width: 150, render: (v) => <Rate disabled value={v} style={{ fontSize: 14 }} /> },
    {
      title: t("reviews.content"),
      dataIndex: "content",
      render: (v, r) => (
        <>
          <Typography.Paragraph style={{ margin: 0 }} ellipsis={{ rows: 2, expandable: true, symbol: "more" }}>
            {v}
          </Typography.Paragraph>
          {r.rejectReason && <Typography.Text type="danger">{r.rejectReason}</Typography.Text>}
        </>
      ),
    },
    { title: t("reviews.scores"), width: 110, render: (_, r) => `${r.explainScore} / ${r.priceScore} / ${r.deliveryScore}` },
    { title: t("reviews.paid"), dataIndex: "paidPrice", width: 100, align: "right", render: money },
    { title: t("common.status"), dataIndex: "status", width: 110, render: (v) => <StatusTag value={v} /> },
    { title: t("common.created"), dataIndex: "createdAt", width: 150, render: dateTime },
    {
      title: t("common.actions"),
      width: 160,
      fixed: "right",
      render: (_, r) =>
        moderate && (
          <Space size={4}>
            {r.status !== "APPROVED" && (
              <Popconfirm title={t("reviews.approveConfirm", { n: 1 })} onConfirm={() => run("approve", [r.id]).catch(() => undefined)}>
                <Button size="small" type="primary">
                  {t("products.approve")}
                </Button>
              </Popconfirm>
            )}
            {r.status !== "REJECTED" && (
              <Button size="small" danger onClick={() => setRejecting([r.id])}>
                {t("products.reject")}
              </Button>
            )}
          </Space>
        ),
    },
  ];

  return (
    <Card>
      {sum && (
        <Row gutter={16} style={{ marginBottom: 8 }}>
          <Col xs={12} md={4}><Statistic title={t("reviews.average")} value={Number(sum.average).toFixed(2)} suffix="/ 5" /></Col>
          <Col xs={12} md={4}><Statistic title={t("reviews.credit")} value={Number(sum.credit).toFixed(2)} /></Col>
          <Col xs={24} md={16}>
            <Space wrap size={16} style={{ marginTop: 24 }}>
              {[5, 4, 3, 2, 1].map((n) => (
                <span key={n}>
                  {t("reviews.stars", { n })}: <strong>{sum.byStar[n] ?? 0}</strong>
                </span>
              ))}
            </Space>
          </Col>
        </Row>
      )}
      <Tabs
        activeKey={tab}
        onChange={(k) => {
          setTab(k as FeedbackStatus | "");
          setSelected([]);
          toFirst();
        }}
        items={TABS.map((s) => ({ key: s, label: `${s ? t(`status.${s}`) : t("common.all")} (${data?.counts[s || "ALL"] ?? 0})` }))}
      />
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search allowClear placeholder={t("reviews.search")} style={{ width: 280 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
        <Select<FeedbackSource>
          allowClear
          placeholder={t("reviews.source")}
          style={{ width: 120 }}
          value={source}
          onChange={(v) => { setSource(v); toFirst(); }}
          options={(["PRODUCT", "COMPANY"] as const).map((s) => ({ value: s, label: t(`reviews.source.${s}`) }))}
        />
        <Select<number>
          allowClear
          placeholder={t("reviews.rating")}
          style={{ width: 110 }}
          value={stars}
          onChange={(v) => { setStars(v); toFirst(); }}
          options={[5, 4, 3, 2, 1].map((n) => ({ value: n, label: t("reviews.stars", { n }) }))}
        />
        <Select<ProductKind>
          allowClear
          placeholder={t("common.kind")}
          style={{ width: 130 }}
          value={kind}
          onChange={(v) => { setKind(v); toFirst(); }}
          options={(["VITAMIN", "DEVICE", "MASK", "CARE", "MEDICINE"] as const).map((k) => ({ value: k, label: t(`kind.${k}`) }))}
        />
        <DatePicker.RangePicker value={range} onChange={(v) => { setRange(v); toFirst(); }} />
      </Space>
      <BulkBar count={selected.length} onClear={() => setSelected([])}>
        {tab !== "APPROVED" && (
          <Button size="small" type="primary" onClick={() => approveMany(selected)}>
            {t("products.approve")}
          </Button>
        )}
        {tab !== "REJECTED" && (
          <Button size="small" danger onClick={() => setRejecting(selected)}>
            {t("products.reject")}
          </Button>
        )}
      </BulkBar>
      <HpTable<Review>
        rowKey="id"
        columns={columns}
        dataSource={data?.page.items}
        loading={loading}
        rowSelection={moderate ? { selectedRowKeys: selected, onChange: (k) => setSelected(k as number[]) } : undefined}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.page.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1300 }}
      />
      <ReasonModal
        open={rejecting !== null}
        title={t("reviews.rejectTitle", { n: rejecting?.length ?? 0 })}
        onCancel={() => setRejecting(null)}
        onSubmit={async (reason) => {
          if (!rejecting) return;
          await run("reject", rejecting, reason);
          setRejecting(null);
        }}
      />
    </Card>
  );
}
