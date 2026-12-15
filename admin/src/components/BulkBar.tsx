"use client";

import { Alert, Button, Space } from "antd";
import { useI18n } from "@/i18n/I18nProvider";

/** Shown above a table while rows are selected: the count, the bulk actions and Clear. */
export function BulkBar({ count, onClear, children }: { count: number; onClear: () => void; children: React.ReactNode }) {
  const { t } = useI18n();
  if (!count) return null;
  return (
    <Alert
      style={{ marginBottom: 12 }}
      type="info"
      message={
        <Space wrap>
          <strong>{t("common.selected", { n: count })}</strong>
          {children}
          <Button size="small" type="link" onClick={onClear}>
            {t("common.clear")}
          </Button>
        </Space>
      }
    />
  );
}
