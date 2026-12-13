"use client";

import { App, Button, Card, Form, InputNumber, Select, Switch } from "antd";
import { useI18n } from "@/i18n/I18nProvider";
import { useAuth } from "@/lib/auth";

type AppConfig = { defaultLocale: "en" | "zh-CN"; maintenance: boolean; rateLimit: number };

// TODO: wire to a config-service endpoint (backed by Azure App Configuration).
export default function SettingsPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const editable = can("settings:manage");

  return (
    <Card title={t("settings.title")} style={{ maxWidth: 640 }}>
      <Form<AppConfig>
        layout="vertical"
        disabled={!editable}
        initialValues={{ defaultLocale: "en", maintenance: false, rateLimit: 50 }}
        onFinish={() => message.success(t("settings.saved"))}
      >
        <Form.Item name="defaultLocale" label={t("settings.defaultLocale")}>
          <Select
            options={[
              { value: "en", label: "English" },
              { value: "zh-CN", label: "简体中文" },
            ]}
          />
        </Form.Item>
        <Form.Item name="maintenance" label={t("settings.maintenance")} valuePropName="checked">
          <Switch />
        </Form.Item>
        <Form.Item name="rateLimit" label={t("settings.rateLimit")}>
          <InputNumber min={1} max={10000} />
        </Form.Item>
        <Button type="primary" htmlType="submit">
          {t("settings.save")}
        </Button>
      </Form>
    </Card>
  );
}
