import type { ReactNode } from "react";
import { Alert, AlertDescription } from "@/components/ui/alert";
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
    <div className="mb-5 flex items-baseline gap-3.5">
      <h1 className="m-0 shrink-0 text-[22px] leading-[1.3] font-semibold tracking-[-0.01em]">
        {title}
      </h1>
      <p className="m-0 min-w-0 text-[13px] text-muted-foreground">{lead}</p>
      {aside && <div className="ml-auto shrink-0">{aside}</div>}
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
  return (
    <Alert variant="destructive">
      <AlertDescription>{message}</AlertDescription>
    </Alert>
  );
}

export function Loading() {
  return <p className="text-muted-foreground">{t("common.loading")}</p>;
}

export function Details({ value }: { value: unknown }) {
  return (
    <details className="mt-2 text-xs">
      <summary className="cursor-pointer text-muted-foreground hover:text-foreground">
        {t("common.details")}
      </summary>
      <pre className="mt-1.5 max-h-80 overflow-auto rounded-md border border-line-soft bg-background p-2.5 font-mono text-left whitespace-pre text-muted-foreground">
        {JSON.stringify(value, null, 2)}
      </pre>
    </details>
  );
}
