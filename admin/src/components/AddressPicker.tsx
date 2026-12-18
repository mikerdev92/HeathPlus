"use client";

import { Form, Space } from "antd";
import { useEffect, useMemo, useRef, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";
import { locationsApi } from "@/lib/api";
import { CHINA, citiesOf, districtsOf, provincesOf, type LocationCatalog, type LocationValue } from "@/lib/locations";

type Props = {
  value?: LocationValue;
  onChange?: (v: { country: string; province: string; city: string; district: string }) => void;
  required?: boolean;
  /** When true, empty values are allowed (dashboard “all locations”). */
  allowClear?: boolean;
};

let cached: LocationCatalog | null = null;

function useCatalog() {
  const [catalog, setCatalog] = useState<LocationCatalog | null>(cached);
  useEffect(() => {
    if (cached) {
      setCatalog(cached);
      return;
    }
    locationsApi
      .get()
      .then((c) => {
        cached = c;
        setCatalog(c);
      })
      .catch(() => setCatalog({ countries: [] }));
  }, []);
  return catalog;
}

function WheelColumn({
  items,
  value,
  onChange,
  label,
}: {
  items: { code: string; name: string }[];
  value?: string;
  onChange: (code: string) => void;
  label: string;
}) {
  const ref = useRef<HTMLDivElement>(null);
  const codes = items.map((i) => i.code).join("\n");
  useEffect(() => {
    const i = items.findIndex((x) => x.code === value);
    const el = i >= 0 ? (ref.current?.children[i] as HTMLElement | undefined) : undefined;
    el?.scrollIntoView({ block: "nearest" });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [value, codes]);
  return (
    <div style={{ flex: 1, minWidth: 0, display: "flex", flexDirection: "column" }}>
      <div style={{ textAlign: "center", fontSize: 12, color: "var(--hp-text-3)", padding: "6px 0 4px" }}>{label}</div>
      <div ref={ref} style={{ flex: 1, overflowY: "auto", padding: "0 4px 8px" }}>
        {items.map((item) => {
          const on = item.code === value;
          return (
            <button
              key={item.code}
              type="button"
              onClick={() => onChange(item.code)}
              style={{
                display: "block",
                width: "100%",
                border: "none",
                background: on ? "var(--hp-soft-blue, #e6f4ff)" : "transparent",
                color: on ? "var(--hp-blue, #1677ff)" : "var(--hp-text)",
                fontWeight: on ? 600 : 400,
                fontSize: 14,
                lineHeight: "36px",
                padding: "0 8px",
                borderRadius: 6,
                cursor: "pointer",
                textAlign: "center",
                whiteSpace: "nowrap",
                overflow: "hidden",
                textOverflow: "ellipsis",
              }}
            >
              {item.name}
            </button>
          );
        })}
      </div>
    </div>
  );
}

function Wheels({
  provinces,
  cities,
  districts,
  province,
  city,
  district,
  onProvince,
  onCity,
  onDistrict,
  t,
}: {
  provinces: { code: string; name: string }[];
  cities: { code: string; name: string }[];
  districts: { code: string; name: string }[];
  province?: string;
  city?: string;
  district?: string;
  onProvince: (p: string) => void;
  onCity: (c: string) => void;
  onDistrict: (d: string) => void;
  t: (k: MessageKey) => string;
}) {
  return (
    <div
      style={{
        display: "flex",
        height: 216,
        border: "1px solid var(--hp-border, #d9d9d9)",
        borderRadius: 8,
        overflow: "hidden",
        background: "var(--hp-surface, #fff)",
      }}
    >
      <WheelColumn label={t("addr.province")} items={provinces} value={province} onChange={onProvince} />
      <div style={{ width: 1, background: "var(--hp-border, #f0f0f0)" }} />
      <WheelColumn label={t("addr.city")} items={cities} value={city} onChange={onCity} />
      <div style={{ width: 1, background: "var(--hp-border, #f0f0f0)" }} />
      <WheelColumn label={t("addr.district")} items={districts} value={district} onChange={onDistrict} />
    </div>
  );
}

/** One-panel China picker: scroll province, city and district together. Country is always China. */
export function AddressPicker({ value, onChange, required, allowClear }: Props) {
  const { t } = useI18n();
  const catalog = useCatalog();
  const province = value?.province ?? undefined;
  const city = value?.city ?? undefined;
  const district = value?.district ?? undefined;
  const provinces = useMemo(() => provincesOf(catalog, CHINA), [catalog]);
  const cities = useMemo(() => citiesOf(catalog, CHINA, province || provinces[0]?.code), [catalog, province, provinces]);
  const districts = useMemo(
    () => districtsOf(catalog, CHINA, province || provinces[0]?.code, city || cities[0]?.code),
    [catalog, province, provinces, city, cities],
  );

  const emit = (p?: string, y?: string, d?: string) => {
    onChange?.({ country: p ? CHINA : "", province: p ?? "", city: y ?? "", district: d ?? "" });
  };

  return (
    <Space direction="vertical" size={8} style={{ width: "100%" }}>
      <Wheels
        t={t}
        provinces={provinces.map((p) => ({ code: p.code, name: p.name }))}
        cities={cities.map((c) => ({ code: c.code, name: c.name }))}
        districts={districts.map((d) => ({ code: d.code, name: d.name }))}
        province={province}
        city={city}
        district={district}
        onProvince={(p) => emit(p, undefined, undefined)}
        onCity={(y) => emit(province || provinces[0]?.code, y, undefined)}
        onDistrict={(d) => emit(province || provinces[0]?.code, city || cities[0]?.code, d)}
      />
      {allowClear && (province || city || district) ? <a onClick={() => emit(undefined, undefined, undefined)}>{t("common.clear")}</a> : null}
      {required && (!province || !city || !district) ? <span style={{ color: "#cf1322", fontSize: 12 }}>{t("addr.required")}</span> : null}
    </Space>
  );
}

/** Form fields province / city / district, country stored as China. */
export function AddressFormFields({ required }: { required?: boolean }) {
  const { t } = useI18n();
  const form = Form.useFormInstance();
  const catalog = useCatalog();
  const province = Form.useWatch("province", form);
  const city = Form.useWatch("city", form);
  const district = Form.useWatch("district", form);
  const provinces = useMemo(() => provincesOf(catalog, CHINA), [catalog]);
  const cities = useMemo(() => citiesOf(catalog, CHINA, province || provinces[0]?.code), [catalog, province, provinces]);
  const districts = useMemo(
    () => districtsOf(catalog, CHINA, province || provinces[0]?.code, city || cities[0]?.code),
    [catalog, province, provinces, city, cities],
  );
  const rule = required ? [{ required: true, message: t("addr.required") }] : [];

  useEffect(() => {
    if (form.getFieldValue("country") !== CHINA) form.setFieldsValue({ country: CHINA });
  }, [form]);

  return (
    <>
      <Form.Item name="country" hidden initialValue={CHINA}>
        <input type="hidden" />
      </Form.Item>
      <Form.Item label={t("addr.location")} required={required} style={{ marginBottom: 8 }}>
        <Wheels
          t={t}
          provinces={provinces.map((p) => ({ code: p.code, name: p.name }))}
          cities={cities.map((c) => ({ code: c.code, name: c.name }))}
          districts={districts.map((d) => ({ code: d.code, name: d.name }))}
          province={province}
          city={city}
          district={district}
          onProvince={(p) => form.setFieldsValue({ country: CHINA, province: p, city: undefined, district: undefined })}
          onCity={(y) => form.setFieldsValue({ country: CHINA, province: province || provinces[0]?.code, city: y, district: undefined })}
          onDistrict={(d) =>
            form.setFieldsValue({
              country: CHINA,
              province: province || provinces[0]?.code,
              city: city || cities[0]?.code,
              district: d,
            })
          }
        />
      </Form.Item>
      <Form.Item name="province" rules={rule} hidden>
        <input type="hidden" />
      </Form.Item>
      <Form.Item name="city" rules={rule} hidden>
        <input type="hidden" />
      </Form.Item>
      <Form.Item name="district" rules={rule} hidden>
        <input type="hidden" />
      </Form.Item>
    </>
  );
}
