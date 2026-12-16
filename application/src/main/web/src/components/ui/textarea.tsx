import type { ComponentProps } from "react";
import { cn } from "@/lib/utils";

const FIELD =
  "w-full rounded-md border border-line bg-shell text-sm text-ink placeholder:text-faint focus:border-[#3d4f66] focus:shadow-[0_0_0_2px_rgb(91_155_224/0.25)] focus:outline-none";

export function Textarea({ className, ...props }: ComponentProps<"textarea">) {
  return (
    <textarea className={cn(FIELD, "resize-y px-3 py-2.5 leading-[1.7]", className)} {...props} />
  );
}

export function Input({ className, ...props }: ComponentProps<"input">) {
  return <input className={cn(FIELD, "h-9 px-3", className)} {...props} />;
}
