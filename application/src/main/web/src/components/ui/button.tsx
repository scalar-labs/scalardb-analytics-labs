import { Slot } from "@radix-ui/react-slot";
import { cva, type VariantProps } from "class-variance-authority";
import type { ComponentProps } from "react";
import { cn } from "@/lib/utils";

const buttonVariants = cva(
  "inline-flex cursor-pointer items-center justify-center gap-2 whitespace-nowrap rounded-md border text-sm transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed [&_svg]:size-3.5 [&_svg]:shrink-0",
  {
    variants: {
      variant: {
        default:
          "border-accent bg-accent font-semibold text-[#0d1824] hover:bg-[#6ca8e6] disabled:border-line disabled:bg-transparent disabled:text-faint",
        outline:
          "border-line bg-panel text-[#c9ced5] hover:bg-raised hover:text-ink disabled:text-faint",
        ghost:
          "border-transparent text-muted hover:bg-white/[0.04] hover:text-ink disabled:text-faint",
        danger:
          "border-danger/40 bg-transparent text-danger hover:bg-danger/10 disabled:text-faint",
      },
      size: {
        default: "h-[38px] px-[18px]",
        sm: "h-8 px-3 text-[13px]",
        icon: "size-8",
      },
    },
    defaultVariants: { variant: "default", size: "default" },
  },
);

export function Button({
  className,
  variant,
  size,
  asChild = false,
  ...props
}: ComponentProps<"button"> & VariantProps<typeof buttonVariants> & { asChild?: boolean }) {
  const Component = asChild ? Slot : "button";
  return <Component className={cn(buttonVariants({ variant, size }), className)} {...props} />;
}
