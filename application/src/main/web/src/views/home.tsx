import type { ReactNode } from "react";
import { Inline } from "@/components/markdown";
import { Failure, Loading, PageHead } from "@/components/page";
import { Card, CardAction, CardHeader, CardTitle } from "@/components/ui/card";
import { BuildIndicator, Glyph, type KnowledgeState } from "@/components/ui/glyph";
import type {
  ElementKnowledge,
  FactRevision,
  Review,
  ReviewItem,
  RootLevel,
  TableLevel,
  Target,
} from "@/lib/api";
import { useBuildActivity } from "@/lib/build";
import { predicateName, suggestionName, t } from "@/lib/i18n";
import { useCatalog, useDomain, useReview, useSources, useTasks } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, elementLabel, valueText } from "@/lib/utils";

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
    for (const item of group.items) seen.set(itemKey(item), item);
  }
  return [...seen.values()];
}

/**
 * A review item's key. A conflict is one per Fact Address; candidates and retirements are one per
 * Fact and the need that listed it, since several Facts can await consent at one address.
 */
export function itemKey(item: ReviewItem): string {
  return item.item === "conflict"
    ? `${item.target.factAddress} conflict`
    : `${item.fact.revision.fact} ${item.item} ${item.needArose}`;
}

/**
 * The confirmed Fact Addresses by how their selected Fact was confirmed, counted as the catalog's
 * own counts are: an address once, though a correspondence is listed under both of its tables,
 * and a conflict's still selected Fact as confirmed.
 */
export function confirmedByPath(root: RootLevel): { human: number; machine: number } {
  const paths = new Map<string, FactRevision["confirmationPath"]>();
  for (const element of allElements(root)) {
    for (const address of element.predicates.addresses) {
      const { knowledge } = address;
      const selected =
        knowledge.status === "selected"
          ? knowledge.fact
          : knowledge.status === "conflict"
            ? knowledge.selected
            : null;
      if (selected) paths.set(address.factAddress, selected.revision.confirmationPath);
    }
  }
  const human = [...paths.values()].filter((path) => path === "HUMAN_CONSENT").length;
  return { human, machine: paths.size - human };
}

export function itemSuggestion(item: ReviewItem): string | undefined {
  return item.item === "conflict"
    ? undefined
    : (item.evaluation.record.evaluator.reviewMaterial?.suggestedAnswer ?? undefined);
}

export function allTables(root: RootLevel): TableLevel[] {
  return root.dataSources.flatMap((source) =>
    source.namespaces.flatMap((namespace) => namespace.tables),
  );
}

const SOURCE_TYPES: Record<string, string> = { mysql: "MySQL", postgresql: "PostgreSQL" };

/** One of the overview's counts: a label with its glyph, a luminous numeral, and a note. */
function Count({
  label,
  glyph,
  value,
  note,
  awaiting = false,
}: {
  label: string;
  glyph: ReactNode;
  value: ReactNode;
  note: ReactNode;
  awaiting?: boolean;
}) {
  return (
    <div className="border-l border-border px-6 pt-5 pb-[22px] first:border-l-0">
      <div className="flex items-center gap-2 text-[13px] text-muted-foreground">
        {glyph}
        {label}
      </div>
      <div
        className={cn(
          "mt-4 mb-2.5 font-mono text-[54px] leading-none tracking-[-0.03em]",
          awaiting
            ? "text-[#f4c27a] [text-shadow:0_0_24px_rgb(226_166_75/0.38),0_0_2px_rgb(244_194_122/0.45)]"
            : "text-[#f3f6f9] [text-shadow:0_0_24px_rgb(160_195_235/0.28),0_0_2px_rgb(220_232_245/0.35)]",
        )}
      >
        {value}
      </div>
      <div className="text-xs leading-[1.6] text-muted-foreground">{note}</div>
    </div>
  );
}

function Unit({ children }: { children: ReactNode }) {
  return (
    <small className="ml-1 font-sans text-sm tracking-normal text-muted-foreground [text-shadow:none]">
      {children}
    </small>
  );
}

function TableCounts({ table }: { table: TableLevel }) {
  const counts = table.counts;
  const total = counts.confirmed + counts.awaitingReview + counts.missingCorePredicates;
  const width = (n: number) => `${total === 0 ? 0 : (n / total) * 100}%`;
  const parts: [KnowledgeState, number][] = [
    ["machine", counts.confirmed],
    ["review", counts.awaitingReview],
    ["missing", counts.missingCorePredicates],
  ];
  return (
    <a
      href={href("catalog", { table: table.canonical })}
      className="block border-t border-line-soft px-[18px] py-2.5 no-underline first:border-t-0 hover:bg-white/[0.022]"
    >
      <div className="font-mono text-[13px]">{table.canonical}</div>
      <div className="mt-1.5 flex gap-4 text-xs text-muted-foreground">
        {parts.map(([state, n]) => (
          <span key={state} className="inline-flex items-center gap-[5px]">
            <Glyph state={state} />
            <span className="font-mono text-foreground">{n}</span>
          </span>
        ))}
      </div>
      <div className="mt-2 flex h-[3px] gap-px overflow-hidden rounded-sm bg-[#2a3038]" aria-hidden>
        <i className="block bg-primary" style={{ width: width(counts.confirmed) }} />
        <i className="block bg-awaiting" style={{ width: width(counts.awaitingReview) }} />
      </div>
    </a>
  );
}

/**
 * The review's items under the table that lists them first, each item once; items of no table
 * (concepts, terms, calendars) come under their own heading.
 */
function pendingByTable(groups: Review["groups"]): { table: string | null; items: ReviewItem[] }[] {
  const seen = new Set<string>();
  return groups
    .map(({ table, items }) => ({
      table,
      items: items.filter((item) => {
        const key = itemKey(item);
        if (seen.has(key)) return false;
        seen.add(key);
        return true;
      }),
    }))
    .filter(({ items }) => items.length > 0);
}

/** What the owner is asked: the review material's question, or else the proposed value itself. */
function askedText(item: ReviewItem): string {
  if (item.item === "conflict") {
    return item.eligible.map((fact) => valueText(fact.revision.value)).join(" / ");
  }
  return (
    item.evaluation.record.evaluator.reviewMaterial?.question ?? valueText(item.fact.revision.value)
  );
}

/**
 * An element's name below its heading: under a table, the part after the table; under no table,
 * its kind and name.
 */
function elementUnder({ element, elementKind }: Target, table: string | null): string {
  const label = elementLabel(element);
  if (!table) return `${elementKind.toLowerCase().replaceAll("_", "-")}:${label}`;
  return label.startsWith(`${table}.`) && !label.includes("⇔")
    ? label.slice(table.length + 1)
    : label;
}

function PendingRow({ item, table }: { item: ReviewItem; table: string | null }) {
  const suggestion = itemSuggestion(item);
  return (
    <li className="border-t border-line-soft first:border-t-0">
      <a
        href={href("review", { item: item.target.factAddress })}
        className="group grid grid-cols-[12px_minmax(0,1fr)_auto] gap-x-[9px] px-[18px] py-3 no-underline hover:bg-white/[0.022]"
      >
        <span className="pt-[5px]">
          <Glyph state={item.item === "conflict" ? "conflict" : "review"} />
        </span>
        <span className="min-w-0">
          <span className="line-clamp-2 text-[13.5px] leading-[1.7] text-prose group-hover:text-bright">
            <Inline text={askedText(item)} />
          </span>
          <span className="mt-1 flex min-w-0 items-baseline gap-2 text-xs text-muted-foreground">
            <span className="shrink-0">{predicateName(item.target.predicate)}</span>
            <span className="truncate font-mono text-faint">
              {elementUnder(item.target, table)}
            </span>
          </span>
        </span>
        <span className="pt-[3px] text-right text-xs whitespace-nowrap text-muted-foreground">
          {item.item === "conflict" ? (
            <span className="text-conflict">{t("state.conflict")}</span>
          ) : (
            suggestion && (
              <>
                {t("review.suggestion")}{" "}
                <b className="font-medium text-[#c9ced5]">{suggestionName(suggestion)}</b>
              </>
            )
          )}
        </span>
      </a>
    </li>
  );
}

export function HomeView() {
  const catalog = useCatalog();
  const review = useReview();
  const sources = useSources();
  const activity = useBuildActivity();
  const tasks = useTasks();
  const domain = useDomain();
  if (catalog.error) return <Failure error={catalog.error} />;
  if (!catalog.data) return <Loading />;

  const { human: byHuman, machine: byMachine } = confirmedByPath(catalog.data.level);
  const items = review.data ? distinctItems(review.data.groups) : [];
  const states = tasks.data?.tasks.map((task) => task.status.state) ?? [];
  const buildState = activity?.state ?? "stopped";

  return (
    <>
      <PageHead title={t("nav.home")} lead={t("home.lead", { domain: domain ?? "" })} />
      <section
        aria-label={t("home.overview")}
        className="grid grid-cols-[1fr_1fr_1fr_1.25fr] rounded-md border border-border bg-card"
      >
        <Count
          label={t("home.confirmed")}
          glyph={<Glyph state="machine" />}
          value={byMachine + byHuman}
          note={t("home.confirmedNote", { machine: byMachine, human: byHuman })}
        />
        <Count
          awaiting
          label={t("state.review")}
          glyph={<Glyph state="review" />}
          value={items.length}
          note={
            <a href={href("review")} className="text-awaiting no-underline hover:underline">
              {t("home.awaitingNote")}
            </a>
          }
        />
        <Count
          label={t("state.missing")}
          glyph={<Glyph state="missing" />}
          value={catalog.data.level.counts.missingCorePredicates}
          note={t("home.missingNote")}
        />
        <Count
          label={t("nav.build")}
          glyph={<BuildIndicator state={buildState} />}
          value={
            <span className="flex items-baseline gap-[18px]">
              <span>
                {states.filter((state) => state === "succeeded").length}
                <Unit>{t("header.succeeded")}</Unit>
              </span>
              <span className="text-[26px] text-destructive [text-shadow:0_0_18px_rgb(224_123_107/0.3)]">
                {states.filter((state) => state === "failed").length}
                <Unit>{t("header.failed")}</Unit>
              </span>
            </span>
          }
          note={
            <a href={href("build")} className="text-muted-foreground no-underline hover:underline">
              {buildState === "working"
                ? t("home.buildRunning")
                : buildState === "waiting"
                  ? t("home.buildWaiting")
                  : t("home.buildStopped")}
            </a>
          }
        />
      </section>

      <div className="mt-4 grid grid-cols-[minmax(0,1.55fr)_minmax(0,1fr)] items-start gap-4">
        <Card>
          <CardHeader>
            <CardTitle>
              <a href={href("review")} className="no-underline hover:text-primary">
                {t("home.pending")}
              </a>
            </CardTitle>
            <CardAction>{`${items.length} ${t("review.items")}`}</CardAction>
          </CardHeader>
          {review.error ? (
            <div className="p-4">
              <Failure error={review.error} />
            </div>
          ) : items.length === 0 ? (
            <p className="m-0 px-[18px] py-4 text-muted-foreground">{t("home.noPending")}</p>
          ) : (
            <div>
              {pendingByTable(review.data?.groups ?? []).map(({ table, items: pending }) => (
                <section key={table ?? ""} aria-label={table ?? t("review.domainWide")}>
                  <h3 className="m-0 flex items-baseline gap-2 border-t border-border bg-well px-[18px] py-1.5 text-xs font-medium text-muted-foreground">
                    <span className={cn(table ? "font-mono text-ink-2" : "text-ink-2")}>
                      {table ?? t("review.domainWide")}
                    </span>
                    <span className="font-mono text-faint">{pending.length}</span>
                  </h3>
                  <ul className="m-0 list-none p-0">
                    {pending.map((item) => (
                      <PendingRow key={itemKey(item)} item={item} table={table} />
                    ))}
                  </ul>
                </section>
              ))}
            </div>
          )}
        </Card>
        <div className="flex flex-col gap-4">
          <Card>
            <CardHeader>
              <CardTitle>{t("home.tables")}</CardTitle>
              <CardAction>{t("home.tablesAside")}</CardAction>
            </CardHeader>
            {allTables(catalog.data.level).map((table) => (
              <TableCounts key={table.canonical} table={table} />
            ))}
          </Card>
          <Card>
            <CardHeader>
              <CardTitle>{t("home.sources")}</CardTitle>
            </CardHeader>
            {sources.error ? (
              <div className="p-4">
                <Failure error={sources.error} />
              </div>
            ) : (
              (sources.data?.sources ?? []).map((source) => {
                const option = (name: string) => {
                  const value = source.options[name];
                  return typeof value === "string" || typeof value === "number"
                    ? String(value)
                    : undefined;
                };
                const host = option("host");
                const port = option("port");
                const database = option("database");
                const user = option("user");
                return (
                  <div
                    key={source.name}
                    className="grid grid-cols-[auto_1fr_auto] items-baseline gap-x-3.5 gap-y-0.5 border-t border-line-soft px-[18px] py-3 first:border-t-0"
                  >
                    <span className="font-semibold">{source.name}</span>
                    <span className="text-xs text-muted-foreground">
                      {SOURCE_TYPES[source.connector] ?? source.connector}
                    </span>
                    <span className="text-xs text-muted-foreground">
                      {user ? t("home.user", { name: user }) : ""}
                    </span>
                    <span className="col-span-2 col-start-2 font-mono text-xs break-all text-muted-foreground">
                      {host}
                      {port && `:${port}`}
                      {database && `/${database}`}
                    </span>
                  </div>
                );
              })
            )}
          </Card>
        </div>
      </div>
    </>
  );
}
