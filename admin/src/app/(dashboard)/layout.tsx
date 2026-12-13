"use client";

import { DashboardOutlined, LogoutOutlined, SettingOutlined, TeamOutlined } from "@ant-design/icons";
import { Button, Layout, Menu, Space, Spin, Typography } from "antd";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect } from "react";
import { LanguageSwitch } from "@/components/LanguageSwitch";
import { useI18n } from "@/i18n/I18nProvider";
import { useAuth } from "@/lib/auth";
import type { Permission } from "@/lib/rbac";

const nav: { href: string; key: "nav.dashboard" | "nav.users" | "nav.settings"; icon: React.ReactNode; perm: Permission }[] = [
  { href: "/", key: "nav.dashboard", icon: <DashboardOutlined />, perm: "dashboard:view" },
  { href: "/users", key: "nav.users", icon: <TeamOutlined />, perm: "users:view" },
  { href: "/settings", key: "nav.settings", icon: <SettingOutlined />, perm: "settings:view" },
];

export default function DashboardLayout({ children }: { children: React.ReactNode }) {
  const { session, ready, can, logout } = useAuth();
  const { t } = useI18n();
  const pathname = usePathname();
  const router = useRouter();

  useEffect(() => {
    if (ready && !session) router.replace("/login");
  }, [ready, session, router]);

  if (!ready || !session) {
    return <Spin fullscreen />;
  }

  const items = nav
    .filter((n) => can(n.perm))
    .map((n) => ({ key: n.href, icon: n.icon, label: <Link href={n.href}>{t(n.key)}</Link> }));

  return (
    <Layout style={{ minHeight: "100vh" }}>
      <Layout.Sider breakpoint="lg" collapsedWidth={0} theme="light">
        <Typography.Title level={5} style={{ padding: "16px 24px", margin: 0 }}>
          {t("appName")}
        </Typography.Title>
        <Menu mode="inline" selectedKeys={[pathname]} items={items} />
      </Layout.Sider>
      <Layout>
        <Layout.Header style={{ background: "#fff", display: "flex", justifyContent: "flex-end", paddingInline: 24 }}>
          <Space>
            <Typography.Text type="secondary">{session.email}</Typography.Text>
            <LanguageSwitch />
            <Button icon={<LogoutOutlined />} onClick={() => logout().then(() => router.replace("/login"))}>
              {t("auth.logout")}
            </Button>
          </Space>
        </Layout.Header>
        <Layout.Content style={{ padding: 24 }}>{children}</Layout.Content>
      </Layout>
    </Layout>
  );
}
