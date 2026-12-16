import { cn } from "@/lib/utils";

/** The five states of a piece of knowledge. Each has its own shape; colour only reinforces it. */
export type KnowledgeState = "machine" | "human" | "review" | "conflict" | "missing";

export const STATE_COLOR: Record<KnowledgeState, string> = {
  machine: "text-primary",
  human: "text-person",
  review: "text-awaiting",
  conflict: "text-conflict",
  missing: "text-muted-foreground",
};

/**
 * A state's glyph: a filled dot for confirmed by the AI, a ringed dot for confirmed by a person, a
 * hollow ring awaiting judgement, two overlapping rings in conflict, and a dashed ring for unknown.
 */
export function Glyph({ state, className }: { state: KnowledgeState; className?: string }) {
  const classes = cn("shrink-0", STATE_COLOR[state], className);
  switch (state) {
    case "machine":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <circle cx="6" cy="6" r="4.5" fill="currentColor" />
        </svg>
      );
    case "human":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <circle cx="6" cy="6" r="5.25" fill="none" stroke="currentColor" strokeWidth="1" />
          <circle cx="6" cy="6" r="3.25" fill="currentColor" />
        </svg>
      );
    case "review":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <circle cx="6" cy="6" r="4.5" fill="none" stroke="currentColor" strokeWidth="1.5" />
        </svg>
      );
    case "conflict":
      return (
        <svg width="14" height="12" viewBox="0 0 14 12" aria-hidden="true" className={classes}>
          <circle cx="5" cy="6" r="4" fill="none" stroke="currentColor" strokeWidth="1.4" />
          <circle cx="9" cy="6" r="4" fill="none" stroke="currentColor" strokeWidth="1.4" />
        </svg>
      );
    case "missing":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <circle
            cx="6"
            cy="6"
            r="4.5"
            fill="none"
            stroke="currentColor"
            strokeWidth="1.3"
            strokeDasharray="2 1.6"
          />
        </svg>
      );
    default: {
      const unreachable: never = state;
      return unreachable;
    }
  }
}

/**
 * The build's activity: a grey ring while it is stopped, a still ring while it waits for work, and a
 * turning arc only while it works through tasks.
 */
export function BuildIndicator({
  state,
  className,
}: {
  state: "stopped" | "waiting" | "working";
  className?: string;
}) {
  return (
    <svg
      width="14"
      height="14"
      viewBox="0 0 14 14"
      aria-hidden="true"
      className={cn("shrink-0", className)}
    >
      <circle
        cx="7"
        cy="7"
        r="5.5"
        fill="none"
        stroke={state === "waiting" ? "rgb(91 155 224 / 0.55)" : "#2f3741"}
        strokeWidth="1.5"
      />
      {state === "waiting" && <circle cx="7" cy="7" r="1.6" fill="rgb(91 155 224 / 0.7)" />}
      {state === "working" && (
        <circle
          cx="7"
          cy="7"
          r="5.5"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.5"
          strokeDasharray="9 26"
          strokeLinecap="round"
          className="origin-center animate-spin text-primary [animation-duration:1.6s] [transform-box:fill-box] motion-reduce:animate-none"
        />
      )}
    </svg>
  );
}
