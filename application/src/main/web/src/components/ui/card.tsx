import type { ComponentProps, ReactNode } from "react";
import { cn } from "@/lib/utils";

/** A flat panel with a hairline border. */
export function Card({ className, ...props }: ComponentProps<"section">) {
  return (
    <section className={cn("mb-4 rounded-md border border-line bg-panel", className)} {...props} />
  );
}

/** A panel's head: its title, and an aside at the right. */
export function CardTitle({
  className,
  aside,
  children,
  ...props
}: ComponentProps<"div"> & { aside?: ReactNode }) {
  return (
    <div
      className={cn(
        "flex items-center gap-2.5 border-b border-line px-[18px] py-[13px]",
        className,
      )}
      {...props}
    >
      <h2 className="m-0 flex min-w-0 items-center gap-2.5 text-[15px] leading-snug font-semibold">
        {children}
      </h2>
      {aside !== undefined && <span className="ml-auto text-xs text-muted">{aside}</span>}
    </div>
  );
}

/** A panel's padded body. */
export function CardBody({ className, ...props }: ComponentProps<"div">) {
  return <div className={cn("px-[18px] py-4", className)} {...props} />;
}
