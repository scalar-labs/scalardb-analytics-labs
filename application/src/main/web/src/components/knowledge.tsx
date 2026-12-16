import { useState } from "react";
import { Badge, type BadgeTone } from "@/components/ui/badge";
import type { FactRevision, Knowledge } from "@/lib/api";
import { checkMethodName, checkResultName, t } from "@/lib/i18n";
import { cn, valueText } from "@/lib/utils";

type Shown = { tone: BadgeTone; label: string };

export function knowledgeState(knowledge: Knowledge): Shown {
  switch (knowledge.status) {
    case "selected":
      return knowledge.fact.revision.confirmationPath === "HUMAN_CONSENT"
        ? { tone: "human", label: t("state.human") }
        : { tone: "machine", label: t("state.machine") };
    case "awaiting-judgement":
      return { tone: "review", label: t("state.review") };
    case "conflict":
      return { tone: "bad", label: t("state.conflict") };
    case "missing-knowledge":
      return { tone: "neutral", label: t("state.missing") };
    default: {
      const unreachable: never = knowledge;
      return unreachable;
    }
  }
}

export function StateBadge({ knowledge }: { knowledge: Knowledge }) {
  const { tone, label } = knowledgeState(knowledge);
  return <Badge tone={tone}>{label}</Badge>;
}

export function Value({ value, className }: { value: unknown; className?: string }) {
  const text = valueText(value);
  const structured = text.includes("\n");
  return (
    <span
      className={cn(
        structured && "block whitespace-pre-wrap font-mono text-xs text-ink-2",
        className,
      )}
    >
      {text}
    </span>
  );
}

export function KnowledgeValue({ knowledge }: { knowledge: Knowledge }) {
  switch (knowledge.status) {
    case "selected":
      return <Value value={knowledge.fact.revision.value} />;
    case "conflict":
      return (
        <ul className="list-disc pl-4">
          {knowledge.eligible.map((fact) => (
            <li key={fact.revision.urn}>
              <Value value={fact.revision.value} />
            </li>
          ))}
        </ul>
      );
    case "awaiting-judgement":
      return (
        <span className="text-muted">
          {knowledge.candidates.length} {t("catalog.candidates")}
        </span>
      );
    case "missing-knowledge":
      return <span className="text-muted">—</span>;
    default: {
      const unreachable: never = knowledge;
      return unreachable;
    }
  }
}

/** The checks a Fact Revision records, and which commit confirmed it. */
export function Evidence({ revision }: { revision: FactRevision }) {
  return (
    <div className="mt-2 rounded-md bg-side px-3 py-2 text-[13px]">
      {revision.checks.length === 0 ? (
        <div className="text-muted">{t("catalog.noEvidence")}</div>
      ) : (
        <ul className="space-y-0.5">
          {revision.checks.map((check, index) => (
            <li
              // Checks have no identity of their own; their order is fixed.
              // biome-ignore lint/suspicious/noArrayIndexKey: see above
              key={index}
              className="grid grid-cols-[8.5rem_5.5rem_1fr] gap-2"
            >
              <span className="text-ink-2">{checkMethodName(check.method)}</span>
              <span
                className={cn(
                  check.result === "SUPPORTED" && "text-ok",
                  check.result === "REFUTED" && "text-bad",
                  check.result === "UNDECIDABLE" && "text-muted",
                )}
              >
                {checkResultName(check.result)}
              </span>
              <span className="break-words">{check.finding ?? valueText(check.items)}</span>
            </li>
          ))}
        </ul>
      )}
      <div className="mt-1 font-mono text-[11px] text-muted">{revision.urn}</div>
    </div>
  );
}

export function useToggle(): [boolean, () => void] {
  const [open, setOpen] = useState(false);
  return [open, () => setOpen((value) => !value)];
}
