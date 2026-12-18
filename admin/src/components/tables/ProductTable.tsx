"use client";

import { App, Button, Card, Input, Popconfirm, Select, Space, Tabs } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { BulkBar } from "@/components/BulkBar";
import { ErrorState } from "@/components/ErrorState";
import { ProductDrawer } from "@/components/ProductDrawer";
import { ReasonModal } from "@/components/ReasonModal";
import { StatusTag } from "@/components/StatusTag";
import { bulkSummary, dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, productsApi, type ProductAction } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { ListingStatus, Product, ProductKind, ReviewStatus } from "@/lib/types";

const KINDS: ProductKind[] = ["VITAMIN", "DEVICE", "MASK", "CARE", "MEDICINE"];
const LISTING_TABS: (ListingStatus | "")[] = ["", "SELLING", "BANNED", "TRASH"];
const REVIEW_TABS: ReviewStatus[] = ["REVIEWING", "UPDATING", "REJECTED", "DRAFT", "TRASH"];

/**
 * Products of every shop (or of [shopId]). mode "review": the platform's review queue, approve / reject;
 * mode "listings": approved products, ban / unban. Single and bulk actions both go to the API.
 */
export function ProductTable({ mode, shopId }: { mode: "review" | "listings"; shopId?: number }) {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message, modal } = App.useApp();
  const review = mode === "review";
  const [tab, setTab] = useState<string>(review ? "REVIEWING" : "");
  const [kind, setKind] = useState<ProductKind>();
  const [q, setQ] = useState("");
  const [sort, setSort] = useState("LATEST");
  const { page, size, setPaging, toFirst } = usePaging();
  const [selected, setSelected] = useState<number[]>([]);
  const [viewing, setViewing] = useState<number | null>(null);
  const [reasonFor, setReasonFor] = useState<{ action: "reject" | "ban"; ids: number[] } | null>(null);
  const moderate = can("products:moderate");

  const { data, loading, error, reload } = useRemote(
    () =>
      review
        ? productsApi.submissions({ shopId, status: tab as ReviewStatus, kind, q: q || undefined, page, size })
        : productsApi.listings({ shopId, status: (tab || undefined) as ListingStatus | undefined, kind, q: q || undefined, sort, page, size }),
    [review, shopId, tab, kind, q, sort, page, size],
  );

  async function run(action: ProductAction, ids: number[], reason?: string) {
    try {
      if (ids.length === 1) {
        await productsApi.act(ids[0], action, reason);
        message.success(t("common.done"));
      } else {
        const r = bulkSummary(await productsApi.bulk(action, ids, reason));
        (r.failed ? message.warning : message.success)(t("common.bulkDone", r) + (r.firstError ? ` — ${r.firstError}` : ""));
      }
      setSelected([]);
      setViewing(null);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
      throw e;
    }
  }

  function confirm(action: "approve" | "unban", ids: number[]) {
    modal.confirm({
      title: t(action === "approve" ? "products.approveConfirm" : "products.unbanConfirm", { n: ids.length }),
      okText: t("common.confirm"),
      cancelText: t("common.cancel"),
      onOk: () => run(action, ids).catch(() => undefined),
    });
  }

  function actionsFor(p: Product) {
    if (!moderate) return null;
    if (review && p.reviewStatus === "REVIEWING") {
      return (
        <Space size={4}>
          <Button size="small" type="primary" onClick={() => confirm("approve", [p.id])}>
            {t("products.approve")}
          </Button>
          <Button size="small" danger onClick={() => setReasonFor({ action: "reject", ids: [p.id] })}>
            {t("products.reject")}
          </Button>
        </Space>
      );
    }
    if (!review && p.listingStatus === "SELLING") {
      return (
        <Button size="small" danger onClick={() => setReasonFor({ action: "ban", ids: [p.id] })}>
          {t("products.ban")}
        </Button>
      );
    }
    if (!review && p.listingStatus === "BANNED") {
      return (
        <Popconfirm title={t("products.unbanConfirm", { n: 1 })} onConfirm={() => run("unban", [p.id]).catch(() => undefined)}>
          <Button size="small">{t("products.unban")}</Button>
        </Popconfirm>
      );
    }
    return null;
  }

  const columns: ColumnsType<Product> = [
    { title: t("products.number"), dataIndex: "number", width: 120 },
    {
      title: t("products.name"),
      dataIndex: "name",
      ellipsis: true,
      render: (v, p) => (
        <Button type="link" style={{ padding: 0 }} onClick={() => setViewing(p.id)}>
          {v}
        </Button>
      ),
    },
    ...(shopId ? [] : [{ title: t("common.shopId"), dataIndex: "shopId", width: 90 }]),
    { title: t("common.kind"), dataIndex: "kind", width: 100, render: (k: ProductKind) => t(`kind.${k}`) },
    { title: t("products.price"), dataIndex: "price", width: 110, align: "right", render: money },
    { title: t("products.stock"), dataIndex: "stock", width: 80, align: "right", render: (v) => v ?? "—" },
    ...(review ? [] : [{ title: t("products.sales"), dataIndex: "sales", width: 80, align: "right" as const }]),
    { title: t("common.status"), width: 120, render: (_, p) => <StatusTag value={p.listingStatus ?? p.reviewStatus} /> },
    {
      title: t(review ? "products.submitted" : "products.approved"),
      width: 150,
      render: (_, p) => dateTime(review ? p.submittedAt : p.approvedAt),
    },
    { title: t("common.actions"), width: 170, fixed: "right", render: (_, p) => actionsFor(p) },
  ];

  const tabs = (review ? REVIEW_TABS : LISTING_TABS).map((s) => ({
    key: s,
    label: `${s ? t(`status.${s}`) : t("common.all")} (${(data?.counts[s || "ALL"]) ?? 0})`,
  }));
  const selectable = moderate && (review ? tab === "REVIEWING" : tab === "SELLING" || tab === "BANNED");

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  return (
    <Card>
      <Tabs
        activeKey={tab}
        items={tabs}
        onChange={(k) => {
          setTab(k);
          setSelected([]);
          toFirst();
        }}
      />
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search
          allowClear
          placeholder={t("products.search")}
          style={{ width: 300 }}
          onSearch={(v) => {
            setQ(v.trim());
            toFirst();
          }}
        />
        <Select<ProductKind>
          allowClear
          placeholder={t("common.kind")}
          style={{ width: 140 }}
          value={kind}
          onChange={(v) => {
            setKind(v);
            toFirst();
          }}
          options={KINDS.map((k) => ({ value: k, label: t(`kind.${k}`) }))}
        />
        {!review && (
          <Select
            style={{ width: 120 }}
            value={sort}
            onChange={setSort}
            options={["LATEST", "SALES", "PRICE", "INVENTORY"].map((s) => ({ value: s, label: t(`products.sort.${s}` as "products.sort.LATEST") }))}
          />
        )}
      </Space>
      <BulkBar count={selected.length} onClear={() => setSelected([])}>
        {review && (
          <>
            <Button size="small" type="primary" onClick={() => confirm("approve", selected)}>
              {t("products.approve")}
            </Button>
            <Button size="small" danger onClick={() => setReasonFor({ action: "reject", ids: selected })}>
              {t("products.reject")}
            </Button>
          </>
        )}
        {!review && tab === "SELLING" && (
          <Button size="small" danger onClick={() => setReasonFor({ action: "ban", ids: selected })}>
            {t("products.ban")}
          </Button>
        )}
        {!review && tab === "BANNED" && (
          <Button size="small" onClick={() => confirm("unban", selected)}>
            {t("products.unban")}
          </Button>
        )}
      </BulkBar>
      <HpTable<Product>
        rowKey="id"
        size="middle"
        columns={columns}
        dataSource={data?.page.items}
        loading={loading}
        rowSelection={selectable ? { selectedRowKeys: selected, onChange: (k) => setSelected(k as number[]), preserveSelectedRowKeys: false } : undefined}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.page.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1100 }}
      />
      <ProductDrawer id={viewing} onClose={() => setViewing(null)} />
      <ReasonModal
        open={reasonFor !== null}
        title={reasonFor ? t(reasonFor.action === "reject" ? "products.rejectTitle" : "products.banTitle", { n: reasonFor.ids.length }) : ""}
        onCancel={() => setReasonFor(null)}
        onSubmit={async (reason) => {
          if (!reasonFor) return;
          await run(reasonFor.action, reasonFor.ids, reason);
          setReasonFor(null);
        }}
      />
    </Card>
  );
}
