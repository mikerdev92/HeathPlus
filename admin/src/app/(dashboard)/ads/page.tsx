"use client";

import { Alert, App, Badge, Button, Card, Descriptions, Image, Input, Popconfirm, Select, Space, Tabs, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { ReasonModal } from "@/components/ReasonModal";
import { StatusTag } from "@/components/StatusTag";
import { dateTime, money } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { adsApi, errorText, publicUrl } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Ad, AdKind, AdStatus } from "@/lib/types";

const KINDS: AdKind[] = ["NEWS", "IMAGE", "CENSOR_NEWS", "CENSOR_IMAGE"];
const censored = (k: AdKind) => k === "CENSOR_NEWS" || k === "CENSOR_IMAGE";

/** The moves the server allows from an ad's status (AdService.decide); rejecting always needs a reason. */
function moves(a: Ad): AdStatus[] {
  if (censored(a.kind)) {
    if (a.status === "SUBMITTED") return ["UNDER_REVIEW", "APPROVED", "REJECTED"];
    if (a.status === "UNDER_REVIEW") return ["APPROVED", "REJECTED"];
    return [];
  }
  if (a.status === "PAY_CONFIRM") return ["WAITING_DISPLAY", "REJECTED"];
  if (a.status === "WAITING_DISPLAY" || a.status === "DISPLAYING") return ["REJECTED"];
  return [];
}

/** Admin website: notice news and image ads of every shop — payment checks, censorship review and rejections. */
export default function AdsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [kind, setKind] = useState<AdKind>();
  const [status, setStatus] = useState<string>("ALL");
  const [q, setQ] = useState("");
  const [rejecting, setRejecting] = useState<Ad | null>(null);
  const { page, size, setPaging, toFirst } = usePaging();
  const moderate = can("services:moderate");

  const { data, loading, error, reload } = useRemote(
    () => adsApi.list({ kind, status: status === "ALL" ? undefined : (status as AdStatus), q: q || undefined, page, size }),
    [kind, status, q, page, size],
  );

  async function move(a: Ad, to: AdStatus, reason?: string) {
    try {
      await adsApi.decide(a.id, to, reason);
      message.success(t("common.done"));
      setRejecting(null);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Ad> = [
    {
      title: t("ads.title"),
      width: 260,
      render: (_, a) => (
        <>
          <Typography.Text strong>{a.title}</Typography.Text>
          <div>
            <Tag>{t(`ads.kind.${a.kind}` as MessageKey)}</Tag>
          </div>
        </>
      ),
    },
    { title: t("common.shop"), width: 80, render: (_, a) => <ShopLink id={a.shopId} /> },
    { title: t("ads.period"), width: 200, render: (_, a) => `${a.displayFrom} → ${a.displayTo}` },
    {
      title: t("ads.paid"),
      width: 130,
      align: "right",
      render: (_, a) => (censored(a.kind) ? "—" : a.byPoints ? `${Number(a.paid)} (${t("ads.byPoints")})` : money(a.paid)),
    },
    { title: t("ads.visitors"), width: 120, align: "right", render: (_, a) => `${a.todayVisitors} / ${a.totalVisitors}` },
    { title: t("queue.requestedAt"), width: 150, render: (_, a) => dateTime(a.requestedAt) },
    {
      title: t("common.status"),
      width: 170,
      render: (_, a) => (
        <>
          <StatusTag value={a.status} />
          {a.rejectReason && (
            <Typography.Paragraph type="secondary" style={{ margin: 0, fontSize: 12 }} ellipsis={{ rows: 2, tooltip: a.rejectReason }}>
              {a.rejectReason}
            </Typography.Paragraph>
          )}
        </>
      ),
    },
    {
      title: t("common.actions"),
      width: 260,
      fixed: "right",
      render: (_, a) => {
        if (!moderate) return null;
        const m = moves(a);
        return (
          <Space size={4} wrap>
            {m.includes("WAITING_DISPLAY") && (
              <Popconfirm title={t("ads.paymentChecked") + "?"} onConfirm={() => move(a, "WAITING_DISPLAY")}>
                <Button size="small" type="primary">{t("ads.paymentChecked")}</Button>
              </Popconfirm>
            )}
            {m.includes("UNDER_REVIEW") && (
              <Button size="small" onClick={() => move(a, "UNDER_REVIEW")}>{t("ads.startReview")}</Button>
            )}
            {m.includes("APPROVED") && (
              <Popconfirm title={t("queue.approveConfirm", { name: a.title })} onConfirm={() => move(a, "APPROVED")}>
                <Button size="small" type="primary">{t("queue.approve")}</Button>
              </Popconfirm>
            )}
            {m.includes("REJECTED") && (
              <Button size="small" danger onClick={() => setRejecting(a)}>{t("queue.reject")}</Button>
            )}
          </Space>
        );
      },
    },
  ];

  const counts = data?.counts ?? {};
  const tabs = ["ALL", ...(kind ? (censored(kind) ? ["SUBMITTED", "UNDER_REVIEW", "APPROVED", "REJECTED"] : ["PAY_CONFIRM", "WAITING_DISPLAY", "DISPLAYING", "REJECTED"]) : Object.keys(counts).filter((k) => k !== "ALL"))];

  return (
    <Card>
      <Alert type="info" showIcon message={t("ads.hint")} style={{ marginBottom: 12 }} />
      <Space wrap style={{ marginBottom: 4 }}>
        <Select<AdKind>
          allowClear
          placeholder={t("ads.kind")}
          style={{ width: 200 }}
          value={kind}
          onChange={(v) => { setKind(v); setStatus("ALL"); toFirst(); }}
          options={KINDS.map((k) => ({ value: k, label: t(`ads.kind.${k}` as MessageKey) }))}
        />
        <Input.Search allowClear placeholder={t("ads.title")} style={{ width: 280 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
      </Space>
      <Tabs
        activeKey={status}
        onChange={(k) => { setStatus(k); toFirst(); }}
        items={tabs.map((s) => ({
          key: s,
          label: (
            <span>
              {s === "ALL" ? t("common.all") : t(`status.${s}` as MessageKey)} <Badge count={counts[s] ?? 0} overflowCount={9999} showZero color="#bfbfbf" />
            </span>
          ),
        }))}
      />
      <HpTable<Ad>
        rowKey="id"
        columns={columns}
        dataSource={data?.page.items}
        loading={loading}
        expandable={{
          expandedRowRender: (a) => (
            <Descriptions size="small" column={1} bordered>
              <Descriptions.Item label={t("ads.content")}>
                <Typography.Paragraph style={{ margin: 0, whiteSpace: "pre-wrap" }} ellipsis={{ rows: 6, expandable: true, symbol: "more" }}>
                  {a.content}
                </Typography.Paragraph>
              </Descriptions.Item>
              {a.description && <Descriptions.Item label={t("photo.note")}>{a.description}</Descriptions.Item>}
              {a.contactInfo && <Descriptions.Item label={t("ads.contact")}>{a.contactInfo}</Descriptions.Item>}
              {a.additionalInfo && <Descriptions.Item label={t("ads.extra")}>{a.additionalInfo}</Descriptions.Item>}
              {(a.imageUrls?.length ? a.imageUrls : a.imageUrl ? [a.imageUrl] : []).length > 0 && (
                <Descriptions.Item label={t("ads.image")}>
                  {/* Every picture of the slideshow, in show order; click one to see it large and step through them. */}
                  <Image.PreviewGroup>
                    <Space wrap>
                      {(a.imageUrls?.length ? a.imageUrls : [a.imageUrl as string]).map((u, i) => (
                        <Image key={`${u}-${i}`} src={publicUrl(u)} alt={`${a.title} (${i + 1})`} width={120} />
                      ))}
                    </Space>
                  </Image.PreviewGroup>
                </Descriptions.Item>
              )}
            </Descriptions>
          ),
        }}
        pagination={{
          current: page, pageSize: size, total: data?.page.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1500 }}
      />
      <ReasonModal
        open={!!rejecting}
        title={t("queue.rejectTitle", { name: rejecting?.title ?? "" })}
        onCancel={() => setRejecting(null)}
        onSubmit={(reason) => (rejecting ? move(rejecting, "REJECTED", reason) : Promise.resolve())}
      />
    </Card>
  );
}
