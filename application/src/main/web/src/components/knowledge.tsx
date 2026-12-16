import { Glyph, type KnowledgeState } from "@/components/ui/glyph";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import type { AtAddress, FactRevision, Knowledge } from "@/lib/api";
import { checkMethodName, checkResultName, t } from "@/lib/i18n";
import { href } from "@/lib/route";
import { cn, valueText } from "@/lib/utils";

type Shown = { state: KnowledgeState; label: string };

export function knowledgeState(knowledge: Knowledge): Shown {
  switch (knowledge.status) {
    case "selected":
      return knowledge.fact.revision.confirmationPath === "HUMAN_CONSENT"
        ? { state: "human", label: t("state.human") }
        : { state: "machine", label: t("state.machine") };
    case "awaiting-judgement":
      return { state: "review", label: t("state.review") };
    case "conflict":
      return { state: "conflict", label: t("state.conflict") };
    case "missing-knowledge":
      return { state: "missing", label: t("state.missing") };
    default: {
      const unreachable: never = knowledge;
      return unreachable;
    }
  }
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

/** The checks a Fact Revision records, and which commit confirmed it. */
export function Evidence({ revision, className }: { revision: FactRevision; className?: string }) {
  return (
    <div
      className={cn(
        "rounded-md border border-line-soft bg-background px-3.5 py-2.5 text-[13px] leading-[1.7]",
        className,
      )}
    >
      {revision.checks.length === 0 ? (
        <div className="text-muted-foreground">{t("catalog.noEvidence")}</div>
      ) : (
        <ul className="space-y-1">
          {revision.checks.map((check, index) => (
            <li
              // Checks have no identity of their own; their order is fixed.
              // biome-ignore lint/suspicious/noArrayIndexKey: see above
              key={index}
              className="grid grid-cols-[8.5rem_5.5rem_1fr] gap-3"
            >
              <span className="text-muted-foreground">{checkMethodName(check.method)}</span>
              <span
                className={cn(
                  check.result === "SUPPORTED" && "text-person",
                  check.result === "REFUTED" && "text-destructive",
                  check.result === "UNDECIDABLE" && "text-muted-foreground",
                )}
              >
                {checkResultName(check.result)}
              </span>
              <span className="break-words text-prose">
                {check.finding ?? valueText(check.items)}
              </span>
            </li>
          ))}
        </ul>
      )}
      <div className="mt-1.5 font-mono text-xs break-all text-faint">{revision.urn}</div>
    </div>
  );
}

/** The link from unsettled knowledge to the proposal that settles it. */
export function ProposalLink({ address }: { address: AtAddress }) {
  return (
    <a
      href={href("review", { item: address.factAddress })}
      className="text-primary no-underline hover:underline"
    >
      {t("catalog.openProposal")}
    </a>
  );
}

/**
 * A value's knowledge state as a small glyph. The glyph opens how the value was confirmed: its
 * checks and commit, or the values in conflict, or the proposal that awaits judgement.
 */
export function StateMark({ address }: { address: AtAddress }) {
  const { state, label } = knowledgeState(address.knowledge);
  const knowledge = address.knowledge;
  return (
    <Popover>
      <PopoverTrigger asChild>
        <button
          type="button"
          title={label}
          aria-label={`${label}: ${t("catalog.howConfirmed")}`}
          className="mx-0.5 inline-flex size-[18px] shrink-0 cursor-pointer items-center justify-center rounded-sm align-[-3px] hover:bg-white/[0.07] data-[state=open]:bg-white/[0.07]"
        >
          <Glyph state={state} className={cn("size-2.5", state === "machine" && "opacity-70")} />
        </button>
      </PopoverTrigger>
      <PopoverContent align="start" className="w-[30rem] max-w-[calc(100vw-2rem)] gap-2 p-3">
        <div className="flex items-center gap-2 text-[13px]">
          <Glyph state={state} />
          <span className="font-medium">{label}</span>
          {knowledge.status === "selected" && (
            <span className="ml-auto text-xs text-muted-foreground">
              {t("catalog.commit", { n: knowledge.fact.revision.event.commit })}
            </span>
          )}
        </div>
        {knowledge.status === "selected" && <Evidence revision={knowledge.fact.revision} />}
        {knowledge.status === "conflict" && (
          <>
            <div className="text-xs text-muted-foreground">{t("catalog.conflicting")}</div>
            <ul className="dash-list text-[13px] text-prose">
              {knowledge.eligible.map((fact) => (
                <li key={fact.revision.urn}>{valueText(fact.revision.value)}</li>
              ))}
            </ul>
          </>
        )}
        {(knowledge.status === "conflict" || knowledge.status === "awaiting-judgement") && (
          <div className="text-[13px]">
            <ProposalLink address={address} />
          </div>
        )}
        {knowledge.status === "missing-knowledge" && (
          <div className="text-[13px] text-muted-foreground">{t("catalog.notConfirmed")}</div>
        )}
      </PopoverContent>
    </Popover>
  );
}
