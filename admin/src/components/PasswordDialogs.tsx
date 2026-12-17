"use client";

import { Alert, App, Form, Input, Modal } from "antd";
import { useEffect, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";
import { ApiError, accessApi, authApi, errorText, tokenStorage } from "@/lib/api";

/** Same length rule as sign-up and the server: 8–128 characters. */
const MIN = 8;
const MAX = 128;

type NewPassword = { password: string; confirm: string };

/** "New password" + "Confirm": the two fields both dialogs share. */
function NewPasswordFields({ autoFocus }: { autoFocus?: boolean }) {
  const { t } = useI18n();
  return (
    <>
      <Form.Item
        name="password"
        label={t("password.new")}
        extra={t("password.rule", { min: MIN })}
        rules={[{ required: true, message: t("password.required") }, { min: MIN, max: MAX, message: t("password.rule", { min: MIN }) }]}
      >
        <Input.Password autoFocus={autoFocus} autoComplete="new-password" maxLength={MAX} />
      </Form.Item>
      <Form.Item
        name="confirm"
        label={t("password.confirm")}
        dependencies={["password"]}
        rules={[
          { required: true, message: t("password.required") },
          ({ getFieldValue }) => ({
            validator: (_, v?: string) =>
              !v || v === getFieldValue("password") ? Promise.resolve() : Promise.reject(new Error(t("password.mismatch"))),
          }),
        ]}
      >
        <Input.Password autoComplete="new-password" maxLength={MAX} />
      </Form.Item>
    </>
  );
}

/** Admin → Users: set a new password for someone (they forgot it, or it leaked). All their sign-ins end. */
export function ResetPasswordModal({ user, onClose }: { user: { id: number; displayName: string } | null; onClose: () => void }) {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [form] = Form.useForm<NewPassword>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (user) form.resetFields();
  }, [user, form]);

  return (
    <Modal
      open={!!user}
      title={t("password.resetTitle", { name: user?.displayName ?? "" })}
      okText={t("password.resetOk")}
      okButtonProps={{ danger: true }}
      confirmLoading={busy}
      onCancel={onClose}
      destroyOnHidden
      onOk={async () => {
        if (!user) return;
        const v = await form.validateFields();
        setBusy(true);
        try {
          await accessApi.resetPassword(user.id, v.password);
          message.success(t("password.resetDone"));
          onClose();
        } catch (e) {
          message.error(errorText(e, t("common.error")));
        } finally {
          setBusy(false);
        }
      }}
    >
      <Alert type="info" showIcon message={t("password.resetHint")} style={{ marginBottom: 16 }} />
      <Form form={form} layout="vertical" preserve={false}>
        <NewPasswordFields autoFocus />
      </Form>
    </Modal>
  );
}

/** Header → Change my password. This browser stays signed in; every other sign-in of the account ends. */
export function ChangePasswordModal({ open, onClose }: { open: boolean; onClose: () => void }) {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [form] = Form.useForm<NewPassword & { current: string }>();
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (open) form.resetFields();
  }, [open, form]);

  return (
    <Modal
      open={open}
      title={t("password.changeTitle")}
      okText={t("password.changeOk")}
      confirmLoading={busy}
      onCancel={onClose}
      destroyOnHidden
      onOk={async () => {
        const v = await form.validateFields();
        setBusy(true);
        try {
          tokenStorage.set(await authApi.changePassword(v.current, v.password, v.confirm));
          message.success(t("password.changeDone"));
          onClose();
        } catch (e) {
          if (e instanceof ApiError && e.code === "WRONG_PASSWORD") {
            form.setFields([{ name: "current", errors: [t("password.wrong")] }]);
          } else if (e instanceof ApiError && e.code === "SAME_PASSWORD") {
            form.setFields([{ name: "password", errors: [t("password.same")] }]);
          } else {
            message.error(errorText(e, t("common.error")));
          }
        } finally {
          setBusy(false);
        }
      }}
    >
      <Alert type="info" showIcon message={t("password.changeHint")} style={{ marginBottom: 16 }} />
      <Form form={form} layout="vertical" preserve={false}>
        <Form.Item name="current" label={t("password.current")} rules={[{ required: true, message: t("password.required") }]}>
          <Input.Password autoFocus autoComplete="current-password" maxLength={MAX} />
        </Form.Item>
        <NewPasswordFields />
      </Form>
    </Modal>
  );
}
