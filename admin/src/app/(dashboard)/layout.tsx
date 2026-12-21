"use client";

import { ChangePasswordModal } from "@/components/PasswordDialogs";
import { AppLogo } from "@/components/AppLogo";
import {
  BarChartOutlined,
  AppstoreOutlined,
  AuditOutlined,
  InboxOutlined,
  CameraOutlined,
  CarOutlined,
  CheckSquareOutlined,
  CommentOutlined,
  DashboardOutlined,
  DollarOutlined,
  FallOutlined,
  FileImageOutlined,
  GiftOutlined,
  LikeOutlined,
  PictureOutlined,
  QuestionCircleOutlined,
  TagsOutlined,
  IdcardOutlined,
  LogoutOutlined,
  KeyOutlined,
  DownOutlined,
  MessageOutlined,
  MonitorOutlined,
  NotificationOutlined,
  SafetyOutlined,
  SettingOutlined,
  ShopOutlined,
  ShoppingCartOutlined,
  StarOutlined,
  TeamOutlined,
} from "@ant-design/icons";
import { Badge, Button, Dropdown, Layout, Menu, Space, Tooltip, Typography } from "antd";
import { SkelLayout } from "@/components/skeletons";
import type { MenuProps } from "antd";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import { LanguageSwitch } from "@/components/LanguageSwitch";
import { ThemeSwitch } from "@/components/ThemeSwitch";
import { NotificationBell } from "@/components/NotificationBell";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { SERVICE_REQUEST_KIND, changesApi, dashboardApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Permission } from "@/lib/rbac";

type NavItem = { href: string; key: MessageKey; icon: React.ReactNode; perm: Permission };
type NavGroup = { key: MessageKey; items: NavItem[] };

const groups: NavGroup[] = [
  {
    key: "nav.analytics",
    items: [
      { href: "/", key: "nav.dashboard", icon: <DashboardOutlined />, perm: "dashboard:view" },
      { href: "/stats", key: "nav.stats", icon: <BarChartOutlined />, perm: "dashboard:view" },
    ],
  },
  {
    key: "nav.commerce",
    items: [
      { href: "/shops", key: "nav.shops", icon: <ShopOutlined />, perm: "shops:view" },
      { href: "/listings", key: "nav.listings", icon: <AppstoreOutlined />, perm: "products:view" },
      { href: "/orders", key: "nav.orders", icon: <ShoppingCartOutlined />, perm: "orders:view" },
    ],
  },
  {
    key: "nav.moderation",
    items: [
      { href: "/review", key: "nav.review", icon: <CheckSquareOutlined />, perm: "products:moderate" },
      { href: "/reviews", key: "nav.reviews", icon: <StarOutlined />, perm: "reviews:view" },
      { href: "/messages", key: "nav.messages", icon: <MessageOutlined />, perm: "messages:view" },
      { href: "/questions", key: "nav.questions", icon: <QuestionCircleOutlined />, perm: "messages:view" },
      { href: "/service-requests", key: "nav.serviceRequests", icon: <CarOutlined />, perm: "products:moderate" },
      { href: "/changes", key: "nav.changes", icon: <InboxOutlined />, perm: "products:moderate" },
      { href: "/threads", key: "nav.threads", icon: <CommentOutlined />, perm: "messages:view" },
    ],
  },
  {
    key: "nav.services",
    items: [
      { href: "/finance", key: "nav.finance", icon: <DollarOutlined />, perm: "finance:view" },
      { href: "/ads", key: "nav.ads", icon: <PictureOutlined />, perm: "services:moderate" },
      { href: "/classification", key: "nav.classification", icon: <TagsOutlined />, perm: "services:moderate" },
      { href: "/preferentials", key: "nav.preferentials", icon: <GiftOutlined />, perm: "services:moderate" },
      { href: "/recommended-service", key: "nav.recommended", icon: <LikeOutlined />, perm: "services:moderate" },
      { href: "/min-prices", key: "nav.minPrices", icon: <FallOutlined />, perm: "services:moderate" },
      { href: "/photography", key: "nav.photography", icon: <CameraOutlined />, perm: "services:moderate" },
      { href: "/images", key: "nav.images", icon: <FileImageOutlined />, perm: "services:moderate" },
      { href: "/faq", key: "nav.faq", icon: <QuestionCircleOutlined />, perm: "faq:manage" },
    ],
  },
  {
    key: "nav.people",
    items: [
      { href: "/users", key: "nav.users", icon: <TeamOutlined />, perm: "users:view" },
      { href: "/cids", key: "nav.cids", icon: <IdcardOutlined />, perm: "cids:view" },
    ],
  },
  {
    key: "nav.platform",
    items: [
      { href: "/notices", key: "nav.notices", icon: <NotificationOutlined />, perm: "notices:view" },
      { href: "/audit", key: "nav.audit", icon: <AuditOutlined />, perm: "audit:view" },
      { href: "/roles", key: "nav.roles", icon: <SafetyOutlined />, perm: "roles:view" },
      { href: "/system", key: "nav.system", icon: <MonitorOutlined />, perm: "system:view" },
      { href: "/settings", key: "nav.settings", icon: <SettingOutlined />, perm: "settings:view" },
    ],
  },
];

type Waiting = { products: number; reviews: number; messages: number; changes: number; serviceRequests: number };

/** Counts of work waiting for moderators, refreshed every minute (the dashboard endpoint is cached ~1 min). */
function useWaiting(enabled: boolean): Waiting | null {
  const [waiting, setWaiting] = useState<Waiting | null>(null);
  const load = useCallback(async () => {
    try {
      const d = await dashboardApi.get({ range: "TODAY" });
      // Order service requests have their own page: counted apart from the other change requests.
      const service = await changesApi
        .list({ review: "PENDING", kind: SERVICE_REQUEST_KIND, page: 1, size: 1 })
        .then((p) => p.total)
        .catch(() => 0);
      setWaiting({
        products: d.submissions.REVIEWING ?? 0,
        reviews: d.reviews.UNDER_REVIEW ?? 0,
        messages: d.pendingMessages,
        changes: Math.max(0, (d.pendingChanges ?? 0) - service),
        serviceRequests: service,
      });
    } catch {
      // The bell is optional; pages show their own errors.
    }
  }, []);
  useEffect(() => {
    if (!enabled) return;
    load();
    const id = window.setInterval(load, 60_000);
    return () => window.clearInterval(id);
  }, [enabled, load]);
  return waiting;
}

export default function DashboardLayout({ children }: { children: React.ReactNode }) {
  const { session, ready, can, logout } = useAuth();
  const [changingPassword, setChangingPassword] = useState(false);
  const { t } = useI18n();
  const pathname = usePathname();
  const router = useRouter();
  const waiting = useWaiting(!!session && can("dashboard:view"));

  useEffect(() => {
    if (ready && !session) router.replace("/login");
  }, [ready, session, router]);

  if (!ready || !session) {
    return <SkelLayout />;
  }

  const selected = groups.flatMap((g) => g.items).filter((i) => (i.href === "/" ? pathname === "/" : pathname.startsWith(i.href)));
  const items: MenuProps["items"] = groups
    .map((g) => {
      const visible = g.items.filter((n) => can(n.perm));
      if (!visible.length) return null;
      const links = visible.map((n) => ({ key: n.href, icon: n.icon, label: <Link href={n.href}>{t(n.key)}</Link> }));
      return g.items.length === 1 ? links[0] : { type: "group" as const, key: g.key, label: t(g.key), children: links };
    })
    .filter((x) => x !== null);

  const total = waiting ? waiting.products + waiting.reviews + waiting.messages + waiting.changes + waiting.serviceRequests : 0;
  const bellItems: MenuProps["items"] = waiting
    ? [
        { key: "/review", label: `${t("dashboard.reviewQueue")}: ${waiting.products}`, disabled: !can("products:moderate") },
        { key: "/reviews", label: `${t("dashboard.reviewsPending")}: ${waiting.reviews}` },
        { key: "/messages", label: `${t("dashboard.messagesPending")}: ${waiting.messages}` },
        { key: "/service-requests", label: `${t("nav.serviceRequests")}: ${waiting.serviceRequests}`, disabled: !can("products:moderate") },
        { key: "/changes", label: `${t("nav.changes")}: ${waiting.changes}`, disabled: !can("products:moderate") },
      ]
    : [{ key: "none", label: t("common.nothingWaiting"), disabled: true }];

  return (
    <Layout style={{ minHeight: "100vh" }}>
      <Layout.Sider breakpoint="lg" collapsedWidth={0} theme="light" width={220} style={{ overflowY: "auto" }}>
        <Link href="/" style={{ display: "flex", alignItems: "center", gap: 10, padding: "14px 20px" }}>
          <AppLogo size={32} />
          <Typography.Title level={5} style={{ margin: 0 }}>
            {t("appName")}
          </Typography.Title>
        </Link>
        <Menu mode="inline" selectedKeys={selected.length ? [selected[selected.length - 1].href] : []} items={items} />
      </Layout.Sider>
      <Layout>
        <Layout.Header style={{ background: "var(--hp-surface)", display: "flex", justifyContent: "flex-end", paddingInline: 24 }}>
          <Space>
            {can("dashboard:view") && (
              <Dropdown menu={{ items: bellItems, onClick: ({ key }) => key.startsWith("/") && router.push(key) }} trigger={["click"]}>
                <Tooltip title={t("common.notifications")}>
                  <Badge count={total} overflowCount={999} size="small" color="#faad14">
                    <Button type="text" icon={<InboxOutlined />} aria-label={t("common.notifications")} />
                  </Badge>
                </Tooltip>
              </Dropdown>
            )}
            <NotificationBell />
            <Dropdown
              trigger={["click"]}
              menu={{ items: [{ key: "password", icon: <KeyOutlined />, label: t("password.changeMine") }], onClick: () => setChangingPassword(true) }}
            >
              <Button type="text" style={{ color: "var(--hp-text-3)" }}>
                {session.email ?? session.netId} <DownOutlined style={{ fontSize: 10 }} />
              </Button>
            </Dropdown>
            <LanguageSwitch />
            <ThemeSwitch />
            <Button icon={<LogoutOutlined />} onClick={() => logout().then(() => router.replace("/login"))}>
              {t("auth.logout")}
            </Button>
          </Space>
        </Layout.Header>
        <Layout.Content style={{ padding: 24 }}>{children}</Layout.Content>
        <ChangePasswordModal open={changingPassword} onClose={() => setChangingPassword(false)} />
      </Layout>
    </Layout>
  );
}
