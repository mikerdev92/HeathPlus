"use client";

import { ArrowLeftOutlined } from "@ant-design/icons";
import { Button, Card, Descriptions, Dropdown, Space, Tabs, Typography } from "antd";
import { SkelForm } from "@/components/skeletons";
import Link from "next/link";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { ShopEditModal, ShopStatusModal, shopActionKey } from "@/components/ShopDialogs";
import { ShopStatsPanel } from "@/components/ShopStatsPanel";
import { ShopWarehousePanel } from "@/components/ShopWarehousePanel";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { OrderTable } from "@/components/tables/OrderTable";
import { ProductTable } from "@/components/tables/ProductTable";
import { ReviewTable } from "@/components/tables/ReviewTable";
import { ThreadTable } from "@/components/tables/ThreadTable";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { shopsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Shop, ShopStatus } from "@/lib/types";

export default function ShopDetailPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const id = Number(useParams<{ id: string }>().id);
  const router = useRouter();
  const tab = useSearchParams().get("tab") ?? "listings";
  const { data, error, reload } = useRemote(() => shopsApi.get(id), [id]);
  const [editing, setEditing] = useState<Shop | null>(null);
  const [changing, setChanging] = useState<{ shop: Shop; status: ShopStatus } | null>(null);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  if (!data) return <SkelForm fields={8} />;

  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Card
        title={
          <Space>
            <Link href="/shops">
              <ArrowLeftOutlined />
            </Link>
            <Typography.Text strong>{data.name}</Typography.Text>
            <StatusTag value={data.status} />
          </Space>
        }
        extra={
          <Space>
            {can("shops:edit") && <Button onClick={() => setEditing(data)}>{t("common.edit")}</Button>}
            {can("shops:status") && (
              <Dropdown
                menu={{
                  items: (["ACTIVE", "SUSPENDED", "CLOSED"] as const)
                    .filter((x) => x !== data.status)
                    .map((x) => ({ key: x, label: t(shopActionKey[x]), danger: x !== "ACTIVE" })),
                  onClick: ({ key }) => setChanging({ shop: data, status: key as ShopStatus }),
                }}
              >
                <Button>{t("common.status")}</Button>
              </Dropdown>
            )}
          </Space>
        }
      >
        <Descriptions column={{ xs: 1, md: 2, xl: 3 }} size="small">
          <Descriptions.Item label="ID">{data.id}</Descriptions.Item>
          <Descriptions.Item label={t("shops.owner")}>{data.ownerName}</Descriptions.Item>
          <Descriptions.Item label={t("shops.ownerUserId")}>{data.ownerUserId}</Descriptions.Item>
          <Descriptions.Item label={t("shops.phone")}>{data.phone}</Descriptions.Item>
          <Descriptions.Item label={t("shops.hours")}>{data.hours}</Descriptions.Item>
          <Descriptions.Item label={t("shops.rating")}>{Number(data.rating).toFixed(2)}</Descriptions.Item>
          <Descriptions.Item label={t("shops.balance")}>{money(data.balance)}</Descriptions.Item>
          <Descriptions.Item label={t("shops.permitted")}>{data.productsPermitted}</Descriptions.Item>
          <Descriptions.Item label={t("common.created")}>{dateTime(data.createdAt)}</Descriptions.Item>
          <Descriptions.Item label={t("addr.province")}>{data.province ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("addr.city")}>{data.city ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("addr.district")}>{data.district ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("shops.address")} span={3}>
            {data.address}
          </Descriptions.Item>
        </Descriptions>
      </Card>
      <Tabs
        destroyOnHidden
        activeKey={tab}
        onChange={(k) => router.replace(`/shops/${id}?tab=${k}`, { scroll: false })}
        items={[
          { key: "listings", label: t("shops.listings"), children: <ProductTable mode="listings" shopId={id} /> },
          { key: "review", label: t("nav.review"), children: <ProductTable mode="review" shopId={id} /> },
          { key: "orders", label: t("shops.orders"), children: <OrderTable shopId={id} /> },
          { key: "reviews", label: t("shops.reviews"), children: <ReviewTable shopId={id} /> },
          { key: "threads", label: t("shops.threads"), children: <ThreadTable shopId={id} /> },
          { key: "warehouse", label: t("shops.warehouse"), children: <ShopWarehousePanel shopId={id} /> },
          ...(can("dashboard:view") ? [{ key: "stats", label: t("shops.stats"), children: <ShopStatsPanel shopId={id} /> }] : []),
        ]}
      />
      <ShopEditModal shop={editing} onClose={() => setEditing(null)} onSaved={() => { setEditing(null); reload(); }} />
      <ShopStatusModal target={changing} onClose={() => setChanging(null)} onSaved={() => { setChanging(null); reload(); }} />
    </Space>
  );
}
