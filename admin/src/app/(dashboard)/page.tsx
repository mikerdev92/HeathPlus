"use client";

import { BarChartOutlined, FilterOutlined, ReloadOutlined } from "@ant-design/icons";
import { Alert, Button, Card, Col, Drawer, Empty, Grid, Row, Select, Space, Statistic, Tooltip, Typography } from "antd";
import { HpTable, SkelDashboard } from "@/components/skeletons";
import dayjs from "dayjs";
import Link from "next/link";
import { useMemo, useState, type ReactNode } from "react";
import { AddressPicker } from "@/components/AddressPicker";
import { AreaChart, BarChart, DonutChart, DualLineChart, PieChart, StackedBarChart } from "@/components/Charts";
import { ErrorState } from "@/components/ErrorState";
import { RangeFilter } from "@/components/RangeFilter";
import { ShopPicker } from "@/components/ShopPicker";
import { StatsCharts } from "@/components/StatsCharts";
import { StatusTag } from "@/components/StatusTag";
import { money } from "@/components/format";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { dashboardApi, productsApi } from "@/lib/api";
import type {
  CountDelta,
  DashboardQuery,
  MoneyDelta,
  NamedCount,
  OrderStatus,
  ProductKind,
  ProductPerf,
  RangeQuery,
  TopShop,
} from "@/lib/types";

const KINDS: ProductKind[] = ["VITAMIN", "DEVICE", "MASK", "CARE", "MEDICINE"];
const ORDER_STATUSES: OrderStatus[] = ["NOT_PROCESSED", "PAID", "ACCEPTED", "PROGRESSING", "REQUEST", "CANCELED"];
const DELIVERIES = ["pending", "processing", "delivered", "delayed", "failed", "returned"] as const;
const USER_TYPES = ["BUYER", "SHOP_OWNER", "STAFF"] as const;

function pct(d: CountDelta | MoneyDelta | undefined): string {
  if (!d || d.changePct == null) return "—";
  const n = d.changePct;
  return `${n > 0 ? "+" : ""}${n.toFixed(1)}%`;
}

function Delta({ d, moneyVal }: { d?: CountDelta | MoneyDelta; moneyVal?: boolean }) {
  if (!d) return null;
  const up = d.change > 0;
  const down = d.change < 0;
  const color = up ? "#389e0d" : down ? "#cf1322" : undefined;
  const abs = moneyVal ? money(Math.abs(Number(d.change))) : Math.abs(Number(d.change)).toLocaleString();
  return (
    <Tooltip title={`${d.previous.toLocaleString()} → ${d.current.toLocaleString()}`}>
      <span style={{ color, fontSize: 12 }}>
        {up ? "▲" : down ? "▼" : "●"} {pct(d)} ({up ? "+" : down ? "−" : ""}
        {abs})
      </span>
    </Tooltip>
  );
}

function named(items: NamedCount[] | undefined, t: (k: MessageKey) => string, prefix: string) {
  return (items ?? []).map((i) => ({ name: t(`${prefix}${i.name}` as MessageKey), value: Number(i.value) }));
}

export default function DashboardPage() {
  const { t } = useI18n();
  const [range, setRange] = useState<RangeQuery>({ range: "LAST_30_DAYS" });
  const [shopId, setShopId] = useState<number | null>(null);
  const [country, setCountry] = useState<string | undefined>();
  const [province, setProvince] = useState<string | undefined>();
  const [city, setCity] = useState<string | undefined>();
  const [district, setDistrict] = useState<string | undefined>();
  const [kind, setKind] = useState<ProductKind | undefined>();
  const [productId, setProductId] = useState<number | null>(null);
  const [productQ, setProductQ] = useState("");
  const [products, setProducts] = useState<{ value: number; label: string }[]>([]);
  const [orderStatus, setOrderStatus] = useState<OrderStatus | undefined>();
  const [deliveryStatus, setDeliveryStatus] = useState<string | undefined>();
  const [userType, setUserType] = useState<string | undefined>();
  const [filtersOpen, setFiltersOpen] = useState(false);
  const wide = !!Grid.useBreakpoint().lg;

  const query: DashboardQuery = {
    ...range,
    shopId,
    country,
    province,
    city,
    district,
    productId,
    kind,
    orderStatus,
    deliveryStatus,
    userType,
  };
  const { data, loading, error, reload } = useRemote(
    () => dashboardApi.get(query),
    [range.range, range.from, range.to, shopId, country, province, city, district, productId, kind, orderStatus, deliveryStatus, userType],
  );

  const productSearch = useMemo(() => {
    const timer = setTimeout(() => {
      productsApi
        .listings({ q: productQ || undefined, shopId: shopId ?? undefined, kind, page: 1, size: 20 })
        .then((r) => setProducts(r.page.items.map((p) => ({ value: p.id, label: `${p.name} (#${p.id})` }))))
        .catch(() => setProducts([]));
    }, 250);
    return () => clearTimeout(timer);
  }, [productQ, shopId, kind]);
  void productSearch;

  const resetFilters = () => {
    setRange({ range: "LAST_30_DAYS" });
    setShopId(null);
    setCountry(undefined);
    setProvince(undefined);
    setCity(undefined);
    setDistrict(undefined);
    setKind(undefined);
    setProductId(null);
    setProductQ("");
    setOrderStatus(undefined);
    setDeliveryStatus(undefined);
    setUserType(undefined);
  };

  const field = (label: string, control: ReactNode) => (
    <div>
      <div style={{ marginBottom: 6, fontSize: 12, color: "var(--hp-text-3)" }}>{label}</div>
      {control}
    </div>
  );

  const filterPanel = (
    <Space direction="vertical" size={14} style={{ width: "100%" }}>
      {field(t("dashboard.filterPeriod"), <RangeFilter compact value={range} onChange={setRange} />)}
      {field(t("dashboard.filterShop"), <ShopPicker value={shopId} onChange={(id) => setShopId(id)} width="100%" />)}
      {field(
        t("addr.location"),
        <AddressPicker
          allowClear
          value={{ country, province, city, district }}
          onChange={(v) => {
            setCountry(v.province ? "China" : undefined);
            setProvince(v.province || undefined);
            setCity(v.city || undefined);
            setDistrict(v.district || undefined);
          }}
        />,
      )}
      {field(
        t("dashboard.filterKind"),
        <Select
          allowClear
          placeholder={t("common.all")}
          style={{ width: "100%" }}
          value={kind}
          options={KINDS.map((k) => ({ value: k, label: t(`kind.${k}`) }))}
          onChange={(v) => setKind(v)}
        />,
      )}
      {field(
        t("dashboard.filterProduct"),
        <Select
          showSearch
          allowClear
          filterOption={false}
          placeholder={t("common.all")}
          style={{ width: "100%" }}
          value={productId ?? undefined}
          options={products}
          onSearch={setProductQ}
          onChange={(v) => setProductId(v ?? null)}
        />,
      )}
      {field(
        t("dashboard.filterOrderStatus"),
        <Select
          allowClear
          placeholder={t("common.all")}
          style={{ width: "100%" }}
          value={orderStatus}
          options={ORDER_STATUSES.map((s) => ({ value: s, label: t(`status.${s}`) }))}
          onChange={setOrderStatus}
        />,
      )}
      {field(
        t("dashboard.filterDelivery"),
        <Select
          allowClear
          placeholder={t("common.all")}
          style={{ width: "100%" }}
          value={deliveryStatus}
          options={DELIVERIES.map((s) => ({ value: s, label: t(`dashboard.deliv.${s}`) }))}
          onChange={setDeliveryStatus}
        />,
      )}
      {field(
        t("dashboard.filterUserType"),
        <Select
          allowClear
          placeholder={t("common.all")}
          style={{ width: "100%" }}
          value={userType}
          options={USER_TYPES.map((s) => ({ value: s, label: t(`dashboard.user.${s}`) }))}
          onChange={setUserType}
        />,
      )}
      <Button block onClick={resetFilters}>
        {t("dashboard.resetFilters")}
      </Button>
    </Space>
  );

  const toolbar = (
    <Space wrap style={{ justifyContent: "space-between", width: "100%" }}>
      <span />
      <Space>
        {!wide && (
          <Button icon={<FilterOutlined />} onClick={() => setFiltersOpen(true)}>
            {t("dashboard.openFilters")}
          </Button>
        )}
        {data && <Typography.Text type="secondary">{t("dashboard.generated", { at: dayjs(data.generatedAt).format("HH:mm:ss") })}</Typography.Text>}
        <Link href="/stats">
          <Button icon={<BarChartOutlined />}>{t("nav.stats")}</Button>
        </Link>
        <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>
          {t("common.refresh")}
        </Button>
      </Space>
    </Space>
  );

  const shell = (body: ReactNode) => (
    <div style={{ display: "flex", gap: 16, alignItems: "flex-start" }}>
      <div style={{ flex: 1, minWidth: 0 }}>{body}</div>
      {wide ? (
        <aside
          style={{
            width: 300,
            flexShrink: 0,
            position: "sticky",
            top: 16,
            alignSelf: "flex-start",
            maxHeight: "calc(100vh - 112px)",
            overflowY: "auto",
          }}
        >
          <Card size="small" title={t("dashboard.filters")}>
            {filterPanel}
          </Card>
        </aside>
      ) : (
        <Drawer title={t("dashboard.filters")} placement="right" width={320} open={filtersOpen} onClose={() => setFiltersOpen(false)}>
          {filterPanel}
        </Drawer>
      )}
    </div>
  );

  if (error && !data)
    return shell(
      <Space direction="vertical" size={16} style={{ width: "100%" }}>
        {toolbar}
        <ErrorState error={error} onRetry={reload} />
      </Space>,
    );
  if (!data)
    return shell(
      <Space direction="vertical" size={16} style={{ width: "100%" }}>
        {toolbar}
        <SkelDashboard />
      </Space>,
    );

  const shop = data.shop ?? null;
  const c = data.comparison;
  const charts = data.charts;
  const sales = data.sales;
  const productsM = data.products;
  const shopsM = data.shopMetrics;
  const users = data.users;
  const prices = data.prices;
  const visitors = data.visitors;
  const addresses = data.addresses;
  const deliveries = data.deliveries;

  return shell(
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      {toolbar}
      {error && <Alert type="error" showIcon message={error.message} />}
      {shop && (
        <Alert
          type="info"
          showIcon
          message={
            <Space wrap>
              {t("stats.showingShop")}
              <Link href={`/shops/${shop.id}`}>
                <Typography.Text strong>{shop.name}</Typography.Text>
              </Link>
              <StatusTag value={shop.status} />
            </Space>
          }
          action={
            <Button size="small" onClick={() => setShopId(null)}>
              {t("stats.allShops")}
            </Button>
          }
        />
      )}

      {c && (
        <Card size="small" title={t("dashboard.vsPrevious")}>
          <Typography.Text type="secondary">
            {c.currentStart} – {c.currentEnd} {t("dashboard.versus")} {c.previousStart} – {c.previousEnd}
          </Typography.Text>
          <Row gutter={[16, 16]} style={{ marginTop: 12 }}>
            {[
              { title: t("dashboard.revenue"), d: c.revenue, href: "/orders", money: true, value: money(c.revenue.current) },
              { title: t("dashboard.orders"), d: c.orders, href: "/orders", value: c.orders.current },
              { title: t("dashboard.completed"), d: c.completed, href: "/orders", value: c.completed.current },
              { title: t("dashboard.canceled"), d: c.canceled, href: "/orders", value: c.canceled.current },
              { title: t("dashboard.section.users"), d: c.users, href: "/users", value: c.users.current },
              { title: t("dashboard.section.visitors"), d: c.visitors, value: c.visitors.current },
              { title: t("dashboard.itemsSold"), d: c.productsSold, href: "/listings", value: c.productsSold.current },
              { title: t("dashboard.newShops"), d: c.newShops, href: "/shops", value: c.newShops.current },
            ].map((k) => (
              <Col key={k.title} xs={24} sm={12} md={8} xl={6}>
                {k.href ? (
                  <Link href={k.href}>
                    <Card hoverable size="small">
                      <Statistic title={k.title} value={k.value} />
                      <Delta d={k.d} moneyVal={k.money} />
                    </Card>
                  </Link>
                ) : (
                  <Card size="small">
                    <Statistic title={k.title} value={k.value} />
                    <Delta d={k.d} moneyVal={k.money} />
                  </Card>
                )}
              </Col>
            ))}
          </Row>
        </Card>
      )}

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.sales")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {sales &&
          [
            { title: t("dashboard.revenue"), value: money(sales.revenue), href: "/orders" },
            { title: t("stats.avgOrder"), value: money(sales.avgOrder), href: "/orders" },
            { title: t("dashboard.profit"), value: money(sales.profit), hint: t("dashboard.profitHint") },
            { title: t("dashboard.deliveryFee"), value: money(sales.deliveryFees) },
            { title: t("dashboard.cogs"), value: money(sales.cogs) },
            { title: t("dashboard.itemsSold"), value: sales.items.toLocaleString(), href: "/listings" },
          ].map((k) => (
            <Col key={k.title} xs={24} sm={12} md={8} xl={4}>
              <Link href={k.href ?? "/orders"}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} />
                  {k.hint && <Typography.Text type="secondary">{k.hint}</Typography.Text>}
                </Card>
              </Link>
            </Col>
          ))}
      </Row>

      <StatsCharts data={data} loading={loading} />

      <Row gutter={[16, 16]}>
        <Col xs={24} xl={12}>
          <Card title={t("dashboard.salesVsPrev")} extra={t(`stats.per.${data.granularity ?? "DAY"}`)}>
            {charts?.salesVsPrevious?.length ? (
              <DualLineChart
                labels={charts.salesVsPrevious.map((p) => p.label)}
                current={{ name: t("dashboard.current"), color: "#1677ff", values: charts.salesVsPrevious.map((p) => Number(p.current)) }}
                previous={{ name: t("dashboard.previous"), color: "#8c8c8c", values: charts.salesVsPrevious.map((p) => Number(p.previous)) }}
              />
            ) : (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
            )}
          </Card>
        </Col>
        <Col xs={24} xl={12}>
          <Card title={t("dashboard.stackedOrders")} extra={t(`stats.per.${data.granularity ?? "DAY"}`)}>
            {charts?.stackedOrders?.length ? (
              <StackedBarChart
                labels={charts.stackedOrders.map((p) => p.label)}
                series={[
                  { name: t("dashboard.submitted"), color: "#0b7a75", values: charts.stackedOrders.map((p) => p.values.submitted ?? 0) },
                  { name: t("dashboard.completed"), color: "#52c41a", values: charts.stackedOrders.map((p) => p.values.completed ?? 0) },
                  { name: t("dashboard.canceled"), color: "#ff7875", values: charts.stackedOrders.map((p) => p.values.canceled ?? 0) },
                ]}
              />
            ) : (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
            )}
          </Card>
        </Col>
      </Row>

      <Row gutter={[16, 16]}>
        <Col xs={24} md={12} xl={8}>
          <Card title={t("dashboard.orderStatus")}>
            <DonutChart items={named(charts?.orderStatus, t, "status.")} />
          </Card>
        </Col>
        <Col xs={24} md={12} xl={8}>
          <Card title={t("dashboard.deliveryStatus")}>
            <PieChart items={named(charts?.deliveryStatus, t, "dashboard.deliv.")} />
          </Card>
        </Col>
        <Col xs={24} md={12} xl={8}>
          <Card title={t("dashboard.salesByKind")}>
            <BarChart
              labels={(charts?.salesByKind ?? []).map((i) => t(`kind.${i.name}` as MessageKey))}
              series={[{ name: t("dashboard.revenue"), color: "#1677ff", values: (charts?.salesByKind ?? []).map((i) => Number(i.value)) }]}
            />
          </Card>
        </Col>
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.products")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {productsM &&
          [
            { title: t("dashboard.productsTotal"), value: productsM.total, href: "/listings" },
            { title: t("dashboard.productsActive"), value: productsM.active, href: "/listings" },
            { title: t("dashboard.productsInactive"), value: productsM.inactive, href: "/listings" },
            { title: t("dashboard.productsOut"), value: productsM.outOfStock, href: "/listings" },
          ].map((k) => (
            <Col key={k.title} xs={12} md={6}>
              <Link href={k.href}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} />
                </Card>
              </Link>
            </Col>
          ))}
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} xl={10}>
          <Card title={t("dashboard.productKinds")}>
            <DonutChart items={named(charts?.productKinds, t, "kind.")} />
          </Card>
        </Col>
        <Col xs={24} xl={14}>
          <Card title={t("dashboard.bestSellers")} extra={<Link href="/listings">{t("common.view")}</Link>}>
            <HpTable<ProductPerf>
              rowKey="id"
              size="small"
              pagination={false}
              dataSource={productsM?.bestSellers ?? []}
              columns={[
                { title: t("shops.name"), dataIndex: "name", ellipsis: true, render: (v, r) => <Link href={`/listings?q=${encodeURIComponent(r.name)}`}>{v}</Link> },
                { title: t("dashboard.filterKind"), dataIndex: "kind", width: 110, render: (v: ProductKind) => t(`kind.${v}`) },
                { title: t("dashboard.salesQty"), dataIndex: "sales", align: "right", width: 90 },
                { title: t("dashboard.revenue"), dataIndex: "revenue", align: "right", width: 110, render: money },
                { title: t("wh.stock"), dataIndex: "stock", align: "right", width: 80 },
              ]}
            />
          </Card>
        </Col>
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.shops")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {shopsM &&
          [
            { title: t("dashboard.shopsTotal"), value: shopsM.total, href: "/shops" },
            { title: t("dashboard.shops"), value: shopsM.active, href: "/shops" },
            { title: t("dashboard.shopsWithOrders"), value: shopsM.withOrders, href: "/stats" },
            { title: t("dashboard.newShops"), value: shopsM.newInPeriod, href: "/shops" },
            { title: t("dashboard.shopRevenue"), value: money(shopsM.revenue), href: "/stats" },
          ].map((k) => (
            <Col key={k.title} xs={12} md={8} xl={shop ? 8 : 4} flex="1 1 180px">
              <Link href={k.href}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} />
                </Card>
              </Link>
            </Col>
          ))}
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} md={10}>
          <Card title={t("dashboard.shopStatus")}>
            <PieChart items={named(charts?.shopStatus, t, "status.")} />
          </Card>
        </Col>
        {!shop && (
          <Col xs={24} md={14}>
            <Card title={t("dashboard.topShops")} extra={<Link href="/stats">{t("stats.allShopsLink")}</Link>}>
              <HpTable<TopShop>
                rowKey="shopId"
                size="small"
                pagination={false}
                loading={loading}
                dataSource={data.topShops}
                onRow={(r) => ({ onClick: () => setShopId(r.shopId), style: { cursor: "pointer" } })}
                columns={[
                  { title: "#", width: 50, render: (_, __, i) => i + 1 },
                  {
                    title: t("shops.name"),
                    dataIndex: "name",
                    render: (v, r) => (
                      <Link href={`/shops/${r.shopId}?tab=stats`} onClick={(e) => e.stopPropagation()}>
                        {v}
                      </Link>
                    ),
                  },
                  { title: t("dashboard.orders"), dataIndex: "orders", align: "right" },
                  { title: t("dashboard.turnover"), dataIndex: "turnover", align: "right", render: money },
                ]}
              />
              <Typography.Text type="secondary">{t("stats.rowHint")}</Typography.Text>
            </Card>
          </Col>
        )}
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.users")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {users &&
          [
            { title: t("dashboard.usersTotal"), value: users.total, href: "/users" },
            { title: t("dashboard.usersActive"), value: users.active, href: "/users" },
            { title: t("dashboard.usersInactive"), value: users.inactive, href: "/users" },
            { title: t("dashboard.usersNew"), value: users.newInPeriod, href: "/users" },
            { title: t("dashboard.user.BUYER"), value: users.buyers },
            { title: t("dashboard.user.SHOP_OWNER"), value: users.shopOwners, href: "/shops" },
          ].map((k) => (
            <Col key={k.title} xs={12} md={8} xl={4}>
              <Link href={k.href ?? "/users"}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} />
                </Card>
              </Link>
            </Col>
          ))}
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} md={10}>
          <Card title={t("dashboard.userTypes")}>
            <DonutChart items={named(charts?.userTypes, t, "dashboard.chartUser.")} />
          </Card>
        </Col>
        <Col xs={24} md={14}>
          <Card title={t("dashboard.userGrowth")}>
            <BarChart
              labels={(charts?.usersOverTime ?? []).map((i) => i.name)}
              series={[{ name: t("dashboard.user.BUYER"), color: "#722ed1", values: (charts?.usersOverTime ?? []).map((i) => Number(i.value)) }]}
            />
          </Card>
        </Col>
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.prices")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {prices &&
          [
            { title: t("dashboard.pricesListed"), value: prices.listed },
            { title: t("dashboard.avgPrice"), value: money(prices.avgPrice) },
            { title: t("dashboard.avgMinPrice"), value: money(prices.avgMinPrice) },
            { title: t("dashboard.withMinPrice"), value: prices.withMinPrice, href: "/min-prices" },
            { title: t("dashboard.pricesDiscounted"), value: prices.discounted },
            { title: t("dashboard.priceChanges"), value: prices.changesInPeriod },
            { title: t("dashboard.promoOrders"), value: prices.promotionalOrders, href: "/preferentials" },
          ].map((k) => (
            <Col key={k.title} xs={12} md={8} xl={4}>
              <Link href={k.href ?? "/listings"}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} />
                </Card>
              </Link>
            </Col>
          ))}
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.visitors")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {visitors &&
          [
            { title: t("dashboard.visitorsTotal"), value: visitors.total },
            { title: t("dashboard.visitorsWired"), value: visitors.wired },
            { title: t("dashboard.visitorsMobile"), value: visitors.mobile },
            { title: t("dashboard.productViews"), value: visitors.productViews },
            { title: t("dashboard.shopsWithTraffic"), value: visitors.shopsWithTraffic },
            { title: t("dashboard.productsViewed"), value: visitors.productsViewed },
          ].map((k) => (
            <Col key={k.title} xs={12} md={8} xl={4}>
              <Card size="small">
                <Statistic title={k.title} value={k.value} />
              </Card>
            </Col>
          ))}
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} xl={12}>
          <Card title={t("dashboard.visitorTrend")}>
            {charts?.visitorsOverTime?.length ? (
              <DualLineChart
                labels={charts.visitorsOverTime.map((p) => p.label)}
                current={{ name: t("dashboard.current"), color: "#13c2c2", values: charts.visitorsOverTime.map((p) => Number(p.current)) }}
                previous={{ name: t("dashboard.previous"), color: "#8c8c8c", values: charts.visitorsOverTime.map((p) => Number(p.previous)) }}
              />
            ) : (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
            )}
          </Card>
        </Col>
        <Col xs={24} xl={12}>
          <Card title={t("dashboard.visitorArea")}>
            {charts?.visitorsOverTime?.length ? (
              <AreaChart
                labels={charts.visitorsOverTime.map((p) => p.label)}
                series={{ name: t("dashboard.visitorsTotal"), color: "#13c2c2", values: charts.visitorsOverTime.map((p) => Number(p.current)) }}
              />
            ) : (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />
            )}
          </Card>
        </Col>
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.deliveries")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {deliveries &&
          [
            { title: t("dashboard.deliv.total"), value: deliveries.total, href: "/orders" },
            { title: t("dashboard.deliv.pending"), value: deliveries.pending, href: "/orders" },
            { title: t("dashboard.deliv.processing"), value: deliveries.processing, href: "/orders" },
            { title: t("dashboard.deliv.delivered"), value: deliveries.delivered, href: "/orders" },
            { title: t("dashboard.deliv.delayed"), value: deliveries.delayed, href: "/orders" },
            { title: t("dashboard.deliv.failed"), value: deliveries.failed, href: "/orders" },
            { title: t("dashboard.deliv.returned"), value: deliveries.returned, href: "/orders" },
          ].map((k) => (
            <Col key={k.title} xs={12} md={8} xl={3}>
              <Link href={k.href}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} valueStyle={k.title === t("dashboard.deliv.delayed") && k.value > 0 ? { color: "#d46b08" } : undefined} />
                </Card>
              </Link>
            </Col>
          ))}
      </Row>

      <Typography.Title level={5} style={{ margin: 0 }}>
        {t("dashboard.section.addresses")}
      </Typography.Title>
      <Row gutter={[16, 16]}>
        {addresses &&
          [
            { title: t("dashboard.addrShops"), value: addresses.shops, href: "/shops" },
            { title: t("dashboard.addrOrders"), value: addresses.orders, href: "/orders" },
            { title: t("dashboard.addrBuyers"), value: addresses.buyerAddresses },
          ].map((k) => (
            <Col key={k.title} xs={24} sm={8}>
              <Link href={k.href ?? "/orders"}>
                <Card hoverable size="small">
                  <Statistic title={k.title} value={k.value} />
                </Card>
              </Link>
            </Col>
          ))}
      </Row>
      <Row gutter={[16, 16]}>
        <Col xs={24} md={8}>
          <Card title={t("dashboard.byCountry")}>
            <BarChart
              labels={(addresses?.byCountry ?? []).map((i) => i.name)}
              series={[{ name: t("dashboard.orders"), color: "#1677ff", values: (addresses?.byCountry ?? []).map((i) => Number(i.value)) }]}
            />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card title={t("dashboard.byProvince")}>
            <BarChart
              labels={(addresses?.byProvince ?? []).map((i) => i.name)}
              series={[{ name: t("dashboard.orders"), color: "#52c41a", values: (addresses?.byProvince ?? []).map((i) => Number(i.value)) }]}
            />
          </Card>
        </Col>
        <Col xs={24} md={8}>
          <Card title={t("dashboard.byCity")}>
            <BarChart
              labels={(addresses?.byCity ?? []).map((i) => i.name)}
              series={[{ name: t("dashboard.orders"), color: "#faad14", values: (addresses?.byCity ?? []).map((i) => Number(i.value)) }]}
            />
          </Card>
        </Col>
      </Row>

      <Row gutter={[16, 16]}>
        <Col xs={24} sm={8}>
          <Link href="/review">
            <Card hoverable size="small">
              <Statistic title={t("dashboard.reviewQueue")} value={data.submissions.REVIEWING ?? 0} valueStyle={(data.submissions.REVIEWING ?? 0) > 0 ? { color: "#d46b08" } : undefined} />
            </Card>
          </Link>
        </Col>
        <Col xs={24} sm={8}>
          <Link href="/reviews">
            <Card hoverable size="small">
              <Statistic title={t("dashboard.reviewsPending")} value={data.reviews.UNDER_REVIEW ?? 0} valueStyle={(data.reviews.UNDER_REVIEW ?? 0) > 0 ? { color: "#d46b08" } : undefined} />
            </Card>
          </Link>
        </Col>
        <Col xs={24} sm={8}>
          <Link href="/messages">
            <Card hoverable size="small">
              <Statistic title={t("dashboard.messagesPending")} value={data.pendingMessages} valueStyle={data.pendingMessages > 0 ? { color: "#d46b08" } : undefined} />
            </Card>
          </Link>
        </Col>
      </Row>
      <Typography.Text type="secondary">{t("dashboard.openHint")}</Typography.Text>
    </Space>,
  );
}
