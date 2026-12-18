"use client";

import { DatePicker, Segmented, Select, Space } from "antd";
import dayjs, { type Dayjs } from "dayjs";
import { useI18n } from "@/i18n/I18nProvider";
import type { DateRange, RangeQuery } from "@/lib/types";

const PRESETS: DateRange[] = [
  "TODAY",
  "YESTERDAY",
  "LAST_7_DAYS",
  "THIS_WEEK",
  "THIS_MONTH",
  "LAST_30_DAYS",
  "LAST_90_DAYS",
  "THIS_YEAR",
  "LAST_YEAR",
  "CUSTOM",
];
/** The longest custom range the server accepts (two years). */
export const MAX_RANGE_DAYS = 731;
const DAY = "YYYY-MM-DD";

/**
 * Preset periods (Today … Last 90 days) and Custom, which shows a from–to date picker. Future days and ranges longer
 * than [MAX_RANGE_DAYS] cannot be picked. Choosing Custom keeps the current preset's figures until both dates are set.
 */
export function RangeFilter({
  value,
  onChange,
  compact,
}: {
  value: RangeQuery;
  onChange: (v: RangeQuery) => void;
  /** Vertical Select for a sidebar instead of the wide segmented control. */
  compact?: boolean;
}) {
  const { t } = useI18n();
  const picked: [Dayjs, Dayjs] | null = value.from && value.to ? [dayjs(value.from), dayjs(value.to)] : null;
  const pick = (r: DateRange) => {
    if (r !== "CUSTOM") onChange({ range: r });
    else onChange({ range: "CUSTOM", from: dayjs().subtract(29, "day").format(DAY), to: dayjs().format(DAY) });
  };
  const customPicker =
    value.range === "CUSTOM" ? (
      <DatePicker.RangePicker
        allowClear={false}
        style={compact ? { width: "100%" } : undefined}
        value={picked}
        disabledDate={(d, info) => {
          if (d.isAfter(dayjs(), "day")) return true;
          const from = info?.from;
          return !!from && Math.abs(d.diff(from, "day")) >= MAX_RANGE_DAYS;
        }}
        presets={[
          { label: t("range.LAST_7_DAYS"), value: [dayjs().subtract(6, "day"), dayjs()] },
          { label: t("range.LAST_MONTH"), value: [dayjs().subtract(1, "month").startOf("month"), dayjs().subtract(1, "month").endOf("month")] },
          { label: t("range.THIS_YEAR"), value: [dayjs().startOf("year"), dayjs()] },
          { label: t("range.LAST_YEAR"), value: [dayjs().subtract(1, "year").startOf("year"), dayjs().subtract(1, "year").endOf("year")] },
        ]}
        onChange={(v) => {
          if (v?.[0] && v[1]) onChange({ range: "CUSTOM", from: v[0].format(DAY), to: v[1].format(DAY) });
        }}
      />
    ) : null;
  if (compact) {
    return (
      <Space direction="vertical" style={{ width: "100%" }} size={8}>
        <Select<DateRange>
          value={value.range}
          style={{ width: "100%" }}
          options={PRESETS.map((r) => ({ value: r, label: t(`range.${r}`) }))}
          onChange={pick}
        />
        {customPicker}
      </Space>
    );
  }
  return (
    <Space wrap>
      <Segmented<DateRange> value={value.range} onChange={pick} options={PRESETS.map((r) => ({ value: r, label: t(`range.${r}`) }))} />
      {customPicker}
    </Space>
  );
}
