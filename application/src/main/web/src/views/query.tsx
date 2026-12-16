import { useMutation } from "@tanstack/react-query";
import { Play } from "lucide-react";
import { useState } from "react";
import { Failure, PageHead } from "@/components/page";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { Textarea } from "@/components/ui/textarea";
import { api, type QueryResult } from "@/lib/api";
import { t } from "@/lib/i18n";

/** A result value as the query returned it: text as it is, NULL marked, anything else as JSON. */
function Value({ value }: { value: unknown }) {
  if (value === null || value === undefined) {
    return <span className="text-faint italic">NULL</span>;
  }
  return typeof value === "string" ? value : JSON.stringify(value);
}

export function QueryView() {
  const [sql, setSql] = useState("");
  const run = useMutation({
    mutationFn: () => api<QueryResult>("query-result", "POST", "/api/query", { sql }),
  });
  return (
    <>
      <PageHead title={t("nav.query")} lead={t("query.lead")} />
      <Card className="mb-4">
        <CardContent>
          <Textarea
            rows={6}
            aria-label="SQL"
            className="font-mono text-[13px] leading-[1.7]"
            value={sql}
            onChange={(event) => setSql(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) run.mutate();
            }}
            placeholder="SELECT * FROM source.namespace.table LIMIT 10"
          />
          <div className="mt-3 flex items-center gap-3">
            <Button onClick={() => run.mutate()} disabled={run.isPending || !sql.trim()}>
              <Play />
              {t("query.run")}
            </Button>
            <span className="text-xs text-muted-foreground">{t("query.hint")}</span>
          </div>
        </CardContent>
      </Card>
      {run.error && <Failure error={run.error} />}
      {run.data && (
        <Card className="mb-4">
          <Table>
            <TableHeader>
              <TableRow>
                {run.data.fields.map((field) => (
                  <TableHead key={field.name}>
                    <span className="font-mono text-ink-2">{field.name}</span>{" "}
                    <span className="font-mono font-normal text-faint">{field.type}</span>
                  </TableHead>
                ))}
              </TableRow>
            </TableHeader>
            <TableBody>
              {run.data.rows.map((row, rowIndex) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: result rows have no identity
                <TableRow key={rowIndex}>
                  {row.map((value, columnIndex) => (
                    <TableCell
                      // biome-ignore lint/suspicious/noArrayIndexKey: result cells have no identity
                      key={columnIndex}
                      className="font-mono text-[13px] whitespace-pre-wrap"
                    >
                      <Value value={value} />
                    </TableCell>
                  ))}
                </TableRow>
              ))}
            </TableBody>
          </Table>
          {run.data.truncated && (
            <CardContent className="pt-0 pb-2">
              <Alert>
                <AlertDescription>{t("query.truncated")}</AlertDescription>
              </Alert>
            </CardContent>
          )}
        </Card>
      )}
    </>
  );
}
