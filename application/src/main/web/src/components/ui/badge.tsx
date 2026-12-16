import { cva, type VariantProps } from "class-variance-authority";
import type { ComponentProps } from "react";
import { cn } from "@/lib/utils";

const badgeVariants = cva(
  "inline-flex items-center gap-1.5 whitespace-nowrap rounded-full px-2.5 py-0.5 text-xs font-semibold",
  {
    variants: {
      tone: {
        human: "bg-ok-soft text-ok",
        machine: "bg-brand-soft text-brand-ink",
        review: "bg-warn-soft text-warn",
        bad: "bg-bad-soft text-bad",
        neutral: "bg-side text-ink-2",
      },
      dot: { true: "before:size-1.5 before:rounded-full before:bg-current before:content-['']" },
    },
    defaultVariants: { tone: "neutral", dot: true },
  },
);

export type BadgeTone = NonNullable<VariantProps<typeof badgeVariants>["tone"]>;

export function Badge({
  className,
  tone,
  dot,
  ...props
}: ComponentProps<"span"> & VariantProps<typeof badgeVariants>) {
  return <span className={cn(badgeVariants({ tone, dot }), className)} {...props} />;
}
