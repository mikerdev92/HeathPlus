"use client";

import { App, Form, Input, InputNumber, Modal } from "antd";
import { useEffect, useState } from "react";
import { AddressFormFields } from "@/components/AddressPicker";
import { ReasonModal } from "@/components/ReasonModal";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, shopsApi } from "@/lib/api";
import { mobileItem } from "@/lib/mobile";
import type { Shop, ShopStatus, ShopUpdate } from "@/lib/types";

/** Edit a shop's details (operators and admins). */
export function ShopEditModal({ shop, onClose, onSaved }: { shop: Shop | null; onClose: () => void; onSaved: (s: Shop) => void }) {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [form] = Form.useForm<ShopUpdate>();
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (shop) form.setFieldsValue({ ...shop, country: shop.country || "China" });
  }, [shop, form]);
  return (
    <Modal
      open={shop !== null}
      title={t("shops.editTitle")}
      okText={t("common.save")}
      okButtonProps={{ loading: busy }}
      onCancel={onClose}
      destroyOnHidden
      onOk={async () => {
        const values = await form.validateFields();
        setBusy(true);
        try {
          const saved = await shopsApi.update(shop!.id, values);
          message.success(t("common.saved"));
          onSaved(saved);
        } catch (e) {
          message.error(errorText(e, t("common.error")));
        } finally {
          setBusy(false);
        }
      }}
    >
      <Form form={form} layout="vertical">
        <Form.Item name="name" label={t("shops.name")} rules={[{ required: true, whitespace: true }, { max: 100 }]}>
          <Input />
        </Form.Item>
        <Form.Item name="ownerName" label={t("shops.owner")} rules={[{ required: true, whitespace: true }, { max: 100 }]}>
          <Input />
        </Form.Item>
        <Form.Item name="phone" label={t("shops.phone")} {...mobileItem(t("users.mobileRule"), t("common.mobilePrefix"), true)}>
          <Input maxLength={11} inputMode="numeric" />
        </Form.Item>
        <AddressFormFields required />
        <Form.Item name="address" label={t("shops.street")} rules={[{ required: true, whitespace: true }, { max: 300 }]}>
          <Input.TextArea rows={2} />
        </Form.Item>
        <Form.Item name="hours" label={t("shops.hours")} rules={[{ required: true }, { max: 60 }]}>
          <Input />
        </Form.Item>
        <Form.Item name="productsPermitted" label={t("shops.permitted")} rules={[{ required: true }]}>
          <InputNumber min={0} max={100000} style={{ width: "100%" }} />
        </Form.Item>
      </Form>
    </Modal>
  );
}

const ACTION_KEY = { ACTIVE: "shops.reactivate", SUSPENDED: "shops.suspend", CLOSED: "shops.close" } as const;

/** Suspend / close / reactivate (admins), with a reason kept in the audit log. */
export function ShopStatusModal({
  target,
  onClose,
  onSaved,
}: {
  target: { shop: Shop; status: ShopStatus } | null;
  onClose: () => void;
  onSaved: (s: Shop) => void;
}) {
  const { t } = useI18n();
  const { message } = App.useApp();
  return (
    <ReasonModal
      open={target !== null}
      required={target?.status !== "ACTIVE"}
      danger={target?.status !== "ACTIVE"}
      title={target ? `${t("shops.statusTitle", { action: t(ACTION_KEY[target.status]), name: target.shop.name })} ${t("shops.statusHint")}` : ""}
      onCancel={onClose}
      onSubmit={async (reason) => {
        if (!target) return;
        try {
          const saved = await shopsApi.setStatus(target.shop.id, target.status, reason || undefined);
          message.success(t("common.saved"));
          onSaved(saved);
        } catch (e) {
          message.error(errorText(e, t("common.error")));
        }
      }}
    />
  );
}

export const shopActionKey = ACTION_KEY;
