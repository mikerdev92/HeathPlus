"use client";

import { AppLogo } from "@/components/AppLogo";
import { IdcardOutlined, LockOutlined, MailOutlined, UserOutlined } from "@ant-design/icons";
import { App, Button, Card, Form, Input, Segmented, Typography } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { LanguageSwitch } from "@/components/LanguageSwitch";
import { ThemeSwitch } from "@/components/ThemeSwitch";
import { useI18n } from "@/i18n/I18nProvider";
import { useAuth } from "@/lib/auth";
import { isStaff } from "@/lib/rbac";

export default function LoginPage() {
  const { t } = useI18n();
  const { login, logout } = useAuth();
  const { message } = App.useApp();
  const router = useRouter();
  const [loading, setLoading] = useState(false);
  // Staff accounts sign in with email; app accounts given website access use their CID and Net ID.
  const [by, setBy] = useState<"email" | "cid">("email");

  async function onFinish(values: { email?: string; cid?: string; netId?: string; password: string }) {
    setLoading(true);
    try {
      const session = await login(
        by === "email"
          ? { email: values.email!.trim(), password: values.password }
          : { cid: values.cid!.trim(), netId: values.netId!.trim(), password: values.password },
      );
      if (!isStaff(session.roles)) {
        await logout();
        message.error(t("auth.forbidden"));
        return;
      }
      router.replace("/");
    } catch (e) {
      message.error(e instanceof Error ? e.message : t("auth.failed"));
    } finally {
      setLoading(false);
    }
  }

  return (
    <main style={{ minHeight: "100vh", display: "grid", placeItems: "center", background: "var(--hp-login-bg)" }}>
      <div style={{ position: "absolute", top: 16, right: 16, display: "flex", gap: 8 }}>
        <LanguageSwitch />
        <ThemeSwitch />
      </div>
      <Card style={{ width: 380 }}>
        <div style={{ display: "flex", flexDirection: "column", alignItems: "center", gap: 8, marginBottom: 16 }}>
          <AppLogo size={72} />
          <Typography.Title level={3} style={{ margin: 0 }}>
            {t("appName")}
          </Typography.Title>
        </div>
        <Segmented
          block
          style={{ marginBottom: 16 }}
          value={by}
          onChange={(v) => setBy(v as "email" | "cid")}
          options={[
            { value: "email", label: t("auth.byEmail") },
            { value: "cid", label: t("auth.byCid") },
          ]}
        />
        <Form layout="vertical" onFinish={onFinish} requiredMark={false}>
          {by === "email" ? (
            <Form.Item name="email" label={t("auth.email")} rules={[{ required: true, type: "email" }]}>
              <Input prefix={<MailOutlined />} autoComplete="username" />
            </Form.Item>
          ) : (
            <>
              <Form.Item name="cid" label="CID" rules={[{ required: true, whitespace: true }]}>
                <Input prefix={<IdcardOutlined />} autoComplete="username" maxLength={32} />
              </Form.Item>
              <Form.Item name="netId" label="Net ID" rules={[{ required: true, whitespace: true }]}>
                <Input prefix={<UserOutlined />} maxLength={32} />
              </Form.Item>
            </>
          )}
          <Form.Item name="password" label={t("auth.password")} rules={[{ required: true }]}>
            <Input.Password prefix={<LockOutlined />} autoComplete="current-password" />
          </Form.Item>
          <Button type="primary" htmlType="submit" block loading={loading}>
            {t("auth.login")}
          </Button>
        </Form>
      </Card>
    </main>
  );
}
