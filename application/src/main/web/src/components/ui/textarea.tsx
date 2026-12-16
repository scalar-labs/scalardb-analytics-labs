import { cn } from "cn";
import type * as React from "react";

// shadcn/ui's Textarea, restyled to Graphite's sunken field with a soft blue focus halo.
function Textarea({ className, ...props }: React.ComponentProps<"textarea">) {
  return (
    <textarea
      data-slot="textarea"
      className={cn(
        "w-full resize-y rounded-md border border-border bg-background px-3 py-2.5 text-sm leading-[1.7] text-foreground transition-colors placeholder:text-faint focus:border-[#3d4f66] focus:shadow-[0_0_0_2px_rgb(91_155_224/0.25)] focus:outline-none disabled:cursor-not-allowed disabled:text-faint aria-invalid:border-destructive",
        className,
      )}
      {...props}
    />
  );
}

export { Textarea };
