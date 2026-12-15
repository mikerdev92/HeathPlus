"use client";

import { Form, Input, Modal } from "antd";
import { useEffect, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";

/** Asks for the reason of a reject / ban before the action runs. Stays open (with the error shown) if it fails. */
export function ReasonModal({
  open,
  title,
  danger = true,
  required = true,
  onCancel,
  onSubmit,
}: {
  open: boolean;
  title: string;
  danger?: boolean;
  required?: boolean;
  onCancel: () => void;
  onSubmit: (reason: string) => Promise<void>;
}) {
  const { t } = useI18n();
  const [form] = Form.useForm<{ reason: string }>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (open) form.resetFields();
  }, [open, form]);

  return (
    <Modal
      open={open}
      title={title}
      okText={t("common.confirm")}
      okButtonProps={{ danger, loading: busy }}
      onCancel={onCancel}
      destroyOnHidden
      onOk={async () => {
        const { reason } = await form.validateFields();
        setBusy(true);
        try {
          await onSubmit(reason?.trim() ?? "");
        } finally {
          setBusy(false);
        }
      }}
    >
      <Form form={form} layout="vertical">
        <Form.Item
          name="reason"
          label={t("common.reason")}
          rules={required ? [{ required: true, whitespace: true, message: t("common.reasonRequired") }, { max: 300 }] : [{ max: 300 }]}
        >
          <Input.TextArea rows={3} maxLength={300} showCount />
        </Form.Item>
      </Form>
    </Modal>
  );
}
