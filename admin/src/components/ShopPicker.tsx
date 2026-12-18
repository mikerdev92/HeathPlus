"use client";

import { Select } from "antd";
import { useEffect, useRef, useState } from "react";
import { useI18n } from "@/i18n/I18nProvider";
import { shopsApi } from "@/lib/api";

type Option = { value: number; label: string };

/** Searchable shop selector (by name, 20 at a time); empty = all shops. */
export function ShopPicker({
  value,
  onChange,
  width = 260,
}: {
  value: number | null;
  onChange: (id: number | null, name?: string) => void;
  width?: number | string;
}) {
  const { t } = useI18n();
  const [q, setQ] = useState("");
  const [options, setOptions] = useState<Option[]>([]);
  const [loading, setLoading] = useState(false);
  const seq = useRef(0);

  useEffect(() => {
    const mine = ++seq.current;
    const timer = setTimeout(async () => {
      setLoading(true);
      try {
        const r = await shopsApi.list({ q: q || undefined, page: 1, size: 20 });
        if (mine === seq.current) setOptions(r.items.map((s) => ({ value: s.id, label: `${s.name} (#${s.id})` })));
      } catch {
        if (mine === seq.current) setOptions([]);
      } finally {
        if (mine === seq.current) setLoading(false);
      }
    }, 250);
    return () => clearTimeout(timer);
  }, [q]);

  return (
    <Select<number>
      showSearch
      allowClear
      filterOption={false}
      style={{ width }}
      placeholder={t("stats.allShops")}
      value={value ?? undefined}
      loading={loading}
      options={options}
      onSearch={setQ}
      onChange={(v, o) => onChange(v ?? null, (o as Option | undefined)?.label)}
      notFoundContent={loading ? undefined : t("stats.noShops")}
    />
  );
}
