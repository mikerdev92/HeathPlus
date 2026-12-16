"use client";

import { DesktopOutlined, MoonOutlined, SunOutlined } from "@ant-design/icons";
import { Select } from "antd";
import { useI18n } from "@/i18n/I18nProvider";
import { useTheme, type ThemeMode } from "@/theme/ThemeProvider";

export function ThemeSwitch() {
  const { t } = useI18n();
  const { mode, setMode } = useTheme();
  const icon = mode === "dark" ? <MoonOutlined /> : mode === "light" ? <SunOutlined /> : <DesktopOutlined />;
  return (
    <Select<ThemeMode>
      aria-label={t("theme.label")}
      value={mode}
      onChange={setMode}
      suffixIcon={icon}
      style={{ width: 120 }}
      options={[
        { value: "system", label: t("theme.system") },
        { value: "light", label: t("theme.light") },
        { value: "dark", label: t("theme.dark") },
      ]}
    />
  );
}
