import { useMutation, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { Value } from "@/components/knowledge";
import { Inline } from "@/components/markdown";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Glyph } from "@/components/ui/glyph";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { api, type ReviewItem } from "@/lib/api";
import { type MessageKey, predicateName, suggestionName, t } from "@/lib/i18n";
import { useReview } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, elementLabel, shortUrn, valueText } from "@/lib/utils";
import { distinctItems, itemKey, itemSuggestion } from "@/views/home";

const PRESENTATION_KIND = {
  candidate: "confirmation",
  retirement: "retirement",
  conflict: "conflict",
} as const;

type AnswerType = "consent" | "rejection" | "correction" | "unknown";

/** What the owner recorded for a proposal on this screen. */
type Outcome =
  | { kind: "answer"; type: AnswerType; wording: string }
  | { kind: "choice"; value: unknown; wording: string };

/** A proposal on the screen: still undecided, or recorded here and kept in place. */
type Entry = { key: string; item: ReviewItem; outcome: Outcome | null };

function summary(item: ReviewItem): string {
  return `${item.target.predicate} of ${shortUrn(item.target.element)}: ${valueText(
    item.item === "conflict"
      ? item.eligible.map((fact) => fact.revision.value)
      : item.fact.revision.value,
  )}`.slice(0, 500);
}

function factsOf(item: ReviewItem): string[] {
  return item.item === "conflict"
    ? item.eligible.map((fact) => fact.revision.fact)
    : [item.fact.revision.fact];
}

/** The presentation the answer goes with: the agent's, or one registered for this screen. */
async function presentation(item: ReviewItem, given: number | undefined): Promise<number> {
  if (given !== undefined) return given;
  const presented = await api<{ presentation: number }>(
    "review-presentation",
    "POST",
    "/api/semantic/present",
    {
      kind: PRESENTATION_KIND[item.item],
      fact: factsOf(item),
      context: `Shown on the Web UI review screen: ${summary(item)}`,
    },
  );
  return presented.presentation;
}

const DEFAULT_WORDING: Record<Exclude<AnswerType, "correction">, string> = {
  consent: "Consented on the Web UI review screen.",
  rejection: "Rejected on the Web UI review screen.",
  unknown: "Unknown to the deciding party.",
};

function useAnswer(
  item: ReviewItem,
  given: number | undefined,
  onRecorded: (outcome: Outcome) => void,
) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async ({ type, wording }: { type: AnswerType; wording: string }) => {
      if (item.item === "conflict") throw new Error("A conflict is resolved by choosing.");
      if (type === "correction" && !wording) throw new Error(t("review.correctionNeedsWording"));
      const number = await presentation(item, given);
      const answer: Record<string, unknown> = {
        fact: item.fact.revision.fact,
        type,
        wording: wording || DEFAULT_WORDING[type === "correction" ? "consent" : type],
        presentation: number,
      };
      if (type === "correction") answer.contextSummary = summary(item);
      if (item.item === "retirement") answer.transition = "retire";
      return api("answer-submission", "POST", "/api/semantic/answer", { answers: [answer] });
    },
    onSuccess: (_, { type, wording }) => {
      onRecorded({ kind: "answer", type, wording });
      return client.invalidateQueries();
    },
  });
}

function useChoice(
  item: Extract<ReviewItem, { item: "conflict" }>,
  given: number | undefined,
  onRecorded: (outcome: Outcome) => void,
) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: async ({ chosen, wording }: { chosen: string; wording: string }) => {
      const facts = factsOf(item);
      const number = await presentation(item, given);
      return api("conflict-resolution", "POST", "/api/semantic/select", {
        "fact-address": item.target.factAddress,
        fact: chosen,
        "passed-over": facts.filter((fact) => fact !== chosen),
        wording: wording || "Chosen on the Web UI review screen.",
        presentation: number,
      });
    },
    onSuccess: (_, { chosen, wording }) => {
      const value = item.eligible.find((fact) => fact.revision.fact === chosen)?.revision.value;
      onRecorded({ kind: "choice", value, wording });
      return client.invalidateQueries();
    },
  });
}

/**
 * Whether a key press belongs to something else: typing in a field, a modified press such as a
 * browser shortcut, or a held key.
 */
function ignoredKey(event: KeyboardEvent): boolean {
  if (event.defaultPrevented || event.repeat || event.metaKey || event.ctrlKey || event.altKey) {
    return true;
  }
  const target = event.target;
  return (
    target instanceof HTMLElement &&
    (target.isContentEditable || ["INPUT", "TEXTAREA", "SELECT"].includes(target.tagName))
  );
}

/** Calls `handle` with each free key press while `active`; `handle` tells whether it used the key. */
function useKeys(active: boolean, handle: (key: string) => boolean) {
  const latest = useRef(handle);
  useEffect(() => {
    latest.current = handle;
  });
  useEffect(() => {
    if (!active) return;
    const pressed = (event: KeyboardEvent) => {
      if (!ignoredKey(event) && latest.current(event.key.toLowerCase())) event.preventDefault();
    };
    window.addEventListener("keydown", pressed);
    return () => window.removeEventListener("keydown", pressed);
  }, [active]);
}

function Key({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <kbd
      className={cn(
        "inline-grid h-[18px] min-w-[18px] place-items-center rounded-[3px] border border-border bg-background px-1 font-mono text-[11px] leading-none font-normal text-muted-foreground",
        className,
      )}
    >
      {children}
    </kbd>
  );
}

const CORRECT_ICON = (
  <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
    <path d="M2 10h2.2L10 4.2 7.8 2 2 7.8z" fill="none" stroke="currentColor" strokeWidth="1.2" />
  </svg>
);

const REJECT_ICON = (
  <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
    <path d="m3 3 6 6M9 3 3 9" stroke="currentColor" strokeWidth="1.5" />
  </svg>
);

/** The four answers, in the order of their keys 1 to 4. */
const CHOICES: {
  type: AnswerType;
  label: MessageKey;
  done: MessageKey;
  icon: ReactNode;
  tone: string;
}[] = [
  {
    type: "consent",
    label: "review.consent",
    done: "review.consented",
    icon: <Glyph state="human" className="text-current" />,
    tone: "text-person",
  },
  {
    type: "rejection",
    label: "review.reject",
    done: "review.rejected",
    icon: REJECT_ICON,
    tone: "text-destructive",
  },
  {
    type: "correction",
    label: "review.correct",
    done: "review.corrected",
    icon: CORRECT_ICON,
    tone: "text-primary",
  },
  {
    type: "unknown",
    label: "review.unknown",
    done: "review.unknownRecorded",
    icon: <Glyph state="missing" className="text-current" />,
    tone: "text-muted-foreground",
  },
];

const SUGGESTED: Record<string, AnswerType> = { consent: "consent", reject: "rejection" };

function choiceLabel(item: ReviewItem, type: AnswerType, label: MessageKey): string {
  return type === "consent" && item.item === "retirement" ? t("review.retire") : t(label);
}

/**
 * The bar a proposal's reading ends in: it stays at the foot of the view while the proposal shows.
 * Its offset matches the main area's bottom padding, so it sits on the window's edge.
 */
function DecisionBar({ children }: { children: ReactNode }) {
  return (
    <section
      aria-label={t("review.decide")}
      className="sticky -bottom-10 z-10 border-t border-border bg-well/95 px-[26px] pt-3 pb-3.5 shadow-[0_-10px_24px_-12px_rgb(0_0_0/0.6)] backdrop-blur-sm"
    >
      {children}
    </section>
  );
}

function NoteField({
  note,
  setNote,
  disabled,
}: {
  note: string;
  setNote: (note: string) => void;
  disabled: boolean;
}) {
  return (
    <Input
      value={note}
      disabled={disabled}
      onChange={(event) => setNote(event.target.value)}
      onKeyDown={(event) => {
        if (event.key === "Escape") event.currentTarget.blur();
      }}
      aria-label={t("review.note")}
      placeholder={t("review.notePlaceholder")}
      className="h-8 bg-background/80 text-[13px]"
    />
  );
}

function AnswerBar({
  item,
  given,
  active,
  onRecorded,
}: {
  item: Exclude<ReviewItem, { item: "conflict" }>;
  given: number | undefined;
  active: boolean;
  onRecorded: (outcome: Outcome) => void;
}) {
  const [note, setNote] = useState("");
  const [correcting, setCorrecting] = useState(false);
  const answer = useAnswer(item, given, onRecorded);
  const suggested = SUGGESTED[itemSuggestion(item) ?? ""];
  const choose = (type: AnswerType) => {
    if (answer.isPending) return;
    if (type === "correction") setCorrecting(true);
    else answer.mutate({ type, wording: note.trim() });
  };
  const correct = () => {
    if (note.trim() && !answer.isPending)
      answer.mutate({ type: "correction", wording: note.trim() });
  };
  useKeys(active && !correcting, (key) => {
    const choice = CHOICES[Number(key) - 1];
    if (!choice || key === " ") return false;
    choose(choice.type);
    return true;
  });

  return (
    <DecisionBar>
      {correcting ? (
        <div>
          <label
            htmlFor={`correction-${item.target.factAddress}`}
            className="mb-1.5 flex items-center gap-2 text-[13px] font-semibold text-foreground"
          >
            <span className="text-primary">{CORRECT_ICON}</span>
            {t("review.correctLead")}
          </label>
          <Textarea
            id={`correction-${item.target.factAddress}`}
            rows={3}
            // The person chose to correct, so the field takes the focus.
            autoFocus
            value={note}
            disabled={answer.isPending}
            onChange={(event) => setNote(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === "Escape") setCorrecting(false);
              if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) {
                event.preventDefault();
                correct();
              }
            }}
            placeholder={t("review.wordingRequired")}
            className="min-h-20 bg-background"
          />
          <div className="mt-2 flex items-center gap-2">
            <span className="mr-auto text-xs text-muted-foreground">{t("review.correctKeys")}</span>
            <Button variant="ghost" size="sm" onClick={() => setCorrecting(false)}>
              {t("review.cancel")}
            </Button>
            <Button size="sm" disabled={!note.trim() || answer.isPending} onClick={correct}>
              {t("review.recordCorrection")}
            </Button>
          </div>
        </div>
      ) : (
        <>
          <NoteField note={note} setNote={setNote} disabled={answer.isPending} />
          <div className="mt-2.5 flex flex-wrap items-center gap-x-4 gap-y-2">
            <fieldset
              aria-label={t("review.decide")}
              disabled={answer.isPending}
              className="m-0 inline-flex overflow-hidden rounded-md border border-border p-0"
            >
              {CHOICES.map(({ type, label, icon }, index) => (
                <button
                  key={type}
                  type="button"
                  onClick={() => choose(type)}
                  aria-keyshortcuts={String(index + 1)}
                  aria-describedby={
                    suggested === type ? `suggested-${item.target.factAddress}` : undefined
                  }
                  className="relative inline-flex cursor-pointer items-center gap-2 border-l border-border bg-card py-2 pr-2.5 pl-4 text-sm text-[#c9ced5] first:border-l-0 hover:bg-raised hover:text-foreground focus-visible:-outline-offset-2 disabled:cursor-wait disabled:text-faint"
                >
                  {icon}
                  {choiceLabel(item, type, label)}
                  <Key className={cn(!active && "opacity-0")}>{index + 1}</Key>
                  {suggested === type && (
                    <span
                      aria-hidden
                      className="absolute inset-x-3 bottom-0 h-0.5 rounded-t-sm bg-primary/70"
                    />
                  )}
                </button>
              ))}
            </fieldset>
            <span className="text-xs text-muted-foreground">
              {answer.isPending ? (
                t("review.recording")
              ) : suggested ? (
                <span id={`suggested-${item.target.factAddress}`}>
                  <span className="mr-1.5 inline-block h-0.5 w-3 rounded-sm bg-primary/70 align-middle" />
                  {t("review.suggestedMark")}
                </span>
              ) : null}
            </span>
          </div>
        </>
      )}
      {answer.error && (
        <div className="mt-2.5">
          <Failure error={answer.error} />
        </div>
      )}
    </DecisionBar>
  );
}

function ConflictBar({
  item,
  given,
  active,
  onRecorded,
}: {
  item: Extract<ReviewItem, { item: "conflict" }>;
  given: number | undefined;
  active: boolean;
  onRecorded: (outcome: Outcome) => void;
}) {
  const [note, setNote] = useState("");
  const choice = useChoice(item, given, onRecorded);
  const choose = (chosen: string) => {
    if (!choice.isPending) choice.mutate({ chosen, wording: note.trim() });
  };
  useKeys(active, (key) => {
    const fact = item.eligible[Number(key) - 1];
    if (!fact || key === " ") return false;
    choose(fact.revision.fact);
    return true;
  });
  return (
    <DecisionBar>
      <p className="m-0 mb-2 text-[13px] text-muted-foreground">{t("review.chooseLead")}</p>
      <div className="max-h-[38vh] space-y-1.5 overflow-auto">
        {item.eligible.map((fact, index) => (
          <div
            key={fact.revision.urn}
            className="flex items-start gap-3 rounded-md border border-border bg-background px-3.5 py-2.5"
          >
            <Value value={fact.revision.value} className="prose-jp flex-1 text-foreground" />
            <Button
              size="sm"
              variant="outline"
              disabled={choice.isPending}
              onClick={() => choose(fact.revision.fact)}
              aria-keyshortcuts={String(index + 1)}
            >
              {t("review.choose")}
              <Key className={cn(!active && "opacity-0")}>{index + 1}</Key>
            </Button>
          </div>
        ))}
      </div>
      <div className="mt-2.5">
        <NoteField note={note} setNote={setNote} disabled={choice.isPending} />
      </div>
      {choice.isPending && (
        <p className="m-0 mt-2 text-xs text-muted-foreground">{t("review.recording")}</p>
      )}
      {choice.error && (
        <div className="mt-2.5">
          <Failure error={choice.error} />
        </div>
      )}
    </DecisionBar>
  );
}

/** The outcome's mark and words: what was recorded, in the colour of its answer. */
function outcomeShown(
  item: ReviewItem,
  outcome: Outcome,
): { icon: ReactNode; label: string; tone: string } {
  switch (outcome.kind) {
    case "answer": {
      const choice = CHOICES.find(({ type }) => type === outcome.type) ?? CHOICES[0];
      return {
        icon: choice?.icon,
        label:
          outcome.type === "consent" && item.item === "retirement"
            ? t("review.retired")
            : t(choice?.done ?? "review.consented"),
        tone: choice?.tone ?? "",
      };
    }
    case "choice":
      return {
        icon: <Glyph state="human" className="text-current" />,
        label: t("review.chose"),
        tone: "text-person",
      };
    default: {
      const unreachable: never = outcome;
      return unreachable;
    }
  }
}

function OutcomeLine({ item, outcome }: { item: ReviewItem; outcome: Outcome }) {
  const { icon, label, tone } = outcomeShown(item, outcome);
  return (
    <div className="border-t border-border bg-well px-[26px] py-3.5">
      <p className={cn("m-0 flex items-center gap-2 text-sm font-medium", tone)}>
        {icon}
        {label}
        {outcome.kind === "choice" && (
          <span className="font-normal text-foreground">
            <Value value={outcome.value} />
          </span>
        )}
      </p>
      {outcome.wording && (
        <p className="m-0 mt-1 pl-5 text-[13px] text-ink-2">
          {t("review.yourWords")} <span className="text-prose">{outcome.wording}</span>
        </p>
      )}
    </div>
  );
}

function Section({
  title,
  children,
  className,
}: {
  title?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn("border-t border-line-soft py-[18px] first:border-t-0", className)}>
      {title && (
        <h3 className="m-0 mb-2 flex items-center gap-2 text-[13px] font-semibold text-muted-foreground">
          {title}
        </h3>
      )}
      {children}
    </div>
  );
}

function Lines({ lines }: { lines: string[] }) {
  return (
    <ul className="dash-list m-0 list-none p-0 text-[15px] leading-[1.9] text-prose">
      {lines.map((line) => (
        <li key={line}>
          <Inline text={line} />
        </li>
      ))}
    </ul>
  );
}

function EvidenceMark({ children }: { children: ReactNode }) {
  return (
    <span className="inline-grid size-4 place-items-center rounded-[3px] border border-current font-mono text-[13px] leading-none">
      {children}
    </span>
  );
}

/** A proposal's target, in a few words for the queue. */
function shortTarget(element: string): string {
  const name = shortUrn(element).replace(/^[a-z-]+:/, "");
  return name.includes(",")
    ? name
        .split(",")
        .map((end) => end.split(".").slice(-2).join("."))
        .join(" ⇔ ")
    : name;
}

function ProposalHead({
  item,
  index,
  total,
  recorded,
}: {
  item: ReviewItem;
  index: number;
  total: number;
  recorded: boolean;
}) {
  const material =
    item.item === "conflict"
      ? undefined
      : (item.evaluation.record.evaluator.reviewMaterial ?? undefined);
  return (
    <div className="border-b border-border bg-tint px-[26px] pt-[18px] pb-5">
      <div className="flex flex-wrap items-center gap-2.5 text-xs text-muted-foreground">
        <span className="font-mono">
          {index + 1} / {total}
        </span>
        {recorded ? null : item.item === "conflict" ? (
          <Badge variant="conflict">{t("state.conflict")}</Badge>
        ) : (
          <Badge variant="review">{t("state.review")}</Badge>
        )}
        <Badge variant="neutral">{predicateName(item.target.predicate)}</Badge>
        <span className="font-mono break-all text-ink-2">{elementLabel(item.target.element)}</span>
      </div>
      <p className="m-0 mt-3 max-w-[44em] text-base leading-[1.85] font-medium text-bright">
        {material?.question ? (
          <Inline text={material.question} />
        ) : (
          `${predicateName(item.target.predicate)}: ${shortUrn(item.target.element)}`
        )}
      </p>
      {item.target.scopeDescription && (
        <p className="m-0 mt-1 text-[13px] text-muted-foreground">{item.target.scopeDescription}</p>
      )}
    </div>
  );
}

function Proposal({
  entry,
  index,
  total,
  given,
  highlighted,
  active,
  onRecorded,
}: {
  entry: Entry;
  index: number;
  total: number;
  given: number | undefined;
  highlighted: boolean;
  active: boolean;
  onRecorded: (key: string, item: ReviewItem, outcome: Outcome) => void;
}) {
  const { item, outcome } = entry;
  const recorded = useCallback(
    (next: Outcome) => onRecorded(entry.key, item, next),
    [onRecorded, entry.key, item],
  );
  const material =
    item.item === "conflict"
      ? undefined
      : (item.evaluation.record.evaluator.reviewMaterial ?? undefined);
  const reason = item.item === "conflict" ? undefined : item.evaluation.record.reason;
  return (
    <article
      id={`proposal-${index}`}
      tabIndex={-1}
      aria-label={`${index + 1} / ${total}`}
      className={cn(
        // Clipped rather than hidden, so the decision bar can stick to the foot of the view.
        "mb-7 scroll-mt-2 overflow-clip rounded-md border border-border bg-card focus:outline-none",
        highlighted && "border-primary shadow-[0_0_0_1px_var(--color-primary)]",
        outcome && "border-line-soft opacity-80",
      )}
    >
      <ProposalHead item={item} index={index} total={total} recorded={outcome !== null} />
      {outcome ? (
        <OutcomeLine item={item} outcome={outcome} />
      ) : (
        <>
          <div className="px-[26px] pt-1.5">
            {item.item !== "conflict" && (
              <Section title={t("review.proposed")}>
                <div className="max-w-[44em] rounded-md border border-border bg-background px-4 py-3 text-[15px] leading-[1.9]">
                  <Value value={item.fact.revision.value} />
                </div>
              </Section>
            )}
            {reason && (
              <Section title={t("review.whyNot")}>
                <p className="prose-jp m-0">
                  <Inline text={reason} />
                </p>
              </Section>
            )}
            {material?.uncertain && (
              <Section
                title={
                  <>
                    <Glyph state="review" />
                    {t("review.uncertain")}
                  </>
                }
              >
                <p className="prose-jp m-0 border-l-2 border-awaiting pl-4">
                  <Inline text={material.uncertain} />
                </p>
              </Section>
            )}
            {material && (
              <Section className="grid grid-cols-2">
                <div className="pr-[22px]">
                  <h3 className="m-0 mb-2 flex items-center gap-2 text-[13px] font-semibold text-[#9ec3ea]">
                    <EvidenceMark>+</EvidenceMark>
                    {t("review.for")}
                  </h3>
                  <Lines lines={material.evidenceFor ?? []} />
                </div>
                <div className="border-l border-border pl-[22px]">
                  <h3 className="m-0 mb-2 flex items-center gap-2 text-[13px] font-semibold text-[#d9a3a0]">
                    <EvidenceMark>−</EvidenceMark>
                    {t("review.against")}
                  </h3>
                  <Lines lines={material.evidenceAgainst ?? []} />
                </div>
              </Section>
            )}
            {material?.suggestedAnswer && (
              <Section className="grid grid-cols-[150px_minmax(0,1fr)] gap-[18px]">
                <div className="text-[13px] text-muted-foreground">
                  {t("review.suggestion")}
                  <strong className="mt-0.5 block text-[17px] font-semibold text-primary">
                    {suggestionName(material.suggestedAnswer)}
                  </strong>
                  <span className="mt-1.5 block text-xs leading-[1.6]">
                    {t("review.suggestionNote")}
                  </span>
                </div>
                <Lines lines={material.suggestionReasons ?? []} />
              </Section>
            )}
            {item.item === "candidate" && item.premiseItems.length > 0 && (
              <p className="m-0 mb-4 text-xs text-muted-foreground">
                {t("review.premises", { n: item.premiseItems.length })}
              </p>
            )}
            <div className="pb-3">
              <Details value={item} />
            </div>
          </div>
          {item.item === "conflict" ? (
            <ConflictBar item={item} given={given} active={active} onRecorded={recorded} />
          ) : (
            <AnswerBar item={item} given={given} active={active} onRecorded={recorded} />
          )}
        </>
      )}
    </article>
  );
}

/** The index of the proposal at the top of the scrolling main area. */
function useCurrent(count: number): [number, (index: number, animate?: boolean) => void] {
  const [current, setCurrent] = useState(0);
  useEffect(() => {
    const main = document.querySelector("main");
    if (!main) return;
    const changed = () => {
      const top = main.getBoundingClientRect().top + 120;
      let found = 0;
      for (let index = 0; index < count; index++) {
        const element = document.getElementById(`proposal-${index}`);
        if (element && element.getBoundingClientRect().top <= top) found = index;
      }
      setCurrent(found);
    };
    main.addEventListener("scroll", changed, { passive: true });
    return () => main.removeEventListener("scroll", changed);
  }, [count]);
  const open = useCallback((index: number, animate = true) => {
    setCurrent(index);
    const smooth = animate && !matchMedia("(prefers-reduced-motion: reduce)").matches;
    const element = document.getElementById(`proposal-${index}`);
    element?.scrollIntoView({ behavior: smooth ? "smooth" : "auto", block: "start" });
    element?.focus({ preventScroll: true });
  }, []);
  return [current, open];
}

/**
 * The proposals in the order they first appeared. A proposal recorded here stays in its place with
 * its outcome after the review no longer lists it; one that left the review otherwise is dropped.
 */
function arrange(
  items: ReviewItem[],
  recorded: ReadonlyMap<string, { item: ReviewItem; outcome: Outcome }>,
  ranks: Map<string, number>,
): Entry[] {
  for (const item of items) {
    const key = itemKey(item);
    if (!ranks.has(key)) ranks.set(key, ranks.size);
  }
  const live: Entry[] = items
    .filter((item) => !recorded.has(itemKey(item)))
    .map((item) => ({ key: itemKey(item), item, outcome: null }));
  const done: Entry[] = [...recorded].map(([key, { item, outcome }]) => ({ key, item, outcome }));
  return [...live, ...done].sort((a, b) => (ranks.get(a.key) ?? 0) - (ranks.get(b.key) ?? 0));
}

/** How long a recorded outcome stays in view before the next undecided proposal opens. */
const ADVANCE_DELAY = 700;

const END = "end";

export function ReviewView({ params }: { params: Record<string, string> }) {
  const review = useReview();
  const given = params.presentation ? Number(params.presentation) : undefined;
  // Fact URNs hold commas but never spaces.
  const presented = new Set((params.facts ?? "").split(/\s+/).filter(Boolean));
  const [recorded, setRecorded] = useState<
    ReadonlyMap<string, { item: ReviewItem; outcome: Outcome }>
  >(() => new Map());
  const ranks = useRef(new Map<string, number>());
  const entries = arrange(
    review.data ? distinctItems(review.data.groups) : [],
    recorded,
    ranks.current,
  );
  const undecided = entries.filter((entry) => !entry.outcome).length;
  const [current, open] = useCurrent(entries.length);
  const [next, setNext] = useState<{ key: string } | null>(null);
  const advance = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  useEffect(() => () => clearTimeout(advance.current), []);

  const focus = entries.findIndex(
    (entry) =>
      entry.item.target.factAddress === params.item ||
      factsOf(entry.item).some((fact) => presented.has(fact)),
  );
  const opened = useRef<string | null>(null);
  useEffect(() => {
    const key = `${params.item ?? ""} ${params.facts ?? ""}`;
    if (focus < 0 || opened.current === key) return;
    opened.current = key;
    open(focus, false);
  }, [focus, open, params.item, params.facts]);

  // Opens the proposal chosen after a recording, once the screen shows the recorded outcome.
  const entryKeys = entries.map((entry) => entry.key).join("\n");
  useEffect(() => {
    if (!next) return;
    setNext(null);
    const index = entryKeys.split("\n").indexOf(next.key);
    if (index >= 0) open(index);
    else
      document
        .getElementById("proposal-end")
        ?.scrollIntoView({ behavior: "smooth", block: "start" });
  }, [next, entryKeys, open]);

  const onRecorded = useCallback(
    (key: string, item: ReviewItem, outcome: Outcome) => {
      setRecorded((before) => new Map(before).set(key, { item, outcome }));
      const at = entries.findIndex((entry) => entry.key === key);
      const following = [...entries.slice(at + 1), ...entries.slice(0, Math.max(at, 0))].find(
        (entry) => !entry.outcome && entry.key !== key,
      );
      clearTimeout(advance.current);
      advance.current = setTimeout(() => setNext({ key: following?.key ?? END }), ADVANCE_DELAY);
    },
    [entries],
  );

  const firstUndecided = entries.findIndex((entry) => !entry.outcome);
  useKeys(entries.length > 0, (key) => {
    if (key !== "j" && key !== "k") return false;
    clearTimeout(advance.current);
    open(Math.min(Math.max(current + (key === "j" ? 1 : -1), 0), entries.length - 1));
    return true;
  });

  return (
    <>
      <PageHead title={t("nav.review")} lead={t("review.lead")} />
      {given !== undefined && (
        <Alert className="mb-4">
          <AlertDescription>
            {t("review.presented", { n: given })}{" "}
            <a className="underline" href={href("review")}>
              {t("review.withoutPresentation")}
            </a>
          </AlertDescription>
        </Alert>
      )}
      {review.error && <Failure error={review.error} />}
      {!review.data ? (
        <Loading />
      ) : entries.length === 0 ? (
        <p className="text-muted-foreground">{t("review.none")}</p>
      ) : (
        <div className="grid grid-cols-[232px_minmax(0,1fr)] items-start gap-6">
          <nav
            aria-label={t("nav.review")}
            className="sticky top-0 flex max-h-[calc(100vh-180px)] flex-col rounded-md border border-border bg-card"
          >
            <ol className="m-0 min-h-0 list-none overflow-auto p-1.5">
              {entries.map((entry, index) => {
                const shown = entry.outcome && outcomeShown(entry.item, entry.outcome);
                return (
                  <li key={entry.key}>
                    <button
                      type="button"
                      aria-current={current === index ? "true" : undefined}
                      onClick={() => {
                        clearTimeout(advance.current);
                        open(index);
                      }}
                      className="relative block w-full cursor-pointer rounded-[5px] py-[9px] pr-2.5 pl-3 text-left text-muted-foreground hover:bg-white/[0.025] hover:text-foreground aria-[current=true]:bg-raised aria-[current=true]:text-foreground aria-[current=true]:before:absolute aria-[current=true]:before:inset-y-2.5 aria-[current=true]:before:left-0 aria-[current=true]:before:w-0.5 aria-[current=true]:before:rounded-sm aria-[current=true]:before:bg-primary aria-[current=true]:before:content-['']"
                    >
                      <span className="flex items-center gap-2 text-[13px] font-medium">
                        <span className="w-3.5 font-mono text-xs text-muted-foreground">
                          {index + 1}
                        </span>
                        {shown ? (
                          <span className={cn("inline-flex", shown.tone)}>{shown.icon}</span>
                        ) : (
                          <Glyph state={entry.item.item === "conflict" ? "conflict" : "review"} />
                        )}
                        <span className={cn(shown && "text-faint")}>
                          {predicateName(entry.item.target.predicate)}
                        </span>
                      </span>
                      <span className="mt-[3px] block truncate pl-[22px] font-mono text-xs text-[#7a828c]">
                        {shown ? (
                          <span className={cn("font-sans", shown.tone)}>{shown.label}</span>
                        ) : (
                          shortTarget(entry.item.target.element)
                        )}
                      </span>
                    </button>
                  </li>
                );
              })}
            </ol>
            <div className="shrink-0 border-t border-border px-4 pt-2.5 pb-3 text-xs text-muted-foreground">
              <div aria-live="polite">{t("review.waiting", { n: undecided })}</div>
              <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1">
                <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                  <Key>J</Key>
                  {t("review.nextKey")}
                  <Key>K</Key>
                  {t("review.previousKey")}
                </span>
                <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
                  <Key>1</Key>–<Key>4</Key>
                  {t("review.answerKeys")}
                </span>
              </div>
            </div>
          </nav>
          <div className="min-w-0">
            {entries.map((entry, index) => {
              const facts = factsOf(entry.item);
              const isPresented = facts.some((fact) => presented.has(fact));
              // A conflict may have gained an eligible Fact since the agent presented it.
              const isCovered = facts.every((fact) => presented.has(fact));
              return (
                <Proposal
                  key={entry.key}
                  entry={entry}
                  index={index}
                  total={entries.length}
                  // The agent's presentation covers only the Facts it presented; an answer to
                  // a proposal it does not wholly cover goes with a presentation of this screen.
                  given={isCovered ? given : undefined}
                  highlighted={isPresented}
                  active={current === index}
                  onRecorded={onRecorded}
                />
              );
            })}
            {/* Room for the last proposal to reach the top, where the keys follow it. */}
            <div
              id="proposal-end"
              className="flex min-h-[70vh] scroll-mt-2 flex-col items-start gap-3 border-t border-dashed border-border pt-6 text-sm text-muted-foreground"
            >
              {undecided === 0 ? (
                <p className="m-0 flex items-center gap-2 text-foreground">
                  <Glyph state="human" />
                  {t("review.none")}
                </p>
              ) : (
                <>
                  <p className="m-0">{t("review.waiting", { n: undecided })}</p>
                  <Button variant="outline" size="sm" onClick={() => open(firstUndecided)}>
                    {t("review.firstUndecided")}
                  </Button>
                </>
              )}
            </div>
          </div>
        </div>
      )}
    </>
  );
}
