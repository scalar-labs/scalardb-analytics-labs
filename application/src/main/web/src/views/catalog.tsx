import { Fragment, useState } from "react";
import { Evidence, KnowledgeValue, StateBadge, useToggle } from "@/components/knowledge";
import { Failure, Loading, PageHead } from "@/components/page";
import { Card, CardAction, CardHeader, CardTitle } from "@/components/ui/card";
import { Glyph } from "@/components/ui/glyph";
import { Input } from "@/components/ui/input";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import type { AtAddress, ElementKnowledge, RootLevel, TableLevel } from "@/lib/api";
import { predicateName, t } from "@/lib/i18n";
import { useCatalog } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn, elementLabel, shortUrn } from "@/lib/utils";

const TREE_ITEM =
  "relative flex items-center gap-2 rounded-[5px] px-3 py-1.5 text-muted-foreground no-underline hover:bg-white/[0.025] hover:text-foreground aria-[current=true]:bg-raised aria-[current=true]:text-foreground aria-[current=true]:before:absolute aria-[current=true]:before:inset-y-1.5 aria-[current=true]:before:left-0 aria-[current=true]:before:w-0.5 aria-[current=true]:before:rounded-sm aria-[current=true]:before:bg-primary aria-[current=true]:before:content-['']";

function revisionOf(address: AtAddress) {
  return address.knowledge.status === "selected" ? address.knowledge.fact.revision : null;
}

/** One predicate of an element, with its evidence on request. */
function Rule({ address }: { address: AtAddress }) {
  const [open, toggle] = useToggle();
  const revision = revisionOf(address);
  return (
    <div className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-1 border-t border-line-soft px-[18px] py-3 first:border-t-0">
      <h3 className="col-start-1 row-start-1 m-0 text-sm font-medium">
        {predicateName(address.predicate)}
      </h3>
      <div className="col-start-2 row-start-1 self-start justify-self-end">
        <StateBadge knowledge={address.knowledge} />
      </div>
      <div className="prose-jp col-span-2 max-w-none text-sm leading-[1.8]">
        <KnowledgeValue knowledge={address.knowledge} />
      </div>
      {revision && (
        <button
          type="button"
          onClick={toggle}
          aria-expanded={open}
          className="col-span-2 cursor-pointer justify-self-start text-xs text-primary hover:underline"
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
    <div className="border-t border-border first:border-t-0">
      {label !== "" && (
        <div className="border-b border-line-soft bg-white/[0.015] px-[18px] py-2 font-mono text-xs text-ink-2">
          {label ?? shortUrn(element.element.element)}
        </div>
      )}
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
            <TableRow
              className={cn(revision && "cursor-pointer hover:bg-white/[0.022]")}
              onClick={() =>
                revision && setOpen(open === address.factAddress ? null : address.factAddress)
              }
            >
              <TableCell
                className={cn("font-mono text-[13px]", index > 0 && "border-t-transparent")}
              >
                {index === 0 ? name : ""}
              </TableCell>
              <TableCell>{predicateName(address.predicate)}</TableCell>
              <TableCell className="text-prose">
                <KnowledgeValue knowledge={address.knowledge} />
              </TableCell>
              <TableCell className="whitespace-nowrap">
                <StateBadge knowledge={address.knowledge} />
              </TableCell>
            </TableRow>
            {open === address.factAddress && revision && (
              <TableRow>
                <TableCell className="border-t-0 p-0" />
                <TableCell colSpan={3} className="border-t-0 pt-0 pb-3">
                  <Evidence revision={revision} />
                </TableCell>
              </TableRow>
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
      <Card className="mb-4">
        <CardHeader>
          <CardTitle>
            <span className="font-mono">{table.canonical}</span>
          </CardTitle>
          <CardAction>
            <span className="flex items-center gap-4">
              <span className="flex items-center gap-1.5">
                <Glyph state="machine" />
                <span className="font-mono text-foreground">{table.counts.confirmed}</span>
              </span>
              <span className="flex items-center gap-1.5">
                <Glyph state="review" />
                <span className="font-mono text-foreground">{table.counts.awaitingReview}</span>
              </span>
              <span className="flex items-center gap-1.5">
                <Glyph state="missing" />
                <span className="font-mono text-foreground">
                  {table.counts.missingCorePredicates}
                </span>
              </span>
            </span>
          </CardAction>
        </CardHeader>
        <div>
          <ElementRules element={unit.dataset} label="" />
        </div>
      </Card>
      {unit.fields.length > 0 && (
        <Card className="mb-4">
          <CardHeader>
            <CardTitle>{t("catalog.columns")}</CardTitle>
          </CardHeader>
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-44">{t("catalog.column")}</TableHead>
                <TableHead>{t("catalog.item")}</TableHead>
                <TableHead>{t("catalog.content")}</TableHead>
                <TableHead className="w-32">{t("catalog.state")}</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {unit.fields.map((field) => (
                <FieldRows key={field.element.element} field={field} />
              ))}
            </TableBody>
          </Table>
        </Card>
      )}
      {unit.measures.length > 0 && (
        <Card className="mb-4">
          <CardHeader>
            <CardTitle>{t("catalog.measures")}</CardTitle>
          </CardHeader>
          <div>
            {unit.measures.map((measure) => (
              <ElementRules key={measure.element.element} element={measure} />
            ))}
          </div>
        </Card>
      )}
      {unit.correspondences.length > 0 && (
        <Card className="mb-4">
          <CardHeader>
            <CardTitle>{t("catalog.correspondences")}</CardTitle>
          </CardHeader>
          <div>
            {unit.correspondences.map((correspondence) => (
              <ElementRules
                key={correspondence.element.element}
                element={correspondence}
                label={elementLabel(correspondence.element.element)}
              />
            ))}
          </div>
        </Card>
      )}
    </>
  );
}

function Overview({ root }: { root: RootLevel }) {
  return (
    <>
      <Card className="mb-4">
        <CardHeader>
          <CardTitle>{t("catalog.overview")}</CardTitle>
        </CardHeader>
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>{t("catalog.table")}</TableHead>
              <TableHead className="text-right">{t("home.confirmed")}</TableHead>
              <TableHead className="text-right">{t("state.review")}</TableHead>
              <TableHead className="text-right">{t("state.missing")}</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {root.dataSources.flatMap((source) =>
              source.namespaces.flatMap((namespace) =>
                namespace.tables.map((table) => (
                  <TableRow key={table.canonical} className="hover:bg-white/[0.022]">
                    <TableCell>
                      <a
                        className="font-mono text-[13px] no-underline hover:text-primary"
                        href={href("catalog", { table: table.canonical })}
                      >
                        {table.canonical}
                      </a>
                    </TableCell>
                    <TableCell className="text-right font-mono">{table.counts.confirmed}</TableCell>
                    <TableCell
                      className={cn(
                        "text-right font-mono",
                        table.counts.awaitingReview > 0 && "text-awaiting",
                      )}
                    >
                      {table.counts.awaitingReview}
                    </TableCell>
                    <TableCell className="text-right font-mono text-muted-foreground">
                      {table.counts.missingCorePredicates}
                    </TableCell>
                  </TableRow>
                )),
              ),
            )}
          </TableBody>
        </Table>
      </Card>
      {root.domainWide.length > 0 && (
        <Card className="mb-4">
          <CardHeader>
            <CardTitle>{t("catalog.domainWide")}</CardTitle>
          </CardHeader>
          <div>
            {root.domainWide.map((element) => (
              <ElementRules
                key={element.element.element}
                element={element}
                label={`${shortUrn(element.element.element)}（${element.element.kind.toLowerCase()}）`}
              />
            ))}
          </div>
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
          {selected ? <TableDetail table={selected} /> : <Overview root={root} />}
        </div>
      </div>
    </>
  );
}
