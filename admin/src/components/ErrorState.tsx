"use client";

import { Button, Result } from "antd";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText } from "@/lib/api";

/** Full-width error with Retry, shown when a page's data could not be loaded. */
export function ErrorState({ error, onRetry }: { error: unknown; onRetry: () => void }) {
  const { t } = useI18n();
  return (
    <Result
      status="warning"
      title={t("common.loadFailed")}
      subTitle={errorText(error, t("common.error"))}
      extra={
        <Button type="primary" onClick={onRetry}>
          {t("common.retry")}
        </Button>
      }
    />
  );
}
