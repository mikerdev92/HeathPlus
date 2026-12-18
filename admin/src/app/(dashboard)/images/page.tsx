"use client";

import { Alert, Card, Image, Input, Tabs, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { DecideButtons, ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { mediaApi, publicUrl } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { AdminMedia, MediaReviewStatus } from "@/lib/types";
import { useState } from "react";

const colors: Record<MediaReviewStatus, string> = { DRAFT: "default", PENDING: "gold", APPROVED: "green", REJECTED: "red" };

function sizeLabel(bytes: number): string {
  if (bytes >= 1024 * 1024) return `${(bytes / 1048576).toFixed(1)} MB`;
  if (bytes >= 1024) return `${Math.round(bytes / 1024)} KB`;
  return `${bytes} B`;
}

/** Admin website: shop pictures waiting for approval before products and ads can use them. */
export default function ImagesPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const [status, setStatus] = useState<MediaReviewStatus>("PENDING");
  const [q, setQ] = useState("");
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => mediaApi.list({ status, q: q || undefined, page, size }), [status, q, page, size]);
  const moderate = can("services:moderate");

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<AdminMedia> = [
    {
      title: t("images.file"),
      width: 280,
      render: (_, r) => (
        <div style={{ display: "flex", gap: 12, alignItems: "center" }}>
          <Image src={publicUrl(r.url)} alt={r.name} width={72} height={72} style={{ objectFit: "cover", borderRadius: 8 }} />
          <div>
            <div>{r.name}</div>
            <Typography.Text type="secondary">{sizeLabel(r.size)}</Typography.Text>
          </div>
        </div>
      ),
    },
    { title: t("common.shop"), width: 160, render: (_, r) => (r.shopId != null ? <><ShopLink id={r.shopId} /> {r.shopName ?? ""}</> : "—") },
    { title: t("images.uploader"), width: 140, render: (_, r) => r.uploader ?? "—" },
    { title: t("queue.requestedAt"), width: 160, render: (_, r) => dateTime(r.uploadedAt) },
    { title: t("images.used"), width: 80, align: "right", dataIndex: "usedBy" },
    {
      title: t("common.status"),
      width: 110,
      render: (_, r) => <Tag color={colors[r.reviewStatus]}>{t(`images.status.${r.reviewStatus}` as MessageKey)}</Tag>,
    },
    {
      title: t("common.actions"),
      width: 180,
      fixed: "right",
      render: (_, r) =>
        moderate &&
        r.reviewStatus === "PENDING" && (
          <DecideButtons
            name={r.name}
            decide={(approve, reason) => mediaApi.decide(r.key, approve, reason)}
            onDone={reload}
          />
        ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("images.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={status}
        onChange={(k) => {
          setStatus(k as MediaReviewStatus);
          toFirst();
        }}
        items={(["PENDING", "APPROVED", "REJECTED"] as const).map((s) => ({ key: s, label: t(`images.status.${s}` as MessageKey) }))}
      />
      <Input.Search
        allowClear
        placeholder={t("queue.search")}
        style={{ width: 280, marginBottom: 12 }}
        onSearch={(v) => {
          setQ(v.trim());
          toFirst();
        }}
      />
      <HpTable<AdminMedia>
        rowKey="key"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1200 }}
      />
    </Card>
  );
}
