"use client";

import { Descriptions, Drawer, Table, Typography } from "antd";
import { SkelForm } from "@/components/skeletons";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { productsApi } from "@/lib/api";
import type { Variant } from "@/lib/types";

export function ProductDrawer({ id, onClose, extra }: { id: number | null; onClose: () => void; extra?: React.ReactNode }) {
  const { t } = useI18n();
  const { data, error, reload } = useRemote(() => (id ? productsApi.get(id) : Promise.resolve(undefined)), [id]);
  return (
    <Drawer open={id !== null} onClose={onClose} width={640} title={data?.name ?? t("common.details")} extra={extra} destroyOnHidden>
      {error ? (
        <ErrorState error={error} onRetry={reload} />
      ) : !data || data.id !== id ? (
        <SkelForm fields={8} />
      ) : (
        <>
          <Descriptions column={2} size="small" bordered>
            <Descriptions.Item label={t("products.number")}>{data.number}</Descriptions.Item>
            <Descriptions.Item label={t("products.inventoryId")}>{data.inventoryId}</Descriptions.Item>
            <Descriptions.Item label={t("common.kind")}>{t(`kind.${data.kind}`)}</Descriptions.Item>
            <Descriptions.Item label={t("common.status")}>
              <StatusTag value={data.listingStatus ?? data.reviewStatus} />
            </Descriptions.Item>
            <Descriptions.Item label={t("products.price")}>{money(data.price)} {data.currency}</Descriptions.Item>
            <Descriptions.Item label={t("products.minPrice")}>{money(data.minPrice)}</Descriptions.Item>
            <Descriptions.Item label={t("products.stock")}>{data.stock ?? "—"}</Descriptions.Item>
            <Descriptions.Item label={t("products.sales")}>{data.sales}</Descriptions.Item>
            <Descriptions.Item label={t("products.submitted")}>{dateTime(data.submittedAt)}</Descriptions.Item>
            <Descriptions.Item label={t("products.approved")}>{dateTime(data.approvedAt)}</Descriptions.Item>
            <Descriptions.Item label={t("common.shopId")}>{data.shopId}</Descriptions.Item>
            {data.banReason && <Descriptions.Item label={t("products.banReason")}>{data.banReason}</Descriptions.Item>}
            {data.rejectReason && <Descriptions.Item label={t("products.rejectReason")}>{data.rejectReason}</Descriptions.Item>}
          </Descriptions>
          <Typography.Title level={5} style={{ marginTop: 16 }}>
            {t("products.description")}
          </Typography.Title>
          <Typography.Paragraph style={{ whiteSpace: "pre-wrap" }}>{data.description || "—"}</Typography.Paragraph>
          {data.variants.length > 0 && (
            <>
              <Typography.Title level={5}>{t("products.variants")}</Typography.Title>
              <Table<Variant>
                rowKey="id"
                size="small"
                pagination={false}
                dataSource={data.variants}
                columns={[
                  {
                    title: t("products.variants"),
                    dataIndex: "spec",
                    render: (v, r) => (
                      <span>
                        {r.swatch !== null && (
                          <span
                            style={{
                              display: "inline-block",
                              width: 12,
                              height: 12,
                              marginRight: 6,
                              border: "1px solid var(--hp-border)",
                              background: `#${r.swatch.toString(16).padStart(6, "0")}`,
                            }}
                          />
                        )}
                        {v}
                      </span>
                    ),
                  },
                  { title: t("products.inventoryId"), dataIndex: "inventoryId", render: (v: string | undefined) => v || "—" },
                  { title: t("products.price"), dataIndex: "price", render: money },
                  { title: t("products.stock"), dataIndex: "stock" },
                ]}
              />
            </>
          )}
        </>
      )}
    </Drawer>
  );
}
