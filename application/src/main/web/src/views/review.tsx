import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Check, CircleHelp, PencilLine, X } from "lucide-react";
import { useState } from "react";
import { Value } from "@/components/knowledge";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Alert } from "@/components/ui/alert";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/textarea";
import { api, type Review, type ReviewItem } from "@/lib/api";
import { predicateName, suggestionName, t } from "@/lib/i18n";
import { useReview } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, elementLabel, shortUrn, valueText } from "@/lib/utils";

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

function AnswerActions({ item, given }: { item: ReviewItem; given: number | undefined }) {
  const [wording, setWording] = useState("");
  const answer = useAnswer(item, given);
  const submit = (type: AnswerType) => answer.mutate({ type, wording: wording.trim() });
  return (
    <div className="mt-4 border-t border-dashed border-line pt-3">
      <Input
        value={wording}
        onChange={(event) => setWording(event.target.value)}
        placeholder={t("review.wording")}
      />
      <div className="mt-2 flex flex-wrap gap-2">
        <Button
          variant="ok"
          size="sm"
          disabled={answer.isPending}
          onClick={() => submit("consent")}
        >
          <Check />
          {item.item === "retirement" ? t("review.retire") : t("review.consent")}
        </Button>
        <Button
          variant="danger"
          size="sm"
          disabled={answer.isPending}
          onClick={() => submit("rejection")}
        >
          <X />
          {t("review.reject")}
        </Button>
        <Button
          variant="outline"
          size="sm"
          disabled={answer.isPending}
          onClick={() => submit("correction")}
        >
          <PencilLine />
          {t("review.correct")}
        </Button>
        <Button
          variant="ghost"
          size="sm"
          disabled={answer.isPending}
          onClick={() => submit("unknown")}
        >
          <CircleHelp />
          {t("review.unknown")}
        </Button>
      </div>
      {answer.error && <Failure error={answer.error} />}
    </div>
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
    <div className="mt-4 space-y-2 border-t border-dashed border-line pt-3">
      <Input
        value={wording}
        onChange={(event) => setWording(event.target.value)}
        placeholder={t("review.wording")}
      />
      {item.eligible.map((fact) => (
        <div
          key={fact.revision.urn}
          className="flex items-start gap-3 rounded-md border border-line p-3"
        >
          <Value value={fact.revision.value} className="flex-1" />
          <Button
            size="sm"
            disabled={choice.isPending}
            onClick={() => choice.mutate({ chosen: fact.revision.fact, wording: wording.trim() })}
          >
            {t("review.choose")}
          </Button>
        </div>
      ))}
      {choice.error && <Failure error={choice.error} />}
    </div>
  );
}

function Proposal({
  item,
  given,
  highlighted,
}: {
  item: ReviewItem;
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
      className={cn(
        "mb-4 rounded-lg border border-line bg-white px-5 py-4",
        highlighted && "border-brand ring-2 ring-brand-soft",
      )}
    >
      <div className="flex items-center gap-2 text-xs text-muted">
        <span>{predicateName(item.target.predicate)}</span>·
        <span className="font-mono">{elementLabel(item.target.element)}</span>
        <Badge tone={item.item === "conflict" ? "bad" : "review"} className="ml-auto">
          {item.item === "conflict" ? t("state.conflict") : t("state.review")}
        </Badge>
      </div>
      <h3 className="mt-1 mb-2 text-[17px] font-semibold">
        {material?.question ??
          `${predicateName(item.target.predicate)}: ${shortUrn(item.target.element)}`}
      </h3>
      {item.target.scopeDescription && (
        <p className="text-[13px] text-ink-2">{item.target.scopeDescription}</p>
      )}
      {item.item !== "conflict" && (
        <div className="mb-3 text-sm">
          <b className="mr-2 font-semibold text-ink-2">{t("review.candidate")}</b>
          <Value value={item.fact.revision.value} />
        </div>
      )}
      {reason && (
        <div className="rounded-md bg-side px-4 py-2.5 text-sm text-ink-2">
          {t("review.whyNot")}: {reason}
        </div>
      )}
      {material && (
        <>
          {material.uncertain && <p className="mt-2 text-sm text-ink-2">{material.uncertain}</p>}
          <div className="mt-3 grid grid-cols-2 gap-4">
            <div>
              <h4 className="m-0 mb-1 text-[13px] font-semibold text-ok">{t("review.for")}</h4>
              <ul className="list-disc pl-5 text-sm">
                {(material.evidenceFor ?? []).map((line) => (
                  <li key={line}>{line}</li>
                ))}
              </ul>
            </div>
            <div>
              <h4 className="m-0 mb-1 text-[13px] font-semibold text-bad">{t("review.against")}</h4>
              <ul className="list-disc pl-5 text-sm">
                {(material.evidenceAgainst ?? []).map((line) => (
                  <li key={line}>{line}</li>
                ))}
              </ul>
            </div>
          </div>
          <div className="mt-3 border-l-3 border-brand pl-3 text-sm">
            {t("review.suggestion")}: <b>{suggestionName(material.suggestedAnswer)}</b>
            {(material.suggestionReasons ?? []).length > 0 && (
              <> — {(material.suggestionReasons ?? []).join(" ")}</>
            )}
          </div>
        </>
      )}
      {item.item === "candidate" && item.premiseItems.length > 0 && (
        <p className="mt-2 text-xs text-muted">
          {t("review.premises", { n: item.premiseItems.length })}
        </p>
      )}
      {item.item === "conflict" ? (
        <ConflictActions item={item} given={given} />
      ) : (
        <AnswerActions item={item} given={given} />
      )}
      <Details value={item} />
    </article>
  );
}

/**
 * The groups with each item once: an item about a correspondence comes under both of its tables,
 * and is shown under the first.
 */
function distinctGroups(groups: Review["groups"]): Review["groups"] {
  const seen = new Set<string>();
  return groups
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => {
        const key = `${item.target.factAddress} ${item.item}`;
        if (seen.has(key)) return false;
        seen.add(key);
        return true;
      }),
    }))
    .filter((group) => group.items.length > 0);
}

export function ReviewView({ params }: { params: Record<string, string> }) {
  const review = useReview();
  const given = params.presentation ? Number(params.presentation) : undefined;
  // Fact URNs hold commas but never spaces.
  const presented = new Set((params.facts ?? "").split(/\s+/).filter(Boolean));
  return (
    <>
      <PageHead title={t("nav.review")} lead={t("review.lead")} />
      {given !== undefined && (
        <Alert>
          {t("review.presented", { n: given })}{" "}
          <a className="underline" href={href("review")}>
            {t("review.withoutPresentation")}
          </a>
        </Alert>
      )}
      {review.error && <Failure error={review.error} />}
      {!review.data ? (
        <Loading />
      ) : review.data.groups.length === 0 ? (
        <p className="text-ink-2">{t("review.none")}</p>
      ) : (
        distinctGroups(review.data.groups).map((group) => (
          <section key={group.table ?? "domain"}>
            <div className="mt-5 mb-2.5 text-sm font-semibold text-ink-2">
              {group.table ? shortUrn(group.table) : t("review.domainWide")}（{group.items.length}{" "}
              {t("review.items")}）
            </div>
            {group.items.map((item) => (
              <Proposal
                key={`${item.target.factAddress} ${item.item}`}
                item={item}
                given={given}
                highlighted={factsOf(item).some((fact) => presented.has(fact))}
              />
            ))}
          </section>
        ))
      )}
    </>
  );
}
