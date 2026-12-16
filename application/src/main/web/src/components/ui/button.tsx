import { cva, type VariantProps } from "class-variance-authority";
import { cn } from "cn";
import { Slot } from "radix-ui";
import type * as React from "react";

// shadcn/ui's Button, restyled to Graphite: a hairline border on every variant, the primary action
// in dark text on blue, and a disabled state that drops colour rather than fading.
const buttonVariants = cva(
  "group/button inline-flex shrink-0 cursor-pointer items-center justify-center gap-2 rounded-md border text-sm whitespace-nowrap transition-colors select-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring disabled:cursor-not-allowed aria-invalid:border-destructive [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-3.5",
  {
    variants: {
      variant: {
        default:
          "border-primary bg-primary font-semibold text-primary-foreground hover:bg-[#6ca8e6] disabled:border-border disabled:bg-transparent disabled:text-faint",
        outline:
          "border-border bg-card text-[#c9ced5] hover:bg-raised hover:text-foreground aria-expanded:bg-raised aria-expanded:text-foreground disabled:text-faint",
        secondary:
          "border-transparent bg-secondary text-secondary-foreground hover:bg-raised disabled:text-faint",
        ghost:
          "border-transparent text-muted-foreground hover:bg-white/[0.04] hover:text-foreground aria-expanded:bg-white/[0.04] aria-expanded:text-foreground disabled:text-faint",
        destructive:
          "border-destructive/40 bg-transparent text-destructive hover:bg-destructive/10 disabled:text-faint",
        link: "border-transparent text-primary underline-offset-4 hover:underline",
      },
      size: {
        default: "h-[38px] px-[18px]",
        xs: "h-6 gap-1 px-2 text-xs [&_svg:not([class*='size-'])]:size-3",
        sm: "h-8 px-3 text-[13px]",
        lg: "h-10 px-5",
        icon: "size-8",
        "icon-xs": "size-6 [&_svg:not([class*='size-'])]:size-3",
        "icon-sm": "size-7",
        "icon-lg": "size-9",
      },
    },
    defaultVariants: {
      variant: "default",
      size: "default",
    },
  },
);

function Button({
  className,
  variant = "default",
  size = "default",
  asChild = false,
  ...props
}: React.ComponentProps<"button"> &
  VariantProps<typeof buttonVariants> & {
    asChild?: boolean;
  }) {
  const Comp = asChild ? Slot.Root : "button";

  return (
    <Comp
      data-slot="button"
      data-variant={variant}
      data-size={size}
      className={cn(buttonVariants({ variant, size, className }))}
      {...props}
    />
  );
}

export { Button, buttonVariants };
