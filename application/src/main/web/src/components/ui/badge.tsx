import { cva, type VariantProps } from "class-variance-authority";
import { cn } from "cn";
import { Slot } from "radix-ui";
import type * as React from "react";
import { Glyph, type KnowledgeState } from "@/components/ui/glyph";

// shadcn/ui's Badge, restyled to Graphite's outlined badge, with a variant for each knowledge
// state that carries the state's glyph.
const badgeVariants = cva(
  "group/badge inline-flex w-fit shrink-0 items-center gap-1.5 overflow-hidden rounded border border-transparent px-2 text-xs leading-5 whitespace-nowrap transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring aria-invalid:border-destructive [&>svg]:pointer-events-none",
  {
    variants: {
      variant: {
        default: "border-primary bg-primary text-primary-foreground [a]:hover:bg-primary/80",
        secondary: "bg-secondary text-secondary-foreground [a]:hover:bg-secondary/80",
        destructive: "border-destructive/40 text-destructive [a]:hover:bg-destructive/10",
        outline: "border-border text-foreground [a]:hover:bg-raised",
        ghost: "text-muted-foreground hover:bg-white/[0.04]",
        link: "text-primary underline-offset-4 hover:underline",
        machine: "border-primary/40 text-primary",
        human: "border-person/40 text-person",
        review: "border-awaiting/40 text-awaiting",
        conflict: "border-conflict/40 text-conflict",
        missing: "border-dashed border-border text-muted-foreground",
        neutral: "border-border text-muted-foreground",
      },
    },
    defaultVariants: {
      variant: "default",
    },
  },
);

type BadgeVariant = NonNullable<VariantProps<typeof badgeVariants>["variant"]>;

function stateOf(variant: BadgeVariant): KnowledgeState | null {
  switch (variant) {
    case "machine":
    case "human":
    case "review":
    case "conflict":
    case "missing":
      return variant;
    case "default":
    case "secondary":
    case "destructive":
    case "outline":
    case "ghost":
    case "link":
    case "neutral":
      return null;
    default: {
      const unreachable: never = variant;
      return unreachable;
    }
  }
}

/** A badge. A knowledge state's badge carries the state's glyph before its children. */
function Badge({
  className,
  variant = "default",
  asChild = false,
  children,
  ...props
}: React.ComponentProps<"span"> & VariantProps<typeof badgeVariants> & { asChild?: boolean }) {
  const Comp = asChild ? Slot.Root : "span";
  const state = stateOf(variant ?? "default");

  return (
    <Comp
      data-slot="badge"
      data-variant={variant}
      className={cn(badgeVariants({ variant }), className)}
      {...props}
    >
      {state && !asChild ? (
        <>
          <Glyph state={state} />
          {children}
        </>
      ) : (
        children
      )}
    </Comp>
  );
}

export { Badge, badgeVariants };
