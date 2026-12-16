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
        "my-2 rounded-md border px-3.5 py-2.5 text-[13px] leading-[1.7]",
        tone === "error"
          ? "border-danger/40 bg-danger/[0.06] text-[#eba497]"
          : "border-accent/40 bg-accent/[0.06] text-[#a9c9ee]",
        className,
      )}
      {...props}
    />
  );
}
