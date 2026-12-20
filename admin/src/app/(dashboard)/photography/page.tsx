"use client";

import { Alert, App, Button, Card, DatePicker, Form, Input, Modal, Popconfirm, Tabs, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import dayjs, { type Dayjs } from "dayjs";
import { useState } from "react";
import { ShopLink } from "@/components/DecideButtons";
import { ErrorState } from "@/components/ErrorState";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { errorText, photoRequestsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { PhotoRequest, PhotoStatus } from "@/lib/types";

const colors: Record<PhotoStatus, string> = { SUBMITTED: "gold", ACCEPTED: "blue", PROGRESSING: "geekblue" };

/** Admin website: shops' product photography requests — accept with the expected date, then start the shoot. */
export default function PhotographyPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [status, setStatus] = useState<PhotoStatus>("SUBMITTED");
  const [q, setQ] = useState("");
  const [accepting, setAccepting] = useState<PhotoRequest | null>(null);
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<{ expectedDate: Dayjs; photographerName: string; photographerPhone: string }>();
  const { page, size, setPaging, toFirst } = usePaging();
  const { data, loading, error, reload } = useRemote(() => photoRequestsApi.list({ status, q: q || undefined, page, size }), [status, q, page, size]);
  const moderate = can("services:moderate");

  async function move(r: PhotoRequest, to: PhotoStatus, expectedDate?: string, photographer?: { name: string; phone: string }) {
    setBusy(true);
    try {
      await photoRequestsApi.move(r.id, to, expectedDate, photographer);
      message.success(t("common.done"));
      setAccepting(null);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setBusy(false);
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<PhotoRequest> = [
    { title: t("photo.number"), width: 170, render: (_, r) => <><div>{r.number}</div><Tag>{t(`kind.${r.kind}` as MessageKey)}</Tag></> },
    { title: t("common.shop"), width: 80, render: (_, r) => <ShopLink id={r.shopId} /> },
    { title: t("photo.products"), width: 100, align: "right", dataIndex: "productCount" },
    {
      title: t("photo.address"),
      render: (_, r) => (
        <Typography.Paragraph style={{ margin: 0 }} ellipsis={{ rows: 2, expandable: true, symbol: "more" }}>
          {[r.address, r.building, r.way].filter(Boolean).join(" · ")}
        </Typography.Paragraph>
      ),
    },
    { title: t("photo.contact"), width: 140, dataIndex: "contact" },
    {
      title: t("photo.note"),
      width: 200,
      render: (_, r) => <Typography.Paragraph style={{ margin: 0 }} ellipsis={{ rows: 2, expandable: true, symbol: "more" }}>{r.note || "—"}</Typography.Paragraph>,
    },
    { title: t("queue.requestedAt"), width: 150, render: (_, r) => dateTime(r.requestedAt) },
    { title: t("photo.expected"), width: 120, render: (_, r) => r.expectedDate ?? "—" },
    {
      title: t("photo.photographer"),
      width: 160,
      render: (_, r) => (r.photographerName ? <><div>{r.photographerName}</div><Typography.Text type="secondary">{r.photographerPhone}</Typography.Text></> : "—"),
    },
    { title: t("common.status"), width: 110, render: (_, r) => <Tag color={colors[r.status]}>{t(`photo.status.${r.status}`)}</Tag> },
    {
      title: t("common.actions"),
      width: 150,
      fixed: "right",
      render: (_, r) =>
        moderate &&
        (r.status === "SUBMITTED" ? (
          <Button size="small" type="primary" onClick={() => setAccepting(r)}>
            {t("photo.accept")}
          </Button>
        ) : r.status === "ACCEPTED" ? (
          <Popconfirm title={t("photo.startConfirm", { n: r.number })} onConfirm={() => move(r, "PROGRESSING")}>
            <Button size="small">{t("photo.start")}</Button>
          </Popconfirm>
        ) : null),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("photo.hint")} style={{ marginBottom: 12 }} />
      <Tabs
        activeKey={status}
        onChange={(k) => { setStatus(k as PhotoStatus); toFirst(); }}
        items={(["SUBMITTED", "ACCEPTED", "PROGRESSING"] as const).map((s) => ({ key: s, label: t(`photo.status.${s}`) }))}
      />
      <Input.Search allowClear placeholder={t("queue.search")} style={{ width: 280, marginBottom: 12 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
      <HpTable<PhotoRequest>
        rowKey="id"
        columns={columns}
        dataSource={data?.items}
        loading={loading}
        pagination={{
          current: page, pageSize: size, total: data?.total ?? 0, showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }), onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1610 }}
      />
      <Modal
        open={!!accepting}
        title={t("photo.acceptTitle", { n: accepting?.number ?? "" })}
        okText={t("common.confirm")}
        cancelText={t("common.cancel")}
        okButtonProps={{ loading: busy }}
        onCancel={() => setAccepting(null)}
        destroyOnHidden
        onOk={async () => {
          const v = await form.validateFields();
          if (accepting) {
            await move(accepting, "ACCEPTED", v.expectedDate.format("YYYY-MM-DD"), { name: v.photographerName.trim(), phone: v.photographerPhone.trim() });
          }
        }}
      >
        <Form form={form} layout="vertical" preserve={false} initialValues={{ expectedDate: dayjs().add(3, "day") }}>
          <Form.Item name="expectedDate" label={t("photo.expected")} rules={[{ required: true }]}>
            <DatePicker style={{ width: "100%" }} disabledDate={(d) => d.isBefore(dayjs(), "day")} />
          </Form.Item>
          <Form.Item name="photographerName" label={t("photo.photographerName")} rules={[{ required: true, whitespace: true }]}>
            <Input maxLength={50} autoComplete="off" />
          </Form.Item>
          <Form.Item
            name="photographerPhone"
            label={t("photo.photographerPhone")}
            rules={[{ required: true, whitespace: true }, { pattern: /^\s*\+?[0-9][0-9 -]{4,18}[0-9]\s*$/, message: t("photo.phoneInvalid") }]}
          >
            <Input maxLength={20} inputMode="tel" autoComplete="off" />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
}
