import { type ReactNode, useState } from "react";
import { ProposalLink, StateMark } from "@/components/knowledge";
import { Failure, Loading, PageHead } from "@/components/page";
import { Card, CardAction, CardHeader, CardTitle } from "@/components/ui/card";
import { Glyph } from "@/components/ui/glyph";
import { Input } from "@/components/ui/input";
import type { AtAddress, Counts, ElementKnowledge, TableLevel, TableUnit } from "@/lib/api";
import {
  addressOf,
  correspondenceEnds,
  type Domain,
  domainOf,
  elementName,
  isOpen,
  isRecord,
  relationshipEnds,
  selectedValue,
  tableOfField,
  urnParts,
} from "@/lib/catalog";
import { predicateTitle, t, valueName } from "@/lib/i18n";
import { useCatalog } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, valueText } from "@/lib/utils";

const TREE_ITEM =
  "relative flex items-center gap-2 rounded-[5px] px-3 py-1.5 text-muted-foreground no-underline hover:bg-white/[0.025] hover:text-foreground aria-[current=true]:bg-raised aria-[current=true]:text-foreground aria-[current=true]:before:absolute aria-[current=true]:before:inset-y-1.5 aria-[current=true]:before:left-0 aria-[current=true]:before:w-0.5 aria-[current=true]:before:rounded-sm aria-[current=true]:before:bg-primary aria-[current=true]:before:content-['']";

// Predicates that only record that an element is there and where it lives; a reader learns nothing
// from them, so they go to the folded records.
const BOOKKEEPING = new Set(["existence", "physical-catalog-reference"]);

// ---- values in words --------------------------------------------------------------------------

function Mono({ children }: { children: ReactNode }) {
  return <span className="font-mono text-[0.92em] text-bright">{children}</span>;
}

function Named({ kind, value }: { kind: string; value: string }) {
  return <>{valueName(kind, value) ?? value}</>;
}

/** A selected value in the form its predicate gives it; anything else as recorded. */
function Readable({ predicate, value }: { predicate: string; value: unknown }) {
  const base = predicate.startsWith("uniqueness:") ? "uniqueness" : predicate;
  switch (base) {
    case "row-concept":
    case "represented-concept":
    case "base-dataset":
    case "reference-time-field":
      return typeof value === "string" ? <Mono>{elementName(value)}</Mono> : <Raw value={value} />;
    case "row-kind":
    case "value-kind":
    case "uniqueness":
    case "set-relationship":
      return typeof value === "string" ? (
        <Named kind={base} value={value} />
      ) : (
        <Raw value={value} />
      );
    case "key":
      if (isRecord(value) && Array.isArray(value.fields)) {
        return <Mono>{value.fields.map((field) => elementName(String(field))).join(", ")}</Mono>;
      }
      return <Raw value={value} />;
    case "time-meaning":
      if (isRecord(value) && typeof value.meaning === "string") {
        return (
          <>
            {value.meaning}
            {typeof value.timeZone === "string" && (
              <span className="text-muted-foreground">
                {" "}
                ({t("catalog.timeZone", { zone: value.timeZone })})
              </span>
            )}
          </>
        );
      }
      return <Raw value={value} />;
    case "aggregation-rule":
      if (isRecord(value) && typeof value.function === "string") {
        return (
          <Mono>
            {value.function}({valueText(value.expression)})
          </Mono>
        );
      }
      return <Raw value={value} />;
    case "filter":
      return typeof value === "string" ? <Mono>{value}</Mono> : <Raw value={value} />;
    default:
      return <Raw value={value} />;
  }
}

function Raw({ value }: { value: unknown }) {
  const text = valueText(value);
  return text.includes("\n") ? (
    <span className="block font-mono text-xs whitespace-pre-wrap text-ink-2">{text}</span>
  ) : (
    <span>{text}</span>
  );
}

/**
 * What the catalog says at one address: the value with its state glyph, or, while unsettled, the
 * state and the way to the proposal.
 */
function Said({ address, render }: { address: AtAddress; render?: (value: unknown) => ReactNode }) {
  const knowledge = address.knowledge;
  switch (knowledge.status) {
    case "selected":
      return (
        <>
          {render ? (
            render(knowledge.fact.revision.value)
          ) : (
            <Readable predicate={address.predicate} value={knowledge.fact.revision.value} />
          )}
          <StateMark address={address} />
        </>
      );
    case "awaiting-judgement":
      return (
        <span className="text-[13px]">
          <span className="whitespace-nowrap text-awaiting">
            <Glyph state="review" className="mr-1.5 inline size-2.5 align-[-1px]" />
            {t("state.review")}
          </span>{" "}
          <span className="whitespace-nowrap">
            <ProposalLink address={address} />
          </span>
        </span>
      );
    case "conflict":
      return (
        <span className="text-[13px]">
          <span className="text-conflict">{t("state.conflict")}</span>
          <StateMark address={address} />{" "}
          <span className="whitespace-nowrap">
            <ProposalLink address={address} />
          </span>
        </span>
      );
    case "missing-knowledge":
      return (
        <span className="text-[13px] text-faint">
          {t("catalog.unknown")}
          <StateMark address={address} />
        </span>
      );
    default: {
      const unreachable: never = knowledge;
      return unreachable;
    }
  }
}

/** A predicate of an element: what is said, or a quiet unknown when nothing is. */
function Slot({ element, predicate }: { element: ElementKnowledge; predicate: string }) {
  const address = addressOf(element, predicate);
  if (address) return <Said address={address} />;
  return (
    <span className="inline-flex items-center gap-1.5 text-[13px] text-faint">
      <Glyph state="missing" className="size-2.5" />
      {t("catalog.unknown")}
    </span>
  );
}

function CountMarks({ counts }: { counts: Counts }) {
  return (
    <span
      className="flex items-center gap-3.5 font-mono text-xs"
      title={t("catalog.counts", {
        confirmed: counts.confirmed,
        awaiting: counts.awaitingReview,
        missing: counts.missingCorePredicates,
      })}
    >
      <span className="flex items-center gap-1.5 text-ink-2">
        <Glyph state="machine" className="size-2.5" />
        {counts.confirmed}
      </span>
      <span
        className={cn(
          "flex items-center gap-1.5",
          counts.awaitingReview > 0 ? "text-awaiting" : "text-faint",
        )}
      >
        <Glyph state="review" className="size-2.5" />
        {counts.awaitingReview}
      </span>
      <span className="flex items-center gap-1.5 text-muted-foreground">
        <Glyph state="missing" className="size-2.5" />
        {counts.missingCorePredicates}
      </span>
    </span>
  );
}

function Section({
  title,
  aside,
  children,
}: {
  title: string;
  aside?: ReactNode;
  children: ReactNode;
}) {
  return (
    <Card className="mb-4 gap-0 pb-0">
      <CardHeader className="border-b border-line-soft pb-3">
        <CardTitle>{title}</CardTitle>
        {aside && <CardAction>{aside}</CardAction>}
      </CardHeader>
      {children}
    </Card>
  );
}

/** A label and what is said, as one line of a definition list. */
function Line({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="grid grid-cols-[10rem_minmax(0,1fr)] gap-4 border-t border-line-soft px-[18px] py-2.5 first:border-t-0">
      <dt className="text-[13px] text-muted-foreground">{label}</dt>
      <dd className="m-0 text-sm text-prose">{children}</dd>
    </div>
  );
}

// ---- a table ----------------------------------------------------------------------------------

/**
 * The table's head: its name, then what one row represents in words (the business term for the
 * row's concept if there is one, and the concept's meaning), then the row's kind and grain, and
 * which rows are included. The concept's identifier is only a small tag: on its own it says little.
 */
function RowHead({ table, unit, domain }: { table: TableLevel; unit: TableUnit; domain: Domain }) {
  const dataset = unit.dataset;
  const conceptAddress = addressOf(dataset, "row-concept");
  const concept = selectedValue(conceptAddress);
  const conceptElement = typeof concept === "string" ? domain.concepts.get(concept) : undefined;
  const conceptMeaning = conceptElement && addressOf(conceptElement, "meaning");
  const conceptTerms = typeof concept === "string" ? (domain.terms.get(concept) ?? []) : [];
  return (
    <header className="mb-5 rounded-md border border-border bg-card">
      <div className="flex items-baseline gap-3 px-6 pt-5 pb-4">
        <h2 className="m-0 text-[26px] leading-[1.3] font-semibold tracking-[-0.01em] text-bright">
          {table.table}
        </h2>
        <span className="font-mono text-[13px] text-muted-foreground">{table.canonical}</span>
        <span className="ml-auto self-center">
          <CountMarks counts={table.counts} />
        </span>
      </div>
      <div className="border-t border-line-soft px-6 py-4">
        <div className="mb-1.5 flex items-center gap-2 text-xs text-muted-foreground">
          {t("catalog.rowRepresents")}
          {typeof concept === "string" && (
            <span className="rounded border border-border px-1.5 font-mono text-[12px] text-ink-2">
              {elementName(concept)}
              {conceptAddress && <StateMark address={conceptAddress} />}
            </span>
          )}
        </div>
        {typeof concept !== "string" ? (
          <div className="text-[15px] text-prose">
            {conceptAddress ? <Said address={conceptAddress} /> : t("catalog.notConfirmed")}
          </div>
        ) : (
          <p className="prose-jp m-0 text-[16px] text-foreground">
            {conceptTerms.length > 0 && (
              <strong className="mr-2 font-semibold text-bright">{conceptTerms.join("、")}</strong>
            )}
            {conceptMeaning ? (
              <Said address={conceptMeaning} />
            ) : (
              <span className="text-muted-foreground">{t("catalog.conceptMeaningUnknown")}</span>
            )}
          </p>
        )}
      </div>
      <dl className="m-0 grid grid-cols-2 border-t border-line-soft">
        {["row-kind", "row-grain"].map((predicate) => (
          <div key={predicate} className="border-l border-line-soft px-6 py-3.5 first:border-l-0">
            <dt className="mb-1 text-xs text-muted-foreground">{predicateTitle(predicate)}</dt>
            <dd className="m-0 text-sm leading-[1.75] text-prose">
              <Slot element={dataset} predicate={predicate} />
            </dd>
          </div>
        ))}
      </dl>
      <div className="border-t border-line-soft px-6 py-3.5">
        <div className="mb-1 text-xs text-muted-foreground">{predicateTitle("row-inclusion")}</div>
        <div className="prose-jp">
          <Slot element={dataset} predicate="row-inclusion" />
        </div>
      </div>
    </header>
  );
}

function Identification({ unit }: { unit: TableUnit }) {
  const dataset = unit.dataset;
  const uniqueness = dataset.predicates.addresses.filter((address) =>
    address.predicate.startsWith("uniqueness:"),
  );
  return (
    <Section title={t("catalog.identify")}>
      <dl className="m-0">
        <Line label={predicateTitle("key")}>
          <Slot element={dataset} predicate="key" />
        </Line>
        {uniqueness.length > 0 && (
          <Line label={predicateTitle("uniqueness")}>
            <ul className="m-0 list-none space-y-0.5 p-0">
              {uniqueness.map((address) => (
                <li key={address.factAddress}>
                  <Mono>
                    {address.predicate
                      .slice("uniqueness:".length)
                      .split(",")
                      .map(elementName)
                      .join(", ")}
                  </Mono>{" "}
                  <Said address={address} />
                </li>
              ))}
            </ul>
          </Line>
        )}
      </dl>
    </Section>
  );
}

const COLUMN_DETAILS = ["represented-concept", "null-meaning", "time-meaning"];

function Column({ field }: { field: ElementKnowledge }) {
  const name =
    field.physicalCatalogReference?.split(".").pop() ?? elementName(field.element.element);
  const details = COLUMN_DETAILS.flatMap((predicate) => {
    const address = addressOf(field, predicate);
    return address ? [address] : [];
  });
  const meaning = addressOf(field, "meaning");
  const unit = addressOf(field, "unit");
  return (
    <li className="grid grid-cols-[12rem_minmax(0,1fr)] gap-x-6 border-t border-line-soft px-[18px] py-3 first:border-t-0">
      <div className="pt-0.5 text-[13px] leading-[1.8] text-ink-2">
        <div className="font-mono break-all text-bright">{name}</div>
        <Slot element={field} predicate="value-kind" />
        {unit && (
          <span className="whitespace-nowrap">
            <span className="text-faint">{" / "}</span>
            <Said address={unit} />
          </span>
        )}
      </div>
      <div className="min-w-0">
        <div className="text-[14.5px] leading-[1.8] text-prose">
          {meaning ? <Said address={meaning} /> : <Slot element={field} predicate="meaning" />}
        </div>
        {details.length > 0 && (
          <dl className="mt-1 mb-0 space-y-0.5">
            {details.map((address) => (
              <div key={address.factAddress} className="flex gap-2 text-[13px] leading-[1.7]">
                <dt className="shrink-0 text-muted-foreground">
                  {predicateTitle(address.predicate)}
                </dt>
                <dd className="m-0 min-w-0 text-ink-2">
                  <Said address={address} />
                </dd>
              </div>
            ))}
          </dl>
        )}
      </div>
    </li>
  );
}

function Columns({ unit }: { unit: TableUnit }) {
  if (unit.fields.length === 0) return null;
  return (
    <Section title={t("catalog.columnsLead")}>
      <div className="grid grid-cols-[12rem_minmax(0,1fr)] gap-x-6 border-b border-line-soft bg-white/[0.012] px-[18px] py-1.5 text-xs text-muted-foreground">
        <span>{t("catalog.columnHead")}</span>
        <span>{predicateTitle("meaning")}</span>
      </div>
      <ul className="m-0 list-none p-0">
        {unit.fields.map((field) => (
          <Column key={field.element.element} field={field} />
        ))}
      </ul>
    </Section>
  );
}

function TableLink({ canonical, domain }: { canonical: string; domain: Domain }) {
  return domain.tables.some((table) => table.canonical === canonical) ? (
    <a
      href={href("catalog", { table: canonical })}
      className="font-mono text-[0.92em] text-primary no-underline hover:underline"
    >
      {canonical}
    </a>
  ) : (
    <Mono>{canonical}</Mono>
  );
}

function Correspondence({
  element,
  table,
  domain,
}: {
  element: ElementKnowledge;
  table: TableLevel;
  domain: Domain;
}) {
  const ends = correspondenceEnds(element.element.element);
  const definition = addressOf(element, "business-definition");
  // An end's columns are of one table; several are shown together, as `orders.(id, region)`.
  const end = (fields: string[]) => {
    const owner = tableOfField(fields[0] ?? "");
    const names = fields.map(elementName).join(", ");
    const columns = fields.length > 1 ? `(${names})` : names;
    return owner === table.canonical ? (
      <Mono>{columns}</Mono>
    ) : (
      <span>
        <TableLink canonical={owner} domain={domain} />
        <span className="font-mono text-[0.92em] text-bright">.{columns}</span>
      </span>
    );
  };
  return (
    <li className="border-t border-line-soft px-[18px] py-3.5 first:border-t-0">
      <div className="flex flex-wrap items-baseline gap-x-2.5 text-sm">
        {ends ? (
          <>
            {end(ends.from)}
            <span className="text-muted-foreground">⇔</span>
            {end(ends.to)}
          </>
        ) : (
          <Mono>{urnParts(element.element.element).name}</Mono>
        )}
      </div>
      <dl className="mt-1.5 mb-0 space-y-0.5">
        <div className="flex gap-2 text-[13px] leading-[1.7]">
          <dt className="shrink-0 text-muted-foreground">{predicateTitle("set-relationship")}</dt>
          <dd className="m-0 text-ink-2">
            <Slot element={element} predicate="set-relationship" />
          </dd>
        </div>
        {definition && (
          <div className="flex gap-2 text-[13px] leading-[1.7]">
            <dt className="shrink-0 text-muted-foreground">
              {predicateTitle("business-definition")}
            </dt>
            <dd className="m-0 text-ink-2">
              <Said address={definition} />
            </dd>
          </div>
        )}
      </dl>
    </li>
  );
}

function Multiplicity({ element }: { element: ElementKnowledge }) {
  const ends = relationshipEnds(element.element.element);
  const address = addressOf(element, "multiplicity");
  if (!ends || !address) return null;
  const from = elementName(ends.from);
  const to = elementName(ends.to);
  return (
    <Said
      address={address}
      render={(value) => {
        if (!isRecord(value) || typeof value.from !== "string" || typeof value.to !== "string") {
          return <Raw value={value} />;
        }
        const bound = (text: string) => valueName("bound", text) ?? text;
        return (
          <>
            <span className="block">
              {t("catalog.multiplicity", { a: from, b: to, n: bound(value.to) })}
            </span>
            {t("catalog.multiplicity", { a: to, b: from, n: bound(value.from) })}
          </>
        );
      }}
    />
  );
}

function Relations({
  table,
  unit,
  domain,
}: {
  table: TableLevel;
  unit: TableUnit;
  domain: Domain;
}) {
  const concept = selectedValue(addressOf(unit.dataset, "row-concept"));
  const links = domain.relationships.filter((relationship) => {
    const ends = relationshipEnds(relationship.element.element);
    return ends !== null && (ends.from === concept || ends.to === concept);
  });
  return (
    <Section title={t("catalog.relations")}>
      {unit.correspondences.length === 0 ? (
        <p className="m-0 px-[18px] py-3 text-[13px] text-muted-foreground">
          {t("catalog.relationsNone")}
        </p>
      ) : (
        <ul className="m-0 list-none p-0">
          {unit.correspondences.map((element) => (
            <Correspondence
              key={element.element.element}
              element={element}
              table={table}
              domain={domain}
            />
          ))}
        </ul>
      )}
      {links.length > 0 && (
        <div className="border-t border-line-soft bg-white/[0.012] px-[18px] py-3">
          <div className="mb-1 text-xs text-muted-foreground">{t("catalog.conceptLinks")}</div>
          <ul className="m-0 list-none space-y-2 p-0 text-[13px] leading-[1.7] text-ink-2">
            {links.map((element) => (
              <li key={element.element.element}>
                <Multiplicity element={element} />
              </li>
            ))}
          </ul>
        </div>
      )}
    </Section>
  );
}

const MEASURE_LINES = ["aggregation-rule", "filter", "reference-time-field"];

function Measures({ unit, domain }: { unit: TableUnit; domain: Domain }) {
  if (unit.measures.length === 0) return null;
  return (
    <Section title={t("catalog.measuresLead")}>
      <ul className="m-0 list-none p-0">
        {unit.measures.map((measure) => {
          const urn = measure.element.element;
          const meaning = addressOf(measure, "meaning");
          const names = domain.terms.get(urn) ?? [];
          return (
            <li key={urn} className="border-t border-line-soft px-[18px] py-3.5 first:border-t-0">
              <div className="flex items-baseline gap-3">
                <span className="text-[15px] font-semibold text-bright">
                  {names[0] ?? elementName(urn)}
                </span>
                {names.length > 0 && (
                  <span className="font-mono text-xs text-muted-foreground">
                    {elementName(urn)}
                  </span>
                )}
              </div>
              {meaning && (
                <p className="prose-jp mt-1 mb-0 text-[14.5px]">
                  <Said address={meaning} />
                </p>
              )}
              <dl className="mt-2 mb-0 grid grid-cols-[max-content_minmax(0,1fr)] gap-x-4 gap-y-0.5 text-[13px] leading-[1.7]">
                {MEASURE_LINES.map((predicate) => (
                  <div key={predicate} className="contents">
                    <dt className="text-muted-foreground">{predicateTitle(predicate)}</dt>
                    <dd className="m-0 text-ink-2">
                      <Slot element={measure} predicate={predicate} />
                    </dd>
                  </div>
                ))}
              </dl>
            </li>
          );
        })}
      </ul>
    </Section>
  );
}

/** The unsettled and the unknown of a table unit, by element. */
function Open({ table, unit }: { table: TableLevel; unit: TableUnit }) {
  const elements = [unit.dataset, ...unit.fields, ...unit.measures, ...unit.correspondences];
  const label = (element: ElementKnowledge) =>
    element === unit.dataset ? (
      <span className="text-ink-2">{t("catalog.thisTable")}</span>
    ) : (
      <Mono>
        {element.element.kind === "IDENTIFIER_CORRESPONDENCE"
          ? urnParts(element.element.element)
              .name.split(",")
              .map((end) => end.split(".").slice(-2).join("."))
              .join(" ⇔ ")
          : elementName(element.element.element)}
      </Mono>
    );
  const open = elements.flatMap((element) =>
    element.predicates.addresses.filter(isOpen).map((address) => ({ element, address })),
  );
  const missing = elements.filter((element) => element.predicates.missing.length > 0);
  const nothing = open.length === 0 && missing.length === 0;
  return (
    <Section
      title={t("catalog.open")}
      aside={
        nothing ? undefined : (
          <span className="flex items-center gap-4 text-xs">
            <span className="flex items-center gap-1.5 text-awaiting">
              <Glyph state="review" className="size-2.5" />
              {t("catalog.openAwaiting", { n: table.counts.awaitingReview })}
            </span>
            <span className="flex items-center gap-1.5 text-muted-foreground">
              <Glyph state="missing" className="size-2.5" />
              {t("catalog.openMissing", { n: table.counts.missingCorePredicates })}
            </span>
          </span>
        )
      }
    >
      {nothing ? (
        <p className="m-0 px-[18px] py-3 text-[13px] text-muted-foreground">
          {t("catalog.openNone")}
        </p>
      ) : (
        <div>
          <ul className="m-0 list-none p-0">
            {open.map(({ element, address }) => (
              <li
                key={address.factAddress}
                className="flex items-baseline gap-2 border-t border-line-soft px-[18px] py-2 text-[13px] first:border-t-0"
              >
                <Glyph
                  state={address.knowledge.status === "conflict" ? "conflict" : "review"}
                  className="size-2.5 self-center"
                />
                <span className="shrink-0 text-foreground">
                  {predicateTitle(address.predicate)}
                </span>
                <span className="min-w-0 truncate">{label(element)}</span>
                <span className="ml-auto shrink-0">
                  <ProposalLink address={address} />
                </span>
              </li>
            ))}
          </ul>
          <ul className="m-0 list-none border-t border-line-soft p-0">
            {missing.map((element) => (
              <li
                key={element.element.element}
                className="flex items-baseline gap-2 border-t border-line-soft px-[18px] py-2 text-[13px] first:border-t-0"
              >
                <Glyph state="missing" className="size-2.5 self-center" />
                <span className="w-56 min-w-0 shrink-0 truncate">{label(element)}</span>
                <span className="text-muted-foreground">
                  {element.predicates.missing
                    .map((item) => predicateTitle(item.predicate))
                    .join(t("catalog.separator"))}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </Section>
  );
}

/** What carries no meaning for a reader, folded: where the table lives and what it is called. */
function Records({ unit }: { unit: TableUnit }) {
  const elements = [unit.dataset, ...unit.fields, ...unit.measures, ...unit.correspondences];
  return (
    <details className="mb-4 rounded-md border border-border bg-card text-[13px]">
      <summary className="cursor-pointer px-[18px] py-2.5 text-muted-foreground hover:text-foreground">
        {t("catalog.records")}
      </summary>
      <table className="w-full border-t border-line-soft">
        <thead>
          <tr className="text-left text-xs text-muted-foreground">
            <th className="px-[18px] py-1.5 font-normal">{t("catalog.element")}</th>
            {[...BOOKKEEPING].map((predicate) => (
              <th key={predicate} className="px-3 py-1.5 font-normal">
                {predicateTitle(predicate)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {elements.map((element) => (
            <tr key={element.element.element} className="border-t border-line-soft align-top">
              <td className="px-[18px] py-1.5 font-mono text-xs break-all text-ink-2">
                {element.element.element}
              </td>
              {[...BOOKKEEPING].map((predicate) => {
                const address = addressOf(element, predicate);
                return (
                  <td
                    key={predicate}
                    className={cn(
                      "px-3 py-1.5 text-ink-2",
                      predicate === "existence" && "whitespace-nowrap",
                    )}
                  >
                    {address ? <Said address={address} /> : <span className="text-faint">-</span>}
                  </td>
                );
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </details>
  );
}

function TableDetail({ table, domain }: { table: TableLevel; domain: Domain }) {
  const unit = table.unit;
  if (!unit) return null;
  return (
    <>
      <RowHead table={table} unit={unit} domain={domain} />
      <Identification unit={unit} />
      <Columns unit={unit} />
      <Relations table={table} unit={unit} domain={domain} />
      <Measures unit={unit} domain={domain} />
      <Open table={table} unit={unit} />
      <Records unit={unit} />
    </>
  );
}

// ---- the overview -----------------------------------------------------------------------------

function TableSummary({ table, domain }: { table: TableLevel; domain: Domain }) {
  const dataset = table.unit?.dataset;
  const concept = dataset && selectedValue(addressOf(dataset, "row-concept"));
  const conceptElement = typeof concept === "string" ? domain.concepts.get(concept) : undefined;
  const meaning = conceptElement && selectedValue(addressOf(conceptElement, "meaning"));
  const kind = dataset && selectedValue(addressOf(dataset, "row-kind"));
  return (
    <li className="border-t border-line-soft first:border-t-0">
      <a
        href={href("catalog", { table: table.canonical })}
        className="grid grid-cols-[13rem_minmax(0,1fr)_auto] items-baseline gap-5 px-[18px] py-3 text-foreground no-underline hover:bg-white/[0.022]"
      >
        <span className="font-mono text-[13px] text-ink-2">{table.canonical}</span>
        <span className="min-w-0">
          {typeof concept === "string" ? (
            <span className="font-medium text-bright">{elementName(concept)}</span>
          ) : (
            <span className="text-muted-foreground">{t("catalog.notConfirmed")}</span>
          )}
          {typeof kind === "string" && (
            <span className="text-[13px] text-muted-foreground">
              {"  "}({valueName("row-kind", kind) ?? kind})
            </span>
          )}
          {typeof meaning === "string" && (
            <span className="mt-0.5 block truncate text-[13px] text-muted-foreground">
              {meaning}
            </span>
          )}
        </span>
        <CountMarks counts={table.counts} />
      </a>
    </li>
  );
}

function Overview({ domain, domainWide }: { domain: Domain; domainWide: ElementKnowledge[] }) {
  const terms = domainWide.filter((element) => element.element.kind === "BUSINESS_TERM");
  return (
    <>
      <Section title={t("home.tables")} aside={<CountLegend />}>
        <div className="grid grid-cols-[13rem_minmax(0,1fr)_auto] gap-5 border-b border-line-soft px-[18px] py-2 text-xs text-muted-foreground">
          <span>{t("catalog.tableHead")}</span>
          <span>{t("catalog.rowHead")}</span>
          <span aria-hidden="true" />
        </div>
        <ul className="m-0 list-none p-0">
          {domain.tables.map((table) => (
            <TableSummary key={table.canonical} table={table} domain={domain} />
          ))}
        </ul>
      </Section>
      {domain.concepts.size > 0 && (
        <Section title={t("catalog.concepts")}>
          <dl className="m-0">
            {[...domain.concepts.values()].map((concept) => (
              <Line key={concept.element.element} label={elementName(concept.element.element)}>
                <Slot element={concept} predicate="meaning" />
              </Line>
            ))}
          </dl>
          {domain.relationships.length > 0 && (
            <div className="border-t border-line-soft bg-white/[0.012] px-[18px] py-3">
              <div className="mb-1 text-xs text-muted-foreground">{t("catalog.conceptLinks")}</div>
              <ul className="m-0 grid list-none grid-cols-2 gap-x-6 gap-y-2 p-0 text-[13px] leading-[1.7] text-ink-2">
                {domain.relationships.map((element) => (
                  <li key={element.element.element}>
                    <Multiplicity element={element} />
                  </li>
                ))}
              </ul>
            </div>
          )}
        </Section>
      )}
      {terms.length > 0 && (
        <Section title={t("catalog.terms")}>
          <dl className="m-0">
            {terms.map((term) => {
              const written = addressOf(term, "written-form");
              return (
                <Line
                  key={term.element.element}
                  label={
                    typeof selectedValue(written) === "string"
                      ? String(selectedValue(written))
                      : elementName(term.element.element)
                  }
                >
                  <Slot element={term} predicate="referenced-element" />
                </Line>
              );
            })}
          </dl>
        </Section>
      )}
    </>
  );
}

function CountLegend() {
  return (
    <span className="flex items-center gap-3.5 text-xs text-muted-foreground">
      <span className="flex items-center gap-1.5">
        <Glyph state="machine" className="size-2.5" />
        {t("home.confirmed")}
      </span>
      <span className="flex items-center gap-1.5">
        <Glyph state="review" className="size-2.5" />
        {t("state.review")}
      </span>
      <span className="flex items-center gap-1.5">
        <Glyph state="missing" className="size-2.5" />
        {t("state.missing")}
      </span>
    </span>
  );
}

export function CatalogView({ params }: { params: Record<string, string> }) {
  const catalog = useCatalog();
  const [filter, setFilter] = useState("");
  if (catalog.error) return <Failure error={catalog.error} />;
  if (!catalog.data) return <Loading />;
  const root = catalog.data.level;
  const domain = domainOf(root);
  const selected = domain.tables.find((table) => table.canonical === params.table) ?? null;
  const matches = (table: TableLevel) => {
    const text = [
      table.canonical,
      ...(table.unit?.fields.map((field) => field.physicalCatalogReference ?? "") ?? []),
    ]
      .join(" ")
      .toLowerCase();
    return text.includes(filter.toLowerCase());
  };

  return (
    <>
      <PageHead
        title={t("nav.catalog")}
        lead={t("catalog.lead")}
        aside={
          <span className="font-mono text-xs text-muted-foreground">
            snapshot {catalog.data.catalogSnapshot.split(":").at(-1)}
          </span>
        }
      />
      <div className="grid grid-cols-[232px_minmax(0,1fr)] items-start gap-6">
        <nav
          aria-label={t("nav.catalog")}
          className="sticky top-0 rounded-md border border-border bg-card p-1.5"
        >
          <Input
            value={filter}
            onChange={(event) => setFilter(event.target.value)}
            placeholder={t("catalog.filter")}
            aria-label={t("catalog.filter")}
            className="mb-1.5 h-8 text-[13px]"
          />
          <a href={href("catalog")} aria-current={selected === null} className={TREE_ITEM}>
            {t("catalog.overview")}
          </a>
          {root.dataSources.map((source) => (
            <div key={source.registration}>
              <div className="px-3 pt-3 pb-0.5 text-[13px] font-semibold">
                {source.registration}
              </div>
              {source.namespaces.map((namespace) => {
                const shown = namespace.tables.filter(matches);
                if (shown.length === 0) return null;
                return (
                  <div key={namespace.namespace}>
                    <div className="py-0.5 pl-3 font-mono text-xs text-muted-foreground">
                      {namespace.namespace}
                    </div>
                    {shown.map((table) => (
                      <a
                        key={table.canonical}
                        href={href("catalog", { table: table.canonical })}
                        aria-current={selected?.canonical === table.canonical}
                        className={cn(TREE_ITEM, "pl-5 font-mono text-[13px]")}
                      >
                        <span className="truncate">{table.table}</span>
                        {table.counts.awaitingReview > 0 && (
                          <span className="ml-auto flex items-center gap-1.5 font-mono text-xs text-awaiting">
                            <Glyph state="review" />
                            {table.counts.awaitingReview}
                          </span>
                        )}
                      </a>
                    ))}
                  </div>
                );
              })}
            </div>
          ))}
        </nav>
        <div className="min-w-0">
          {selected ? (
            <TableDetail key={selected.canonical} table={selected} domain={domain} />
          ) : (
            <Overview domain={domain} domainWide={root.domainWide} />
          )}
        </div>
      </div>
    </>
  );
}
