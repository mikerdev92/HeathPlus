"use client";

import { ReloadOutlined } from "@ant-design/icons";
import { Alert, Button, Space } from "antd";
import { SkelChart } from "@/components/skeletons";
import { useState } from "react";
import { ErrorState } from "@/components/ErrorState";
import { RangeFilter } from "@/components/RangeFilter";
import { StatsCharts } from "@/components/StatsCharts";
import { useRemote } from "@/hooks/useRemote";
import { useI18n } from "@/i18n/I18nProvider";
import { dashboardApi } from "@/lib/api";
import type { RangeQuery } from "@/lib/types";

/** One shop's order and sales charts for a chosen period (the shop page's Statistics tab). */
export function ShopStatsPanel({ shopId }: { shopId: number }) {
  const { t } = useI18n();
  const [range, setRange] = useState<RangeQuery>({ range: "LAST_30_DAYS" });
  const { data, loading, error, reload } = useRemote(() => dashboardApi.get(range, shopId), [range.range, range.from, range.to, shopId]);
  return (
    <Space direction="vertical" size={16} style={{ width: "100%" }}>
      <Space wrap style={{ justifyContent: "space-between", width: "100%" }}>
        <RangeFilter value={range} onChange={setRange} />
        <Button icon={<ReloadOutlined />} loading={loading} onClick={reload}>{t("common.refresh")}</Button>
      </Space>
      {error && data && <Alert type="error" showIcon message={error.message} />}
      {error && !data ? <ErrorState error={error} onRetry={reload} /> : !data ? <SkelChart /> : <StatsCharts data={data} loading={loading} />}
    </Space>
  );
}
