// Reading the Semantic Catalog for people: finding a predicate of an element, naming elements by
// their URNs, and the domain-wide elements a table page refers to.

import type { AtAddress, ElementKnowledge, RootLevel, TableLevel } from "./api";

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/** The kind and the name of an element URN, such as `field` and `shop.public.orders.id`. */
export function urnParts(urn: string): { kind: string; name: string } {
  const parts = urn.split(":");
  if (parts[0] !== "urn" || parts.length < 6) return { kind: "", name: urn };
  return { kind: parts[4] ?? "", name: parts.slice(5).join(":") };
}

/** The name a reader knows an element by: a column's own name, a table's canonical name. */
export function elementName(urn: string): string {
  const { kind, name } = urnParts(urn);
  return kind === "field" ? (name.split(".").pop() ?? name) : name;
}

/** The table a field URN belongs to, such as `shop.public.orders`. */
export function tableOfField(urn: string): string {
  return urnParts(urn).name.split(".").slice(0, -1).join(".");
}

/** The predicate of an element, if the catalog holds any knowledge at its address. */
export function addressOf(element: ElementKnowledge, predicate: string): AtAddress | undefined {
  return element.predicates.addresses.find((address) => address.predicate === predicate);
}

/** The selected value at an address; undefined unless one is selected. */
export function selectedValue(address: AtAddress | undefined): unknown {
  return address?.knowledge.status === "selected"
    ? address.knowledge.fact.revision.value
    : undefined;
}

/** Whether no one has proposed anything yet for a core predicate of an element. */
export function isMissing(element: ElementKnowledge, predicate: string): boolean {
  return element.predicates.missing.some((missing) => missing.predicate === predicate);
}

/** Whether an address holds knowledge that is not settled: awaiting judgement or in conflict. */
export function isOpen(address: AtAddress): boolean {
  return (
    address.knowledge.status === "awaiting-judgement" || address.knowledge.status === "conflict"
  );
}

/** The domain-wide elements the table pages refer to, looked up by URN. */
export type Domain = {
  tables: TableLevel[];
  concepts: Map<string, ElementKnowledge>;
  /** The written forms of the business terms that refer to each element. */
  terms: Map<string, string[]>;
  relationships: ElementKnowledge[];
};

export function domainOf(root: RootLevel): Domain {
  const tables = root.dataSources.flatMap((source) =>
    source.namespaces.flatMap((namespace) => namespace.tables),
  );
  const concepts = new Map<string, ElementKnowledge>();
  const terms = new Map<string, string[]>();
  const relationships: ElementKnowledge[] = [];
  for (const element of root.domainWide) {
    switch (element.element.kind) {
      case "CONCEPT":
        concepts.set(element.element.element, element);
        break;
      case "CONCEPT_RELATIONSHIP":
        relationships.push(element);
        break;
      case "BUSINESS_TERM": {
        const referenced = selectedValue(addressOf(element, "referenced-element"));
        const written = selectedValue(addressOf(element, "written-form"));
        if (typeof referenced === "string" && typeof written === "string") {
          terms.set(referenced, [...(terms.get(referenced) ?? []), written]);
        }
        break;
      }
      default:
        break;
    }
  }
  return { tables, concepts, terms, relationships };
}

/**
 * The two ends of a correspondence URN, `from` first, each as the URNs of its fields: an end of
 * several columns joins their identifiers with `+`.
 */
export function correspondenceEnds(urn: string): { from: string[]; to: string[] } | null {
  const { kind, name } = urnParts(urn);
  const [from, to] = name.split(",");
  if (!from || !to) return null;
  const prefix = urn.slice(0, urn.length - `${kind}:${name}`.length);
  const fields = (end: string) => end.split("+").map((field) => `${prefix}field:${field}`);
  return { from: fields(from), to: fields(to) };
}

/** The two concepts of a concept relationship URN, `from` first, as concept URNs. */
export function relationshipEnds(urn: string): { from: string; to: string } | null {
  const { kind, name } = urnParts(urn);
  const [from, to] = name.split(",");
  if (!from || !to) return null;
  const prefix = urn.slice(0, urn.length - `${kind}:${name}`.length);
  return { from: `${prefix}concept:${from}`, to: `${prefix}concept:${to}` };
}
