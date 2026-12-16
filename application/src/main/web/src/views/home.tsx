import { Failure, Loading, PageHead } from "@/components/page";
import { Card, CardTitle } from "@/components/ui/card";
import { Table, Td, Th } from "@/components/ui/table";
import type { ElementKnowledge, ReviewItem, RootLevel } from "@/lib/api";
import { predicateName, suggestionName, t } from "@/lib/i18n";
import { useCatalog, useReview, useSources } from "@/lib/queries";
import { href } from "@/lib/route";
import { elementLabel, valueText } from "@/lib/utils";

export function allElements(root: RootLevel): ElementKnowledge[] {
  const elements = [...root.domainWide];
  for (const source of root.dataSources) {
    for (const namespace of source.namespaces) {
      for (const table of namespace.tables) {
        const unit = table.unit;
        if (unit)
          elements.push(unit.dataset, ...unit.fields, ...unit.measures, ...unit.correspondences);
      }
    }
  }
  return elements;
}

/** Review items once each: an item of a correspondence is listed under both of its tables. */
export function distinctItems(groups: { items: ReviewItem[] }[]): ReviewItem[] {
  const seen = new Map<string, ReviewItem>();
  for (const group of groups) {
    for (const item of group.items) seen.set(`${item.target.factAddress} ${item.item}`, item);
  }
  return [...seen.values()];
}

export function itemValue(item: ReviewItem): string {
  return item.item === "conflict"
    ? item.eligible.map((fact) => valueText(fact.revision.value)).join(" / ")
    : valueText(item.fact.revision.value);
}

export function itemSuggestion(item: ReviewItem): string | undefined {
  return item.item === "conflict"
    ? undefined
    : (item.evaluation.record.evaluator.reviewMaterial?.suggestedAnswer ?? undefined);
}

export function HomeView() {
  const catalog = useCatalog();
  const review = useReview();
  const sources = useSources();
  if (catalog.error) return <Failure error={catalog.error} />;
  if (!catalog.data) return <Loading />;

  let byHuman = 0;
  let byMachine = 0;
  for (const element of allElements(catalog.data.level)) {
    for (const address of element.predicates.addresses) {
      if (address.knowledge.status !== "selected") continue;
      if (address.knowledge.fact.revision.confirmationPath === "HUMAN_CONSENT") byHuman++;
      else byMachine++;
    }
  }
  const items = review.data ? distinctItems(review.data.groups) : [];
  const stats = [
    [byMachine, t("home.byMachine")],
    [byHuman, t("home.byHuman")],
    [items.length, t("home.awaiting")],
    [catalog.data.level.counts.missingCorePredicates, t("home.missing")],
  ] as const;

  return (
    <>
      <PageHead title={t("nav.home")} lead={t("home.lead")} />
      <Card>
        <CardTitle>{t("home.overview")}</CardTitle>
        <div className="grid grid-cols-4">
          {stats.map(([value, label]) => (
            <div key={label} className="border-l border-line px-5 py-1 first:border-l-0 first:pl-0">
              <b className="block text-3xl font-medium tabular-nums">{value}</b>
              <span className="text-[13px] text-ink-2">{label}</span>
            </div>
          ))}
        </div>
      </Card>
      <Card>
        <CardTitle aside={`${items.length} ${t("review.items")}`}>
          <a href={href("review")} className="hover:text-brand">
            {t("home.pending")}
          </a>
        </CardTitle>
        {review.error ? (
          <Failure error={review.error} />
        ) : items.length === 0 ? (
          <p className="text-ink-2">{t("home.noPending")}</p>
        ) : (
          <Table>
            <thead>
              <tr>
                <Th>{t("catalog.item")}</Th>
                <Th>{t("review.candidate")}</Th>
                <Th>{t("review.suggestion")}</Th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => (
                <tr key={`${item.target.factAddress} ${item.item}`}>
                  <Td>
                    <div className="font-mono text-xs text-ink-2">
                      {elementLabel(item.target.element)}
                    </div>
                    {predicateName(item.target.predicate)}
                  </Td>
                  <Td className="max-w-md">{itemValue(item)}</Td>
                  <Td>{suggestionName(itemSuggestion(item))}</Td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </Card>
      <Card>
        <CardTitle>{t("home.sources")}</CardTitle>
        {sources.error ? (
          <Failure error={sources.error} />
        ) : (
          <Table>
            <tbody>
              {(sources.data?.sources ?? []).map((source) => (
                <tr key={source.name}>
                  <Td className="font-semibold">{source.name}</Td>
                  <Td>{source.type}</Td>
                  <Td className="font-mono text-xs text-ink-2">
                    {[source.host, source.port, source.database].filter(Boolean).join(" · ")}
                  </Td>
                </tr>
              ))}
            </tbody>
          </Table>
        )}
      </Card>
    </>
  );
}
