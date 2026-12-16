import {
  ChevronRightIcon,
  CircleCheckIcon,
  CircleDashedIcon,
  CircleXIcon,
  TerminalIcon,
} from "lucide-react";
import type { ComponentProps, ReactNode } from "react";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible";
import { Spinner } from "@/components/ui/spinner";
import { cn } from "@/lib/utils";

// AI Elements' Tool, fitted to the agent's CLI operations: the header shows the command line the
// agent ran and its state, and the content shows the command's output as plain text. The product
// reports three states rather than the AI SDK's tool-part states, and labels come from the caller
// so they follow the screen's language.

export type ToolState = "running" | "succeeded" | "failed" | "unfinished";

export type ToolProps = ComponentProps<typeof Collapsible>;

export const Tool = ({ className, ...props }: ToolProps) => (
  <Collapsible
    className={cn(
      "group/tool not-prose w-full rounded-md border border-border bg-background data-[failed=true]:border-destructive/40",
      className,
    )}
    {...props}
  />
);

const STATE_ICONS: Record<ToolState, ReactNode> = {
  running: <Spinner className="size-3.5 text-muted-foreground" aria-hidden="true" role="none" />,
  succeeded: <CircleCheckIcon className="size-3.5 text-faint" aria-hidden="true" />,
  failed: <CircleXIcon className="size-3.5 text-destructive" aria-hidden="true" />,
  unfinished: <CircleDashedIcon className="size-3.5 text-faint" aria-hidden="true" />,
};

export type ToolHeaderProps = Omit<ComponentProps<typeof CollapsibleTrigger>, "title"> & {
  /** The command line the agent ran. */
  title: string;
  state: ToolState;
  /** The state in words, for assistive technology and the tooltip. */
  stateLabel: string;
};

export const ToolHeader = ({ className, title, state, stateLabel, ...props }: ToolHeaderProps) => (
  <CollapsibleTrigger
    className={cn(
      "flex w-full min-w-0 cursor-pointer items-center gap-2 rounded-md px-2.5 py-[7px] text-left text-xs text-muted-foreground hover:text-foreground",
      className,
    )}
    {...props}
  >
    <ChevronRightIcon
      className="size-3 shrink-0 transition-transform group-data-[state=open]/tool:rotate-90 motion-reduce:transition-none"
      aria-hidden="true"
    />
    <TerminalIcon className="size-3.5 shrink-0 text-faint" aria-hidden="true" />
    <code
      className={cn(
        "min-w-0 flex-1 truncate font-mono text-xs text-[#b8bfc8]",
        state === "failed" && "text-destructive",
      )}
    >
      {title}
    </code>
    <span className="ml-auto flex shrink-0 items-center" title={stateLabel}>
      {STATE_ICONS[state]}
      <span className="sr-only">{stateLabel}</span>
    </span>
  </CollapsibleTrigger>
);

export type ToolContentProps = ComponentProps<typeof CollapsibleContent>;

export const ToolContent = ({ className, ...props }: ToolContentProps) => (
  <CollapsibleContent
    className={cn("border-t border-line-soft text-popover-foreground outline-none", className)}
    {...props}
  />
);

export type ToolOutputProps = ComponentProps<"pre">;

/** What the command printed, as plain text. */
export const ToolOutput = ({ className, ...props }: ToolOutputProps) => (
  <pre
    className={cn(
      "m-0 max-h-60 overflow-auto py-2 pr-2.5 pl-[30px] font-mono text-xs break-all whitespace-pre-wrap text-muted-foreground",
      className,
    )}
    {...props}
  />
);
