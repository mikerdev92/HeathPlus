"use client";

import { Alert, App, Button, Card, Form, Input, InputNumber, Select, Switch, Typography } from "antd";
import { SkelForm } from "@/components/skeletons";
import { useEffect, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { dateTime } from "@/components/format";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, settingsApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { PlatformSettings } from "@/lib/types";

type Values = Omit<PlatformSettings, "updatedAt" | "updatedBy">;

/** Platform settings stored in shops-service; the app and shop APIs apply them (see SettingsService). */
export default function SettingsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const editable = can("settings:manage");
  const [form] = Form.useForm<Values>();
  const [saving, setSaving] = useState(false);
  const { data, error, reload } = useRemote(() => settingsApi.get(), []);
  const maintenance = Form.useWatch("maintenanceMode", form);

  useEffect(() => {
    if (data) form.setFieldsValue(data);
  }, [data, form]);

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;
  if (!data) return <SkelForm fields={8} />;

  async function save(values: Values) {
    setSaving(true);
    try {
      await settingsApi.update({ ...values, maintenanceMessage: values.maintenanceMessage?.trim() || null });
      message.success(t("settings.saved"));
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Card title={t("settings.title")} style={{ maxWidth: 680 }} extra={<Typography.Text type="secondary">{t("settings.updated", { at: dateTime(data.updatedAt) })}</Typography.Text>}>
      {!editable && <Alert type="info" showIcon message={t("settings.readOnly")} style={{ marginBottom: 16 }} />}
      <Form<Values> form={form} layout="vertical" disabled={!editable} onFinish={save}>
        <Form.Item name="defaultLocale" label={t("settings.defaultLocale")} rules={[{ required: true }]}>
          <Select
            options={[
              { value: "en", label: "English" },
              { value: "zh-CN", label: "简体中文" },
            ]}
          />
        </Form.Item>
        <Form.Item name="maintenanceMode" label={t("settings.maintenance")} valuePropName="checked" extra={t("settings.maintenanceHint")}>
          <Switch />
        </Form.Item>
        {maintenance && (
          <Form.Item name="maintenanceMessage" label={t("settings.maintenanceMessage")} rules={[{ max: 300 }]}>
            <Input.TextArea rows={2} maxLength={300} showCount />
          </Form.Item>
        )}
        <Form.Item name="lowStockThreshold" label={t("settings.lowStock")} extra={t("settings.lowStockHint")} rules={[{ required: true }]}>
          <InputNumber min={0} max={10000} />
        </Form.Item>
        <Form.Item name="productsPermittedDefault" label={t("settings.productsPermitted")} rules={[{ required: true }]}>
          <InputNumber min={0} max={100000} />
        </Form.Item>
        <Form.Item name="orderProcessHours" label={t("settings.orderHours")} extra={t("settings.orderHoursHint")} rules={[{ required: true }]}>
          <InputNumber min={1} max={720} precision={0} addonAfter="h" />
        </Form.Item>
        {editable && (
          <Button type="primary" htmlType="submit" loading={saving}>
            {t("settings.save")}
          </Button>
        )}
      </Form>
    </Card>
  );
}
