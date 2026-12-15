import dayjs from "dayjs";

export const dateTime = (v: string | null | undefined) => (v ? dayjs(v).format("YYYY-MM-DD HH:mm") : "—");
export const money = (v: number | null | undefined) =>
  v === null || v === undefined ? "—" : `¥${Number(v).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;

/** Summarises a bulk result for a toast; failed ids keep their reasons in the console for support. */
export function bulkSummary(r: { succeeded: number[]; failed: Record<string, string> }) {
  const failed = Object.keys(r.failed).length;
  if (failed) console.warn("Bulk action failures", r.failed);
  return { ok: r.succeeded.length, failed, firstError: Object.values(r.failed)[0] };
}
