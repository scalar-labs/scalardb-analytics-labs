import { cn } from "cn";
import type * as React from "react";

// shadcn/ui's Input, restyled to Graphite's sunken field with a soft blue focus halo.
function Input({ className, type, ...props }: React.ComponentProps<"input">) {
  return (
    <input
      type={type}
      data-slot="input"
      className={cn(
        "h-9 w-full min-w-0 rounded-md border border-border bg-background px-3 text-sm text-foreground transition-colors file:inline-flex file:h-6 file:border-0 file:bg-transparent file:text-sm file:font-medium file:text-foreground placeholder:text-faint focus:border-[#3d4f66] focus:shadow-[0_0_0_2px_rgb(91_155_224/0.25)] focus:outline-none disabled:pointer-events-none disabled:cursor-not-allowed disabled:text-faint aria-invalid:border-destructive",
        className,
      )}
      {...props}
    />
  );
}

export { Input };
