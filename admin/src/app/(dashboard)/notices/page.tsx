"use client";

import { App, Button, Card, Checkbox, DatePicker, Form, Input, Modal, Popconfirm, Space, Tag, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import dayjs, { type Dayjs } from "dayjs";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, noticesApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Notice } from "@/lib/types";

type FormValues = { title: string; body: string; important: boolean; publishedAt: Dayjs | null };

export default function NoticesPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [q, setQ] = useState("");
  const { page, size, setPaging, toFirst } = usePaging();
  const [editing, setEditing] = useState<Notice | "new" | null>(null);
  const [busy, setBusy] = useState(false);
  const [form] = Form.useForm<FormValues>();
  const manage = can("notices:manage");
  const { data, loading, error, reload } = useRemote(() => noticesApi.list({ q: q || undefined, page, size }), [q, page, size]);

  function open(n: Notice | "new") {
    setEditing(n);
    form.setFieldsValue(
      n === "new"
        ? { title: "", body: "", important: false, publishedAt: dayjs() }
        : { title: n.title, body: n.body, important: n.important, publishedAt: n.publishedAt ? dayjs(n.publishedAt) : null },
    );
  }

  async function save() {
    const v = await form.validateFields();
    const body = { title: v.title.trim(), body: v.body.trim(), important: v.important, publishedAt: v.publishedAt ? v.publishedAt.toISOString() : null };
    setBusy(true);
    try {
      if (editing === "new") await noticesApi.create(body);
      else if (editing) await noticesApi.update(editing.id, body);
      message.success(t("common.saved"));
      setEditing(null);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setBusy(false);
    }
  }

  async function remove(n: Notice) {
    try {
      await noticesApi.remove(n.id);
      message.success(t("common.deleted"));
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<Notice> = [
    {
      title: t("notices.title"),
      dataIndex: "title",
      render: (v, n) => (
        <>
          {n.important && <Tag color="red">{t("notices.important")}</Tag>}
          {v}
          <Typography.Paragraph type="secondary" style={{ margin: 0 }} ellipsis={{ rows: 1 }}>
            {n.body}
          </Typography.Paragraph>
        </>
      ),
    },
    { title: t("common.status"), dataIndex: "status", width: 120, render: (v) => <StatusTag value={v} /> },
    { title: t("notices.publishAt"), dataIndex: "publishedAt", width: 160, render: dateTime },
    { title: t("common.updated"), dataIndex: "updatedAt", width: 160, render: dateTime },
    {
      title: t("common.actions"),
      width: 150,
      render: (_, n) =>
        manage && (
          <Space size={4}>
            <Button size="small" onClick={() => open(n)}>
              {t("common.edit")}
            </Button>
            <Popconfirm title={t("notices.deleteConfirm")} okButtonProps={{ danger: true }} onConfirm={() => remove(n)}>
              <Button size="small" danger>
                {t("common.delete")}
              </Button>
            </Popconfirm>
          </Space>
        ),
    },
  ];

  return (
    <Card
      extra={
        manage && (
          <Button type="primary" onClick={() => open("new")}>
            {t("notices.create")}
          </Button>
        )
      }
    >
      <Input.Search allowClear placeholder={t("notices.search")} style={{ width: 300, marginBottom: 12 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
      <HpTable<Notice>
        rowKey="id"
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
      />
      <Modal
        open={editing !== null}
        width={640}
        title={t(editing === "new" ? "notices.create" : "notices.editTitle")}
        okText={t("common.save")}
        okButtonProps={{ loading: busy }}
        onOk={save}
        onCancel={() => setEditing(null)}
      >
        <Form form={form} layout="vertical">
          <Form.Item name="title" label={t("notices.title")} rules={[{ required: true, whitespace: true }, { max: 200 }]}>
            <Input maxLength={200} showCount />
          </Form.Item>
          <Form.Item name="body" label={t("notices.body")} rules={[{ required: true, whitespace: true }, { max: 2000 }]}>
            <Input.TextArea rows={8} maxLength={2000} showCount />
          </Form.Item>
          <Form.Item name="important" valuePropName="checked">
            <Checkbox>{t("notices.important")}</Checkbox>
          </Form.Item>
          <Form.Item name="publishedAt" label={t("notices.publishAt")} extra={t("notices.publishHint")}>
            <DatePicker showTime={{ format: "HH:mm" }} format="YYYY-MM-DD HH:mm" allowClear />
          </Form.Item>
        </Form>
      </Modal>
    </Card>
  );
}
