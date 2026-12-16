import type { ReactNode } from "react";
import { Alert } from "@/components/ui/alert";
import { ApiError } from "@/lib/api";
import { t } from "@/lib/i18n";

export function PageHead({
  title,
  lead,
  aside,
}: {
  title: string;
  lead: string;
  aside?: ReactNode;
}) {
  return (
    <div className="mb-5 flex items-baseline justify-between gap-5">
      <div>
        <h1 className="m-0 text-[22px] font-semibold">{title}</h1>
        <p className="m-0 text-[13px] text-ink-2">{lead}</p>
      </div>
      {aside}
    </div>
  );
}

export function Failure({ error }: { error: unknown }) {
  const message =
    error instanceof ApiError
      ? `${error.code}: ${error.message}`
      : error instanceof Error
        ? error.message
        : String(error);
  return <Alert tone="error">{message}</Alert>;
}

export function Loading() {
  return <p className="text-muted">{t("common.loading")}</p>;
}

export function Details({ value }: { value: unknown }) {
  return (
    <details className="mt-2 text-xs">
      <summary className="cursor-pointer text-muted">{t("common.details")}</summary>
      <pre className="mt-1 max-h-80 overflow-auto rounded-md bg-side p-2 font-mono">
        {JSON.stringify(value, null, 2)}
      </pre>
    </details>
  );
}
