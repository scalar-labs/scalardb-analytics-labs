import { useMutation, useQueryClient } from "@tanstack/react-query";
import { type ReactNode, useCallback, useEffect, useRef, useState } from "react";
import { Value } from "@/components/knowledge";
import { Inline } from "@/components/markdown";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Glyph } from "@/components/ui/glyph";
import { Textarea } from "@/components/ui/textarea";
import { api, type ReviewItem } from "@/lib/api";
import { type MessageKey, predicateName, suggestionName, t } from "@/lib/i18n";
import { useReview } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, elementLabel, shortUrn, valueText } from "@/lib/utils";
import { distinctItems, itemKey } from "@/views/home";

const PRESENTATION_KIND = {
  candidate: "confirmation",
  retirement: "retirement",
  conflict: "conflict",
} as const;

type AnswerType = "consent" | "rejection" | "correction" | "unknown";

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

function useAnswer(item: ReviewItem, given: number | undefined) {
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
    onSuccess: () => client.invalidateQueries(),
  });
}

function useChoice(item: ReviewItem, given: number | undefined) {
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
    onSuccess: () => client.invalidateQueries(),
  });
}

const CHOICES: { type: AnswerType; label: MessageKey; icon: ReactNode }[] = [
  {
    type: "consent",
    label: "review.consent",
    icon: <Glyph state="human" className="text-current" />,
  },
  {
    type: "rejection",
    label: "review.reject",
    icon: (
      <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
        <path d="m3 3 6 6M9 3 3 9" stroke="currentColor" strokeWidth="1.5" />
      </svg>
    ),
  },
  {
    type: "correction",
    label: "review.correct",
    icon: (
      <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true">
        <path
          d="M2 10h2.2L10 4.2 7.8 2 2 7.8z"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.2"
        />
      </svg>
    ),
  },
  {
    type: "unknown",
    label: "review.unknown",
    icon: <Glyph state="missing" className="text-current" />,
  },
];

/** The decision area at the foot of a proposal. */
function Decide({ children }: { children: ReactNode }) {
  return (
    <div className="-mx-[26px] mt-1 border-t border-border bg-well px-[26px] pt-[18px] pb-[22px]">
      <h3 className="m-0 mb-3 text-[13px] font-semibold text-foreground">{t("review.decide")}</h3>
      {children}
    </div>
  );
}

function AnswerActions({ item, given }: { item: ReviewItem; given: number | undefined }) {
  const [choice, setChoice] = useState<AnswerType | null>(null);
  const [wording, setWording] = useState("");
  const answer = useAnswer(item, given);
  const needsWording = choice === "correction" && !wording.trim();
  return (
    <Decide>
      <fieldset
        aria-label={t("review.decide")}
        className="m-0 inline-flex overflow-hidden rounded-md border border-border p-0"
      >
        {CHOICES.map(({ type, label, icon }) => (
          <button
            key={type}
            type="button"
            aria-pressed={choice === type}
            onClick={() => setChoice(type)}
            className="inline-flex cursor-pointer items-center gap-2 border-l border-border bg-card px-[18px] py-2 text-sm text-[#c9ced5] first:border-l-0 hover:bg-raised hover:text-foreground focus-visible:-outline-offset-2 aria-pressed:bg-[#26303c] aria-pressed:text-white aria-pressed:shadow-[inset_0_-2px_0_var(--color-primary)]"
          >
            {icon}
            {type === "consent" && item.item === "retirement" ? t("review.retire") : t(label)}
          </button>
        ))}
      </fieldset>
      <div className="mt-3 grid grid-cols-[minmax(0,1fr)_auto] items-end gap-3">
        <Textarea
          rows={2}
          className="min-h-16"
          value={wording}
          onChange={(event) => setWording(event.target.value)}
          aria-label={t("review.wording")}
          placeholder={
            choice === "correction" ? t("review.wordingRequired") : t("review.wordingOptional")
          }
        />
        <Button
          disabled={choice === null || needsWording || answer.isPending}
          onClick={() => choice && answer.mutate({ type: choice, wording: wording.trim() })}
        >
          {t("review.record")}
        </Button>
      </div>
      <p className="m-0 mt-2 text-xs text-muted-foreground">{t("review.recordHint")}</p>
      {answer.error && <Failure error={answer.error} />}
    </Decide>
  );
}

function ConflictActions({
  item,
  given,
}: {
  item: Extract<ReviewItem, { item: "conflict" }>;
  given: number | undefined;
}) {
  const [wording, setWording] = useState("");
  const choice = useChoice(item, given);
  return (
    <Decide>
      <p className="m-0 mb-2.5 text-[13px] text-muted-foreground">{t("review.chooseLead")}</p>
      <div className="space-y-2">
        {item.eligible.map((fact) => (
          <div
            key={fact.revision.urn}
            className="flex items-start gap-3 rounded-md border border-border bg-background px-4 py-3"
          >
            <Value value={fact.revision.value} className="prose-jp flex-1 text-foreground" />
            <Button
              size="sm"
              disabled={choice.isPending}
              onClick={() => choice.mutate({ chosen: fact.revision.fact, wording: wording.trim() })}
            >
              {t("review.choose")}
            </Button>
          </div>
        ))}
      </div>
      <Textarea
        rows={2}
        className="mt-3 min-h-16"
        value={wording}
        onChange={(event) => setWording(event.target.value)}
        aria-label={t("review.wording")}
        placeholder={t("review.wordingOptional")}
      />
      {choice.error && <Failure error={choice.error} />}
    </Decide>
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

function Proposal({
  item,
  index,
  total,
  given,
  highlighted,
}: {
  item: ReviewItem;
  index: number;
  total: number;
  given: number | undefined;
  highlighted: boolean;
}) {
  const material =
    item.item === "conflict"
      ? undefined
      : (item.evaluation.record.evaluator.reviewMaterial ?? undefined);
  const reason = item.item === "conflict" ? undefined : item.evaluation.record.reason;
  return (
    <article
      id={`proposal-${index}`}
      className={cn(
        "mb-7 scroll-mt-2 overflow-hidden rounded-md border border-border bg-card",
        highlighted && "border-primary shadow-[0_0_0_1px_var(--color-primary)]",
      )}
    >
      <div className="border-b border-border bg-tint px-[26px] pt-[18px] pb-5">
        <div className="flex flex-wrap items-center gap-2.5 text-xs text-muted-foreground">
          <span className="font-mono">
            {index + 1} / {total}
          </span>
          {item.item === "conflict" ? (
            <Badge variant="conflict">{t("state.conflict")}</Badge>
          ) : (
            <Badge variant="review">{t("state.review")}</Badge>
          )}
          <Badge variant="neutral">{predicateName(item.target.predicate)}</Badge>
          <span className="font-mono break-all text-ink-2">
            {elementLabel(item.target.element)}
          </span>
        </div>
        <p className="m-0 mt-3 max-w-[44em] text-base leading-[1.85] font-medium text-bright">
          {material?.question ? (
            <Inline text={material.question} />
          ) : (
            `${predicateName(item.target.predicate)}: ${shortUrn(item.target.element)}`
          )}
        </p>
        {item.target.scopeDescription && (
          <p className="m-0 mt-1 text-[13px] text-muted-foreground">
            {item.target.scopeDescription}
          </p>
        )}
      </div>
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
        {item.item === "conflict" ? (
          <ConflictActions item={item} given={given} />
        ) : (
          <AnswerActions item={item} given={given} />
        )}
        <div className="pb-3">
          <Details value={item} />
        </div>
      </div>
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
    document
      .getElementById(`proposal-${index}`)
      ?.scrollIntoView({ behavior: smooth ? "smooth" : "auto", block: "start" });
  }, []);
  return [current, open];
}

export function ReviewView({ params }: { params: Record<string, string> }) {
  const review = useReview();
  const given = params.presentation ? Number(params.presentation) : undefined;
  // Fact URNs hold commas but never spaces.
  const presented = new Set((params.facts ?? "").split(/\s+/).filter(Boolean));
  const items = review.data ? distinctItems(review.data.groups) : [];
  const [current, open] = useCurrent(items.length);
  const focus = items.findIndex(
    (item) =>
      item.target.factAddress === params.item || factsOf(item).some((fact) => presented.has(fact)),
  );
  const opened = useRef<string | null>(null);
  useEffect(() => {
    const key = `${params.item ?? ""} ${params.facts ?? ""}`;
    if (focus < 0 || opened.current === key) return;
    opened.current = key;
    open(focus, false);
  }, [focus, open, params.item, params.facts]);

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
      ) : items.length === 0 ? (
        <p className="text-muted-foreground">{t("review.none")}</p>
      ) : (
        <div className="grid grid-cols-[232px_minmax(0,1fr)] items-start gap-6">
          <nav
            aria-label={t("nav.review")}
            className="sticky top-0 rounded-md border border-border bg-card"
          >
            <ol className="m-0 list-none p-1.5">
              {items.map((item, index) => (
                <li key={itemKey(item)}>
                  <button
                    type="button"
                    aria-current={current === index ? "true" : undefined}
                    onClick={() => open(index)}
                    className="relative block w-full cursor-pointer rounded-[5px] py-[9px] pr-2.5 pl-3 text-left text-muted-foreground hover:bg-white/[0.025] hover:text-foreground aria-[current=true]:bg-raised aria-[current=true]:text-foreground aria-[current=true]:before:absolute aria-[current=true]:before:inset-y-2.5 aria-[current=true]:before:left-0 aria-[current=true]:before:w-0.5 aria-[current=true]:before:rounded-sm aria-[current=true]:before:bg-primary aria-[current=true]:before:content-['']"
                  >
                    <span className="flex items-center gap-2 text-[13px] font-medium">
                      <span className="w-3.5 font-mono text-xs text-muted-foreground">
                        {index + 1}
                      </span>
                      <Glyph state={item.item === "conflict" ? "conflict" : "review"} />
                      {predicateName(item.target.predicate)}
                    </span>
                    <span className="mt-[3px] block truncate pl-[22px] font-mono text-xs text-[#7a828c]">
                      {shortTarget(item.target.element)}
                    </span>
                  </button>
                </li>
              ))}
            </ol>
            <div className="border-t border-border px-4 pt-2.5 pb-3 text-xs text-muted-foreground">
              {t("review.waiting", { n: items.length })}
            </div>
          </nav>
          <div className="min-w-0">
            {items.map((item, index) => (
              <Proposal
                key={itemKey(item)}
                item={item}
                index={index}
                total={items.length}
                given={given}
                highlighted={factsOf(item).some((fact) => presented.has(fact))}
              />
            ))}
          </div>
        </div>
      )}
    </>
  );
}
