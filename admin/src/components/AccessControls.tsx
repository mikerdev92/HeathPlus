"use client";

import { Alert, App, Form, Input, Modal, Radio, Select, Space, Tag, Typography } from "antd";
import { useEffect, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { accessApi, ApiError, errorText } from "@/lib/api";
import type { Access, AccessLevel, NewStaffAccount } from "@/lib/types";

/** Admin-website access as a tag; nothing for ordinary accounts. */
export function AccessTag({ level }: { level: AccessLevel | undefined }) {
  const { t } = useI18n();
  if (!level || level === "NONE") return <>—</>;
  return <Tag color={level === "ADMIN" ? "red" : "orange"}>{t(`access.${level}`)}</Tag>;
}

/** Backend codes of the access API in the page's language. */
function accessError(e: unknown, t: (k: MessageKey) => string): string {
  if (e instanceof ApiError) {
    if (e.code === "OWN_ACCESS") return t("access.errOwn");
    if (e.code === "LAST_ADMIN") return t("access.errLastAdmin");
    if (e.code === "EMAIL_TAKEN") return t("access.errEmailTaken");
  }
  return errorText(e, t("common.error"));
}

/** Changes one account's access. [self]: the signed-in admin (cannot change their own). */
export function AccessModal({
  target,
  self,
  onClose,
  onSaved,
}: {
  target: { userId: number; name: string; level: AccessLevel; isAppUser: boolean } | null;
  self: boolean;
  onClose: () => void;
  onSaved: (a: Access) => void;
}) {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [level, setLevel] = useState<AccessLevel>("NONE");
  const [saving, setSaving] = useState(false);
  // Keyed on the account, not the object: a re-render of the page behind must not reset the choice.
  useEffect(() => setLevel(target?.level ?? "NONE"), [target?.userId, target?.level]);

  async function save() {
    if (!target) return;
    setSaving(true);
    try {
      const saved = await accessApi.set(target.userId, level);
      message.success(t("common.saved"));
      onSaved(saved);
    } catch (e) {
      message.error(accessError(e, t));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal
      open={target !== null}
      title={t("access.title", { name: target?.name ?? "" })}
      onCancel={onClose}
      onOk={save}
      okText={t("common.save")}
      okButtonProps={{ disabled: self || level === target?.level, danger: level === "ADMIN" && target?.level !== "ADMIN" }}
      confirmLoading={saving}
      destroyOnHidden
    >
      {self ? (
        <Alert type="info" showIcon message={t("access.errOwn")} />
      ) : (
        <Space direction="vertical" size={12} style={{ width: "100%" }}>
          <Radio.Group value={level} onChange={(e) => setLevel(e.target.value)}>
            <Space direction="vertical">
              {(["NONE", "OPERATOR", "ADMIN"] as const).map((l) => (
                <Radio key={l} value={l}>
                  <Typography.Text strong>{t(`access.${l}`)}</Typography.Text>
                  <br />
                  <Typography.Text type="secondary">{t(`access.${l}.hint`)}</Typography.Text>
                </Radio>
              ))}
            </Space>
          </Radio.Group>
          {level !== "NONE" && target?.isAppUser && <Alert type="info" showIcon message={t("access.appUserSignIn")} />}
          {level === "ADMIN" && target?.level !== "ADMIN" && <Alert type="warning" showIcon message={t("access.adminWarning")} />}
          <Typography.Text type="secondary">{t("access.whenApplied")}</Typography.Text>
        </Space>
      )}
    </Modal>
  );
}

/** A new email + password account for this website. */
export function NewStaffModal({ open, onClose, onSaved }: { open: boolean; onClose: () => void; onSaved: (a: Access) => void }) {
  const { t, locale } = useI18n();
  const { message } = App.useApp();
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);

  async function save() {
    const v = await form.validateFields();
    const body: NewStaffAccount = { email: v.email.trim(), displayName: v.displayName.trim(), password: v.password, level: v.level, locale: v.locale };
    setSaving(true);
    try {
      const saved = await accessApi.create(body);
      message.success(t("access.created", { email: saved.email ?? "" }));
      form.resetFields();
      onSaved(saved);
    } catch (e) {
      message.error(accessError(e, t));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal open={open} title={t("access.newAccount")} onCancel={onClose} onOk={save} okText={t("access.create")} confirmLoading={saving} destroyOnHidden forceRender>
      <Form form={form} layout="vertical" requiredMark={false} initialValues={{ level: "OPERATOR", locale }}>
        <Form.Item name="email" label={t("users.email")} rules={[{ required: true, type: "email", max: 320 }]}>
          <Input autoComplete="off" maxLength={320} />
        </Form.Item>
        <Form.Item name="displayName" label={t("users.name")} rules={[{ required: true, whitespace: true, max: 100 }]}>
          <Input maxLength={100} />
        </Form.Item>
        <Form.Item name="password" label={t("auth.password")} rules={[{ required: true, min: 8, max: 128, message: t("access.passwordRule") }]} extra={t("access.passwordHint")}>
          <Input.Password autoComplete="new-password" maxLength={128} />
        </Form.Item>
        <Form.Item
          name="confirm"
          label={t("access.passwordConfirm")}
          dependencies={["password"]}
          rules={[
            { required: true, message: t("access.passwordMismatch") },
            ({ getFieldValue }) => ({
              validator: (_, v) => (!v || v === getFieldValue("password") ? Promise.resolve() : Promise.reject(new Error(t("access.passwordMismatch")))),
            }),
          ]}
        >
          <Input.Password autoComplete="new-password" maxLength={128} />
        </Form.Item>
        <Form.Item name="level" label={t("access.level")}>
          <Radio.Group options={(["OPERATOR", "ADMIN"] as const).map((l) => ({ value: l, label: t(`access.${l}`) }))} />
        </Form.Item>
        <Form.Item name="locale" label={t("users.locale")}>
          <Select options={[{ value: "en", label: "English" }, { value: "zh-CN", label: "简体中文" }]} />
        </Form.Item>
      </Form>
    </Modal>
  );
}
