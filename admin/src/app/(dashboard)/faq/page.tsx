"use client";

import { Alert, App, Button, Card, Form, Input, InputNumber, Modal, Popconfirm, Select, Space, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import { PlusOutlined } from "@ant-design/icons";
import type { ColumnsType } from "antd/es/table";
import { useMemo, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { errorText, faqApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { FAQ_LINKS, FAQ_TYPES, type Faq, type FaqBody, type FaqType } from "@/lib/types";

type Editing = { id: number | null; values: FaqBody };

/** A new question goes after the last one of its type. */
const nextPosition = (all: Faq[], type: FaqType) => Math.min(9999, Math.max(-1, ...all.filter((f) => f.type === type).map((f) => f.position)) + 1);

/**
 * Admin website: the shop app's FAQ. The list is small (the app loads it whole), so filtering and search are
 * local. Questions show grouped by type, ordered by position within the type.
 */
export default function FaqPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [type, setType] = useState<FaqType>();
  const [q, setQ] = useState("");
  const [editing, setEditing] = useState<Editing | null>(null);
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<FaqBody>();
  const { data, loading, error, reload } = useRemote(() => faqApi.list(), []);
  const manage = can("faq:manage");

  const rows = useMemo(() => {
    const needle = q.toLowerCase();
    return (data ?? [])
      .filter((f) => (!type || f.type === type) && (!needle || f.question.toLowerCase().includes(needle) || f.answer.toLowerCase().includes(needle)));
  }, [data, type, q]);

  async function save() {
    const values = await form.validateFields();
    if (!editing) return;
    setBusy(true);
    try {
      const body = { ...values, question: values.question.trim(), answer: values.answer.trim() };
      await (editing.id === null ? faqApi.create(body) : faqApi.update(editing.id, body));
      message.success(t("common.saved"));
      setEditing(null);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setBusy(false);
    }
  }

  async function remove(id: number) {
    try {
      await faqApi.remove(id);
      message.success(t("common.deleted"));
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Faq> = [
    { title: t("faq.position"), width: 100, align: "right", dataIndex: "position" },
    { title: t("faq.type"), width: 130, render: (_, f) => <Tag>{t(`faq.type.${f.type}` as MessageKey)}</Tag> },
    {
      title: t("faq.question"),
      width: 420,
      render: (_, f) => (
        <>
          <Typography.Text strong>{f.question}</Typography.Text>
          <Typography.Paragraph type="secondary" style={{ margin: 0, whiteSpace: "pre-wrap" }} ellipsis={{ rows: 2, expandable: true, symbol: "more" }}>
            {f.answer}
          </Typography.Paragraph>
        </>
      ),
    },
    { title: t("faq.link"), width: 170, render: (_, f) => t(`faq.link.${f.link}` as MessageKey) },
    {
      title: t("common.actions"),
      width: 150,
      fixed: "right",
      render: (_, f) => (
        <Space size={4}>
          {manage && (
            <Button size="small" onClick={() => setEditing({ id: f.id, values: { type: f.type, question: f.question, answer: f.answer, link: f.link, position: f.position } })}>
              {t("common.edit")}
            </Button>
          )}
          {can("faq:delete") && (
            <Popconfirm title={t("faq.deleteConfirm")} okButtonProps={{ danger: true }} onConfirm={() => remove(f.id)}>
              <Button size="small" danger>{t("common.delete")}</Button>
            </Popconfirm>
          )}
        </Space>
      ),
    },
  ];

  return (
    <Card>
      <Alert type="info" showIcon message={t("faq.hint")} style={{ marginBottom: 12 }} />
      <Space wrap style={{ marginBottom: 12 }}>
        <Select<FaqType>
          allowClear
          placeholder={t("faq.type")}
          style={{ width: 180 }}
          value={type}
          onChange={setType}
          options={FAQ_TYPES.map((k) => ({ value: k, label: t(`faq.type.${k}` as MessageKey) }))}
        />
        <Input.Search allowClear placeholder={t("common.search")} style={{ width: 280 }} onSearch={(v) => setQ(v.trim())} onChange={(e) => !e.target.value && setQ("")} />
        {manage && (
          <Button
            type="primary"
            icon={<PlusOutlined />}
            onClick={() => setEditing({ id: null, values: { type: type ?? "ORDERS", question: "", answer: "", link: "ORDERS", position: nextPosition(data ?? [], type ?? "ORDERS") } })}
          >
            {t("faq.add")}
          </Button>
        )}
      </Space>
      <HpTable
        rowKey="id"
        columns={columns}
        dataSource={rows}
        loading={loading}
        pagination={{ defaultPageSize: 20, showSizeChanger: true, showTotal: (n) => t("common.total", { n }) }}
        scroll={{ x: 1000 }}
      />
      <Modal
        open={!!editing}
        title={editing?.id === null ? t("faq.add") : t("faq.editTitle")}
        okText={t("common.save")}
        cancelText={t("common.cancel")}
        okButtonProps={{ loading: busy }}
        onCancel={() => setEditing(null)}
        onOk={() => save().catch(() => undefined)}
        destroyOnHidden
        width={640}
      >
        <Form form={form} layout="vertical" preserve={false} initialValues={editing?.values}>
          <Space style={{ width: "100%" }} styles={{ item: { flex: 1 } }}>
            <Form.Item name="type" label={t("faq.type")} rules={[{ required: true }]}>
              <Select options={FAQ_TYPES.map((k) => ({ value: k, label: t(`faq.type.${k}` as MessageKey) }))} />
            </Form.Item>
            <Form.Item name="link" label={t("faq.link")} rules={[{ required: true }]}>
              <Select options={FAQ_LINKS.map((k) => ({ value: k, label: t(`faq.link.${k}` as MessageKey) }))} />
            </Form.Item>
            <Form.Item name="position" label={t("faq.position")} rules={[{ required: true }]}>
              <InputNumber min={0} max={9999} precision={0} style={{ width: "100%" }} />
            </Form.Item>
          </Space>
          <Form.Item name="question" label={t("faq.question")} rules={[{ required: true, whitespace: true }, { max: 300 }]}>
            <Input maxLength={300} showCount />
          </Form.Item>
          <Form.Item name="answer" label={t("faq.answer")} rules={[{ required: true, whitespace: true }, { max: 2000 }]}>
            <Input.TextArea rows={6} maxLength={2000} showCount />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
}
