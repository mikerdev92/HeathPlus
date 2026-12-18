"use client";

import { App, Button, Popconfirm, Space } from "antd";
import Link from "next/link";
import { useState } from "react";
import { ReasonModal } from "@/components/ReasonModal";
import { useI18n } from "@/i18n/I18nProvider";
import { errorText } from "@/lib/api";

/**
 * Approve (with a confirm) and Reject (asks for the reason) for one queue row. Reloads the queue after a decision;
 * the reason dialog stays open with the error toast if the server refuses.
 */
export function DecideButtons({
  name,
  reasonRequired = true,
  decide,
  onDone,
  success,
}: {
  name: string;
  reasonRequired?: boolean;
  decide: (approve: boolean, reason?: string) => Promise<unknown>;
  onDone: () => Promise<void> | void;
  success?: (approved: boolean) => string;
}) {
  const { t } = useI18n();
  const { message } = App.useApp();
  const [rejecting, setRejecting] = useState(false);

  async function run(approve: boolean, reason?: string) {
    try {
      await decide(approve, reason || undefined);
      message.success(success?.(approve) ?? t("common.done"));
      setRejecting(false);
      await onDone();
    } catch (e) {
      message.error(errorText(e, t("common.error")));
      throw e;
    }
  }

  return (
    <>
      <Space size={4}>
        <Popconfirm title={t("queue.approveConfirm", { name })} onConfirm={() => run(true).catch(() => undefined)}>
          <Button size="small" type="primary">
            {t("queue.approve")}
          </Button>
        </Popconfirm>
        <Button size="small" danger onClick={() => setRejecting(true)}>
          {t("queue.reject")}
        </Button>
      </Space>
      <ReasonModal
        open={rejecting}
        title={t("queue.rejectTitle", { name })}
        required={reasonRequired}
        onCancel={() => setRejecting(false)}
        onSubmit={(reason) => run(false, reason).catch(() => undefined)}
      />
    </>
  );
}

/** Shop ID linking to the shop's page. */
export function ShopLink({ id }: { id: number }) {
  return <Link href={`/shops/${id}`}>#{id}</Link>;
}
