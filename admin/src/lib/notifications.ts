import type { MessageKey } from "@/i18n/messages";
import type { AppNotification } from "@/lib/types";
import { SERVICE_REQUEST_KIND } from "@/lib/api";

type T = (key: MessageKey, vars?: Record<string, string | number>) => string;

/** Where a staff notification leads in the admin website. */
const HREF: Record<string, (n: AppNotification) => string> = {
  STAFF_SHOP_STOPPED: (n) => `/shops/${n.linkId ?? n.shopId}`,
  STAFF_DEPOSIT: () => "/finance",
  STAFF_BILL_PAID: () => "/finance",
  STAFF_CLASSIFICATION: () => "/classification",
  STAFF_PREFERENTIAL: () => "/preferentials",
  STAFF_LOWEST: () => "/recommended-service",
  STAFF_MIN_PRICE: () => "/min-prices",
  STAFF_PHOTO: () => "/photography",
  STAFF_IMAGE: () => "/images",
  STAFF_QUESTION: () => "/questions",
  // An order's Awaiting Service has its own page; every other change request goes to Change requests.
  STAFF_CHANGE: (n) => (n.params.kind === SERVICE_REQUEST_KIND ? "/service-requests" : "/changes"),
  STAFF_SUGGESTION: () => "/threads",
  STAFF_AD: () => "/ads",
};

/** Title, text and link of a notification, in the current language; unknown types get a generic text. */
export function describe(n: AppNotification, t: T): { title: string; text: string; href: string | null } {
  const vars: Record<string, string> = { shop: "—", amount: "", number: "", count: "1", title: "", orders: "", kind: "", ...n.params };
  if (n.params.kind) {
    const k = `ads.kind.${n.params.kind}` as MessageKey;
    const label = t(k);
    vars.kind = label === k ? n.params.kind : label;
  }
  const titleKey = `notif.${n.type}.title` as MessageKey;
  const textKey = `notif.${n.type}.text` as MessageKey;
  const title = t(titleKey, vars);
  const known = title !== titleKey;
  return {
    title: known ? title : t("notif.generic.title"),
    text: known ? t(textKey, vars) : n.type,
    href: HREF[n.type]?.(n) ?? null,
  };
}
