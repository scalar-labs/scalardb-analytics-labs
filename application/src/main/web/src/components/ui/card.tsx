import type { ComponentProps } from "react";
import { cn } from "@/lib/utils";

export function Card({ className, ...props }: ComponentProps<"section">) {
  return (
    <section
      className={cn("mb-4 rounded-lg border border-line bg-white px-5 py-4", className)}
      {...props}
    />
  );
}

export function CardTitle({
  className,
  aside,
  children,
  ...props
}: ComponentProps<"h2"> & { aside?: React.ReactNode }) {
  return (
    <h2
      className={cn("mb-3 flex items-center gap-3 text-base font-semibold", className)}
      {...props}
    >
      {children}
      {aside !== undefined && (
        <span className="ml-auto text-[13px] font-normal text-muted">{aside}</span>
      )}
    </h2>
  );
}
