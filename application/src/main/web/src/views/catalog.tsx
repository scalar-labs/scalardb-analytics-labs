import { ChevronRight } from "lucide-react";
import { Fragment, useState } from "react";
import { Evidence, KnowledgeValue, StateBadge, useToggle } from "@/components/knowledge";
import { Failure, Loading, PageHead } from "@/components/page";
import { Card, CardTitle } from "@/components/ui/card";
import { Table, Td, Th } from "@/components/ui/table";
import { Input } from "@/components/ui/textarea";
import type { AtAddress, ElementKnowledge, RootLevel, TableLevel } from "@/lib/api";
import { predicateName, t } from "@/lib/i18n";
import { useCatalog } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, elementLabel, shortUrn } from "@/lib/utils";

function revisionOf(address: AtAddress) {
  return address.knowledge.status === "selected" ? address.knowledge.fact.revision : null;
}

/** One predicate of an element, with its evidence on request. */
function Rule({ address }: { address: AtAddress }) {
  const [open, toggle] = useToggle();
  const revision = revisionOf(address);
  return (
    <div className="-mt-px grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 border border-line px-4 py-3 first:rounded-t-md last:rounded-b-md">
      <h3 className="col-start-1 row-start-1 m-0 text-[15px] font-semibold">
        {predicateName(address.predicate)}
      </h3>
      <div className="col-start-2 row-start-1 self-start justify-self-end">
        <StateBadge knowledge={address.knowledge} />
      </div>
      <div className="col-span-2 text-ink-2">
        <KnowledgeValue knowledge={address.knowledge} />
      </div>
      {revision && (
        <button
          type="button"
          onClick={toggle}
          className="col-span-2 justify-self-start text-xs text-brand hover:underline"
        >
          {t("catalog.evidence")}
        </button>
      )}
      {open && revision && (
        <div className="col-span-2">
          <Evidence revision={revision} />
        </div>
      )}
    </div>
  );
}

function ElementRules({ element, label }: { element: ElementKnowledge; label?: string }) {
  return (
    <div className="mb-4">
      <div className="mb-1 font-mono text-xs text-ink-2">
        {label ?? shortUrn(element.element.element)}
      </div>
      <div>
        {element.predicates.addresses.map((address) => (
          <Rule key={address.factAddress} address={address} />
        ))}
      </div>
    </div>
  );
}

function FieldRows({ field }: { field: ElementKnowledge }) {
  const [open, setOpen] = useState<string | null>(null);
  const name = field.physicalCatalogReference?.split(".").pop() ?? shortUrn(field.element.element);
  const addresses = field.predicates.addresses.filter(
    (address) => address.predicate !== "existence",
  );
  return (
    <>
      {addresses.map((address, index) => {
        const revision = revisionOf(address);
        return (
          <Fragment key={address.factAddress}>
            <tr
              className={cn(revision && "cursor-pointer hover:bg-side/70")}
              onClick={() =>
                revision && setOpen(open === address.factAddress ? null : address.factAddress)
              }
            >
              <Td className="font-mono text-[13px]">{index === 0 ? name : ""}</Td>
              <Td>{predicateName(address.predicate)}</Td>
              <Td className="text-ink-2">
                <KnowledgeValue knowledge={address.knowledge} />
              </Td>
              <Td className="whitespace-nowrap">
                <StateBadge knowledge={address.knowledge} />
              </Td>
            </tr>
            {open === address.factAddress && revision && (
              <tr>
                <td />
                <td colSpan={3} className="pb-2">
                  <Evidence revision={revision} />
                </td>
              </tr>
            )}
          </Fragment>
        );
      })}
    </>
  );
}

function TableDetail({ table }: { table: TableLevel }) {
  const unit = table.unit;
  if (!unit) return null;
  return (
    <>
      <Card>
        <CardTitle aside={`${t("state.review")} ${table.counts.awaitingReview}`}>
          <span className="font-mono">{table.canonical}</span>
        </CardTitle>
        <ElementRules element={unit.dataset} label="" />
      </Card>
      {unit.fields.length > 0 && (
        <Card>
          <CardTitle>{t("catalog.columns")}</CardTitle>
          <Table>
            <thead>
              <tr>
                <Th>{t("catalog.column")}</Th>
                <Th>{t("catalog.item")}</Th>
                <Th>{t("catalog.content")}</Th>
                <Th>{t("catalog.state")}</Th>
              </tr>
            </thead>
            <tbody>
              {unit.fields.map((field) => (
                <FieldRows key={field.element.element} field={field} />
              ))}
            </tbody>
          </Table>
        </Card>
      )}
      {unit.measures.length > 0 && (
        <Card>
          <CardTitle>{t("catalog.measures")}</CardTitle>
          {unit.measures.map((measure) => (
            <ElementRules key={measure.element.element} element={measure} />
          ))}
        </Card>
      )}
      {unit.correspondences.length > 0 && (
        <Card>
          <CardTitle>{t("catalog.correspondences")}</CardTitle>
          {unit.correspondences.map((correspondence) => (
            <ElementRules
              key={correspondence.element.element}
              element={correspondence}
              label={elementLabel(correspondence.element.element)}
            />
          ))}
        </Card>
      )}
    </>
  );
}

function Overview({ root }: { root: RootLevel }) {
  return (
    <>
      <Card>
        <CardTitle>{t("catalog.overview")}</CardTitle>
        <Table>
          <thead>
            <tr>
              <Th>Table</Th>
              <Th>
                {t("home.byMachine")} / {t("home.byHuman")}
              </Th>
              <Th>{t("home.awaiting")}</Th>
              <Th>{t("home.missing")}</Th>
            </tr>
          </thead>
          <tbody>
            {root.dataSources.flatMap((source) =>
              source.namespaces.flatMap((namespace) =>
                namespace.tables.map((table) => (
                  <tr key={table.canonical} className="hover:bg-side/70">
                    <Td>
                      <a
                        className="font-mono text-[13px] hover:text-brand"
                        href={href("catalog", { table: table.canonical })}
                      >
                        {table.canonical}
                      </a>
                    </Td>
                    <Td className="tabular-nums">{table.counts.confirmed}</Td>
                    <Td className="tabular-nums">{table.counts.awaitingReview}</Td>
                    <Td className="tabular-nums">{table.counts.missingCorePredicates}</Td>
                  </tr>
                )),
              ),
            )}
          </tbody>
        </Table>
      </Card>
      {root.domainWide.length > 0 && (
        <Card>
          <CardTitle>{t("catalog.domainWide")}</CardTitle>
          {root.domainWide.map((element) => (
            <ElementRules
              key={element.element.element}
              element={element}
              label={`${shortUrn(element.element.element)}（${element.element.kind.toLowerCase()}）`}
            />
          ))}
        </Card>
      )}
    </>
  );
}

export function CatalogView({ params }: { params: Record<string, string> }) {
  const catalog = useCatalog();
  const [filter, setFilter] = useState("");
  if (catalog.error) return <Failure error={catalog.error} />;
  if (!catalog.data) return <Loading />;
  const root = catalog.data.level;
  const tables = root.dataSources.flatMap((source) =>
    source.namespaces.flatMap((namespace) => namespace.tables),
  );
  const selected = tables.find((table) => table.canonical === params.table) ?? null;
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
          <span className="font-mono text-[11px] text-muted">
            {t("common.snapshot")} {shortUrn(catalog.data.catalogSnapshot)}
          </span>
        }
      />
      <div className="grid grid-cols-[250px_1fr] items-start gap-5">
        <nav className="sticky top-0 rounded-lg border border-line p-3">
          <Input
            value={filter}
            onChange={(event) => setFilter(event.target.value)}
            placeholder={t("catalog.filter")}
            className="mb-3 h-8 text-[13px]"
          />
          <a
            href={href("catalog")}
            aria-current={selected === null}
            className="block rounded px-2 py-1 font-semibold hover:bg-side aria-[current=true]:bg-brand-soft"
          >
            {t("catalog.overview")}
          </a>
          {root.dataSources.map((source) => (
            <div key={source.registration}>
              <div className="px-2 pt-2 font-bold">{source.registration}</div>
              {source.namespaces.map((namespace) => {
                const shown = namespace.tables.filter(matches);
                if (shown.length === 0) return null;
                return (
                  <div key={namespace.namespace}>
                    <div className="py-0.5 pl-5 text-ink-2">{namespace.namespace}</div>
                    {shown.map((table) => (
                      <a
                        key={table.canonical}
                        href={href("catalog", { table: table.canonical })}
                        aria-current={selected?.canonical === table.canonical}
                        className="flex items-center rounded py-1 pr-2 pl-8 hover:bg-side aria-[current=true]:bg-brand-soft"
                      >
                        <ChevronRight className="mr-1 size-3 text-muted" />
                        {table.table}
                        {table.counts.awaitingReview > 0 && (
                          <span className="ml-auto text-xs text-warn">
                            ● {table.counts.awaitingReview}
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
          {selected ? <TableDetail table={selected} /> : <Overview root={root} />}
        </div>
      </div>
    </>
  );
}
