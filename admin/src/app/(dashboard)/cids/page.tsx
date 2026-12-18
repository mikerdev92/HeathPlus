"use client";

import { App, Button, Card, Input, Modal, Popconfirm, Select, Space, Typography } from "antd";
import { HpTable } from "@/components/skeletons";
import type { ColumnsType } from "antd/es/table";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { cidsApi, errorText } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { CidStatus, IssuedCid } from "@/lib/types";

const CID = /^[A-Za-z0-9]{1,32}$/;

export default function CidsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [q, setQ] = useState("");
  const [status, setStatus] = useState<CidStatus>();
  const { page, size, setPaging, toFirst } = usePaging();
  const [issuing, setIssuing] = useState(false);
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const manage = can("cids:manage");
  const { data, loading, error, reload } = useRemote(() => cidsApi.list({ q: q || undefined, status, page, size }), [q, status, page, size]);

  async function issue() {
    const lines = text.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    const bad = lines.findIndex((l) => !CID.test(l));
    if (bad >= 0) {
      message.error(t("cids.invalid", { n: bad + 1 }));
      return;
    }
    if (!lines.length) return;
    setBusy(true);
    try {
      const r = await cidsApi.issue(lines);
      message.success(t("cids.issued", { n: r.issued }));
      if (r.skipped.length) message.info(t("cids.skipped", { list: r.skipped.slice(0, 10).join(", ") + (r.skipped.length > 10 ? "…" : "") }));
      setIssuing(false);
      setText("");
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setBusy(false);
    }
  }

  async function setCidStatus(c: IssuedCid, next: "AVAILABLE" | "REVOKED") {
    try {
      await cidsApi.setStatus(c.cid, next);
      message.success(t("common.saved"));
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  const lineCount = text.split(/\r?\n/).filter((l) => l.trim()).length;

  const columns: ColumnsType<IssuedCid> = [
    { title: "CID", dataIndex: "cid" },
    { title: t("common.status"), dataIndex: "status", width: 120, render: (v) => <StatusTag value={v} /> },
    { title: t("cids.issuedAt"), dataIndex: "issuedAt", width: 160, render: dateTime },
    { title: t("cids.registeredAt"), dataIndex: "registeredAt", width: 160, render: dateTime },
    { title: t("cids.userId"), dataIndex: "userId", width: 100, render: (v) => v ?? "—" },
    {
      title: t("common.actions"),
      width: 140,
      render: (_, c) =>
        manage &&
        (c.status === "AVAILABLE" ? (
          <Popconfirm title={t("cids.revokeConfirm", { cid: c.cid })} okButtonProps={{ danger: true }} onConfirm={() => setCidStatus(c, "REVOKED")}>
            <Button size="small" danger>
              {t("cids.revoke")}
            </Button>
          </Popconfirm>
        ) : c.status === "REVOKED" ? (
          <Button size="small" onClick={() => setCidStatus(c, "AVAILABLE")}>
            {t("cids.restore")}
          </Button>
        ) : null),
    },
  ];

  return (
    <Card
      extra={
        manage && (
          <Button type="primary" onClick={() => setIssuing(true)}>
            {t("cids.issue")}
          </Button>
        )
      }
    >
      <Space wrap style={{ marginBottom: 12 }}>
        <Input.Search allowClear placeholder={t("cids.search")} style={{ width: 240 }} onSearch={(v) => { setQ(v.trim()); toFirst(); }} />
        <Select<CidStatus>
          allowClear
          placeholder={t("common.status")}
          style={{ width: 140 }}
          value={status}
          onChange={(v) => { setStatus(v); toFirst(); }}
          options={(["AVAILABLE", "REGISTERED", "REVOKED"] as const).map((s) => ({ value: s, label: t(`status.${s}`) }))}
        />
      </Space>
      <HpTable<IssuedCid>
        rowKey="cid"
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
      <Modal open={issuing} title={t("cids.issue")} okText={t("common.confirm")} okButtonProps={{ loading: busy, disabled: !lineCount || lineCount > 1000 }} onOk={issue} onCancel={() => setIssuing(false)}>
        <Typography.Paragraph type="secondary">{t("cids.issueHint")}</Typography.Paragraph>
        <Input.TextArea rows={10} value={text} onChange={(e) => setText(e.target.value)} />
        <Typography.Text type={lineCount > 1000 ? "danger" : "secondary"}>{lineCount} / 1000</Typography.Text>
      </Modal>
    </Card>
  );
}
