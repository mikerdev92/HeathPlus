"use client";

import { Alert, App, Button, Card, DatePicker, Descriptions, Drawer, Form, Input, Modal, Popconfirm, Select, Space, Table, Tag, Tooltip } from "antd";
import type { ColumnsType } from "antd/es/table";
import dayjs from "dayjs";
import { useEffect, useMemo, useRef, useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { StatusTag } from "@/components/StatusTag";
import { dateTime } from "@/components/format";
import { usePaging, useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText, shopsApi, usersApi } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { User, UserShopLink, UserStatus, UserUpdate } from "@/lib/types";

/** Same rules as the backend (common Patterns): mobile 199/197 + 8 digits; Net ID 3–32 of letters, digits, . _ - */
const MOBILE = /^(199|197)\d{8}$/;
const NET_ID = /^[A-Za-z0-9._-]{3,32}$/;

type ShopPick = { id: number; name: string };

export default function UsersPage() {
  const { t } = useI18n();
  const { can } = useAuth();
  const { message } = App.useApp();
  const [q, setQ] = useState("");
  const [status, setStatus] = useState<UserStatus>();
  const [shop, setShop] = useState<ShopPick>();
  const { page, size, setPaging, toFirst } = usePaging();
  const [viewing, setViewing] = useState<User | null>(null);
  const [editing, setEditing] = useState<User | null>(null);

  // A chosen shop narrows the list to its owner and its staff (accounts whose Net ID is a staff username).
  const { data, loading, error, reload } = useRemote(async () => {
    if (!shop) return usersApi.list({ q: q || undefined, status, page, size });
    const people = await shopsApi.people(shop.id);
    return usersApi.list({ q: q || undefined, status, ids: [people.ownerUserId], netIds: people.staffNetIds, page, size });
  }, [q, status, shop?.id, page, size]);

  // The shops of the users on this page, for the Shop column.
  const users = data?.items;
  const { data: links } = useRemote(
    () =>
      users && users.length > 0
        ? shopsApi.userLinks(users.map((u) => u.id), users.flatMap((u) => (u.netId ? [u.netId] : [])))
        : Promise.resolve([] as UserShopLink[]),
    [users],
  );
  const linksOf = (u: User) =>
    (links ?? []).filter((l) => (l.kind === "OWNER" ? l.userId === u.id : u.netId !== null && l.netId === u.netId.toLowerCase()));

  async function toggle(user: User) {
    try {
      const updated = await usersApi.setStatus(user.id, user.status === "ACTIVE" ? "DISABLED" : "ACTIVE");
      message.success(t("common.saved"));
      if (viewing?.id === user.id) setViewing(updated);
      await reload();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    }
  }

  const actionButtons = (u: User) =>
    can("users:manage") && (
      <Space size={8}>
        <Button size="small" onClick={() => setEditing(u)}>
          {t("common.edit")}
        </Button>
        <Popconfirm
          title={t(u.status === "ACTIVE" ? "users.disableConfirm" : "users.enableConfirm", { name: u.displayName })}
          okButtonProps={{ danger: u.status === "ACTIVE" }}
          onConfirm={() => toggle(u)}
        >
          <Button size="small" danger={u.status === "ACTIVE"}>
            {t(u.status === "ACTIVE" ? "users.disable" : "users.enable")}
          </Button>
        </Popconfirm>
      </Space>
    );

  if (error && !data) return <ErrorState error={error} onRetry={reload} />;

  const columns: ColumnsType<User> = [
    { title: "ID", dataIndex: "id", width: 80 },
    {
      title: t("users.name"),
      dataIndex: "displayName",
      render: (v, u) => (
        <Button type="link" style={{ padding: 0, height: "auto", whiteSpace: "normal", textAlign: "left" }} onClick={() => setViewing(u)}>
          {v}
        </Button>
      ),
    },
    { title: t("users.type"), width: 100, render: (_, u) => (u.cid ? <Tag>{t("users.appUser")}</Tag> : <Tag color="purple">{t("users.staff")}</Tag>) },
    { title: t("users.shop"), width: 230, render: (_, u) => <ShopLinks links={linksOf(u)} loaded={links !== undefined} /> },
    { title: t("users.email"), dataIndex: "email", render: (v) => v ?? "—" },
    { title: t("users.cid"), dataIndex: "cid", width: 120, render: (v) => v ?? "—" },
    { title: t("users.netId"), dataIndex: "netId", width: 120, render: (v) => v ?? "—" },
    { title: t("users.mobile"), dataIndex: "mobile", width: 130, render: (v) => v ?? "—" },
    { title: t("users.locale"), dataIndex: "locale", width: 90 },
    { title: t("users.status"), dataIndex: "status", width: 100, render: (s) => <StatusTag value={s} /> },
    { title: t("users.createdAt"), dataIndex: "createdAt", width: 150, render: dateTime },
    { title: t("users.actions"), key: "actions", width: 170, fixed: "right", render: (_, u) => actionButtons(u) },
  ];

  return (
    <Card>
      <Space wrap style={{ marginBottom: 16 }}>
        <Input.Search placeholder={t("users.search")} allowClear onSearch={(v) => { setQ(v.trim()); toFirst(); }} style={{ width: 340 }} />
        <ShopSelect value={shop} onChange={(s) => { setShop(s); toFirst(); }} />
        <Select<UserStatus>
          allowClear
          placeholder={t("users.status")}
          style={{ width: 140 }}
          value={status}
          onChange={(v) => { setStatus(v); toFirst(); }}
          options={(["ACTIVE", "DISABLED"] as const).map((s) => ({ value: s, label: t(`status.${s}`) }))}
        />
      </Space>
      {shop && (
        <Alert
          style={{ marginBottom: 16 }}
          type="info"
          showIcon
          message={t("users.shopFilterHint", { shop: shop.name })}
          action={<Button size="small" onClick={() => { setShop(undefined); toFirst(); }}>{t("users.allShops")}</Button>}
        />
      )}
      <Table<User>
        rowKey="id"
        columns={columns}
        dataSource={users}
        loading={loading}
        pagination={{
          current: page,
          pageSize: size,
          total: data?.total ?? 0,
          showSizeChanger: true,
          showTotal: (n) => t("common.total", { n }),
          onChange: (p, s) => setPaging({ page: p, size: s }),
        }}
        scroll={{ x: 1600 }}
      />
      <UserDrawer
        user={viewing}
        links={viewing ? linksOf(viewing) : []}
        onClose={() => setViewing(null)}
        actions={viewing && actionButtons(viewing)}
      />
      <EditUserModal
        user={editing}
        onClose={() => setEditing(null)}
        onSaved={async (u) => {
          setEditing(null);
          if (viewing?.id === u.id) setViewing(u);
          await reload();
        }}
      />
    </Card>
  );
}

/** The shops a user owns or works for, each linking to the shop. */
function ShopLinks({ links, loaded }: { links: UserShopLink[]; loaded: boolean }) {
  const { t } = useI18n();
  if (!loaded) return null;
  if (links.length === 0) return <>—</>;
  return (
    <Space direction="vertical" size={2}>
      {links.map((l) => (
        <Space key={`${l.kind}-${l.shopId}`} size={4} wrap>
          <a href={`/shops/${l.shopId}`}>{l.shopName}</a>
          {l.kind === "OWNER" ? (
            <Tag color="blue">{t("users.owner")}</Tag>
          ) : (
            <Tooltip title={l.staffStatus === "DISABLED" ? t("users.staffDisabled") : undefined}>
              <Tag color={l.staffStatus === "DISABLED" ? "default" : "green"}>{l.builtinRole ? t(`users.role.${l.builtinRole}`) : (l.roleName ?? t("users.staffMember"))}</Tag>
            </Tooltip>
          )}
        </Space>
      ))}
    </Space>
  );
}

/** Shop picker with server-side search by name (shops list `q`). */
function ShopSelect({ value, onChange }: { value?: ShopPick; onChange: (s?: ShopPick) => void }) {
  const { t } = useI18n();
  const [term, setTerm] = useState("");
  const [debounced, setDebounced] = useState("");
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => {
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setDebounced(term.trim()), 300);
    return () => clearTimeout(timer.current);
  }, [term]);
  const { data, loading } = useRemote(() => shopsApi.list({ q: debounced || undefined, page: 1, size: 20 }), [debounced]);
  const options = useMemo(() => {
    const found = (data?.items ?? []).map((s) => ({ value: s.id, label: `${s.name} (#${s.id})` }));
    if (value && !found.some((o) => o.value === value.id)) found.unshift({ value: value.id, label: value.name });
    return found;
  }, [data, value]);
  return (
    <Select<number>
      showSearch
      allowClear
      placeholder={t("users.shopFilter")}
      style={{ width: 260 }}
      filterOption={false}
      onSearch={setTerm}
      loading={loading}
      value={value?.id}
      options={options}
      notFoundContent={loading ? t("common.loading") : t("common.noData")}
      onChange={(id) => {
        const item = data?.items.find((s) => s.id === id);
        onChange(id === undefined ? undefined : { id, name: item?.name ?? value?.name ?? `#${id}` });
        setTerm("");
      }}
    />
  );
}

function EditUserModal({ user, onClose, onSaved }: { user: User | null; onClose: () => void; onSaved: (u: User) => void }) {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [form] = Form.useForm();
  const [saving, setSaving] = useState(false);
  const netId = Form.useWatch("netId", form) as string | undefined;
  const renaming = !!user?.netId && !!netId && netId.trim().toLowerCase() !== user.netId.toLowerCase();

  useEffect(() => {
    if (!user) return;
    form.setFieldsValue({
      displayName: user.displayName,
      mobile: user.mobile ?? undefined,
      gender: user.gender ?? undefined,
      birthday: user.birthday ? dayjs(user.birthday) : undefined,
      job: user.job ?? "",
      locale: user.locale,
      netId: user.netId ?? undefined,
    });
  }, [user, form]);

  async function save() {
    if (!user) return;
    const v = await form.validateFields();
    const body: UserUpdate = {
      displayName: v.displayName.trim(),
      mobile: v.mobile || undefined,
      gender: v.gender,
      birthday: v.birthday ? v.birthday.format("YYYY-MM-DD") : undefined,
      job: (v.job ?? "").trim(),
      locale: v.locale,
      netId: user.cid && v.netId ? v.netId.trim() : undefined,
    };
    setSaving(true);
    try {
      const saved = await usersApi.update(user.id, body);
      message.success(t("common.saved"));
      onSaved(saved);
    } catch (e) {
      message.error(errorText(e, t("common.error")));
    } finally {
      setSaving(false);
    }
  }

  return (
    <Modal
      open={user !== null}
      title={t("users.editTitle", { name: user?.displayName ?? "" })}
      onCancel={onClose}
      onOk={save}
      okText={t("common.save")}
      confirmLoading={saving}
      destroyOnHidden
      forceRender
    >
      <Form form={form} layout="vertical" requiredMark={false}>
        <Form.Item name="displayName" label={t("users.name")} rules={[{ required: true, whitespace: true, max: 100 }]}>
          <Input maxLength={100} />
        </Form.Item>
        {user?.cid && (
          <Form.Item
            name="netId"
            label={t("users.netId")}
            rules={[{ required: true }, { pattern: NET_ID, message: t("users.netIdRule") }]}
            extra={renaming ? <span style={{ color: "#d46b08" }}>{t("users.netIdWarning")}</span> : t("users.netIdHint")}
          >
            <Input maxLength={32} />
          </Form.Item>
        )}
        <Form.Item name="mobile" label={t("users.mobile")} rules={[{ required: !!user?.cid }, { pattern: MOBILE, message: t("users.mobileRule") }]}>
          <Input maxLength={11} inputMode="numeric" />
        </Form.Item>
        <Space size={16} style={{ display: "flex" }} align="start">
          <Form.Item name="gender" label={t("users.gender")} style={{ width: 160 }}>
            <Select
              allowClear={!user?.cid}
              options={(["MALE", "FEMALE"] as const).map((g) => ({ value: g, label: t(`users.gender.${g}`) }))}
            />
          </Form.Item>
          <Form.Item name="birthday" label={t("users.birthday")} style={{ width: 200 }}>
            <DatePicker style={{ width: "100%" }} disabledDate={(d) => !d.isBefore(dayjs(), "day")} />
          </Form.Item>
        </Space>
        <Form.Item name="job" label={t("users.job")} rules={[{ max: 100 }]}>
          <Input maxLength={100} />
        </Form.Item>
        <Form.Item name="locale" label={t("users.locale")} rules={[{ required: true }]}>
          <Select options={[{ value: "en", label: "English" }, { value: "zh-CN", label: "简体中文" }]} />
        </Form.Item>
      </Form>
    </Modal>
  );
}

function UserDrawer({ user, links, onClose, actions }: { user: User | null; links: UserShopLink[]; onClose: () => void; actions: React.ReactNode }) {
  const { t } = useI18n();
  return (
    <Drawer open={user !== null} onClose={onClose} width={520} title={user?.displayName} extra={actions} destroyOnHidden>
      {user && (
        <Descriptions column={1} size="small" bordered>
          <Descriptions.Item label="ID">{user.id}</Descriptions.Item>
          <Descriptions.Item label={t("users.status")}>
            <StatusTag value={user.status} />
          </Descriptions.Item>
          <Descriptions.Item label={t("users.shop")}>
            <ShopLinks links={links} loaded />
          </Descriptions.Item>
          <Descriptions.Item label={t("users.email")}>{user.email ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.cid")}>{user.cid ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.netId")}>{user.netId ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.mobile")}>{user.mobile ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.gender")}>{user.gender ? t(`users.gender.${user.gender}`) : "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.birthday")}>{user.birthday ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.job")}>{user.job ?? "—"}</Descriptions.Item>
          <Descriptions.Item label={t("users.locale")}>{user.locale}</Descriptions.Item>
          <Descriptions.Item label={t("users.createdAt")}>{dateTime(user.createdAt)}</Descriptions.Item>
        </Descriptions>
      )}
    </Drawer>
  );
}
