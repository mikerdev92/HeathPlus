"use client";

import { Tag } from "antd";
import { useI18n } from "@/i18n/I18nProvider";
import type { MessageKey } from "@/i18n/messages";

const colors: Record<string, string> = {
  ACTIVE: "green",
  SELLING: "green",
  APPROVED: "green",
  AVAILABLE: "green",
  UP: "green",
  SOLVED: "green",
  COMPLETED: "default",
  PUBLISHED: "green",
  SUSPENDED: "orange",
  UNDER_REVIEW: "gold",
  REVIEWING: "gold",
  PENDING: "gold",
  WAITING: "gold",
  NOT_PROCESSED: "gold",
  SCHEDULED: "blue",
  PAID: "cyan",
  ACCEPTED: "blue",
  PROGRESSING: "geekblue",
  REQUEST: "volcano",
  DISCUSSING: "blue",
  MEASURES: "volcano",
  UPDATING: "blue",
  DRAFT: "default",
  REGISTERED: "blue",
  DISABLED: "red",
  CLOSED: "red",
  BANNED: "red",
  REJECTED: "red",
  REVOKED: "red",
  CANCELED: "red",
  DOWN: "red",
  UNREACHABLE: "red",
  TRASH: "default",
};

/** Coloured, translated tag for any status enum value. */
export function StatusTag({ value }: { value: string | null | undefined }) {
  const { t } = useI18n();
  if (!value) return null;
  const key = `status.${value}` as MessageKey;
  const label = t(key);
  return <Tag color={colors[value] ?? "default"}>{label === key ? value : label}</Tag>;
}
