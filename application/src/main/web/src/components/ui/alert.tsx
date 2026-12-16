import type { ComponentProps } from "react";
import { cn } from "@/lib/utils";

export function Alert({
  className,
  tone = "info",
  ...props
}: ComponentProps<"div"> & { tone?: "info" | "error" }) {
  return (
    <div
      className={cn(
        "my-2 rounded-md px-3 py-2 text-[13px]",
        tone === "error" ? "bg-bad-soft text-bad" : "bg-brand-soft text-brand-ink",
        className,
      )}
      {...props}
    />
  );
}
