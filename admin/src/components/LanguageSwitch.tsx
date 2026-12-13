"use client";

import { GlobalOutlined } from "@ant-design/icons";
import { Select } from "antd";
import { useI18n } from "@/i18n/I18nProvider";
import type { Locale } from "@/i18n/messages";

export function LanguageSwitch() {
  const { locale, setLocale, t } = useI18n();
  return (
    <Select<Locale>
      aria-label={t("common.language")}
      value={locale}
      onChange={setLocale}
      suffixIcon={<GlobalOutlined />}
      style={{ width: 120 }}
      options={[
        { value: "en", label: "English" },
        { value: "zh-CN", label: "简体中文" },
      ]}
    />
  );
}
