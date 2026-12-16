import { cva, type VariantProps } from "class-variance-authority";
import type { ComponentProps } from "react";
import { Glyph, type KnowledgeState } from "@/components/ui/glyph";
import { cn } from "@/lib/utils";

const badgeVariants = cva(
  "inline-flex items-center gap-1.5 whitespace-nowrap rounded border px-2 text-xs leading-5",
  {
    variants: {
      tone: {
        machine: "border-accent/40 text-accent",
        human: "border-person/40 text-person",
        review: "border-awaiting/40 text-awaiting",
        conflict: "border-conflict/40 text-conflict",
        missing: "border-dashed border-line text-muted",
        danger: "border-danger/40 text-danger",
        neutral: "border-line text-muted",
      },
    },
    defaultVariants: { tone: "neutral" },
  },
);

export type BadgeTone = NonNullable<VariantProps<typeof badgeVariants>["tone"]>;

/** An outlined badge. A knowledge state's badge carries the state's glyph. */
export function Badge({
  className,
  tone,
  children,
  ...props
}: ComponentProps<"span"> & VariantProps<typeof badgeVariants>) {
  return (
    <span className={cn(badgeVariants({ tone }), className)} {...props}>
      {tone && tone !== "danger" && tone !== "neutral" && (
        <Glyph state={tone satisfies KnowledgeState} />
      )}
      {children}
    </span>
  );
}
