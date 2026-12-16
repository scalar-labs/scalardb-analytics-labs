import { useMutation } from "@tanstack/react-query";
import { Play } from "lucide-react";
import { useState } from "react";
import { Failure, PageHead } from "@/components/page";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card, CardBody } from "@/components/ui/card";
import { Table, Td, Th } from "@/components/ui/table";
import { Textarea } from "@/components/ui/textarea";
import { api, type QueryResult } from "@/lib/api";
import { t } from "@/lib/i18n";
import { valueText } from "@/lib/utils";

export function QueryView() {
  const [sql, setSql] = useState("");
  const run = useMutation({
    mutationFn: () => api<QueryResult>("query-result", "POST", "/api/query", { sql }),
  });
  return (
    <>
      <PageHead title={t("nav.query")} lead={t("query.lead")} />
      <Card>
        <CardBody>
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
            <span className="text-xs text-muted">{t("query.hint")}</span>
          </div>
        </CardBody>
      </Card>
      {run.error && <Failure error={run.error} />}
      {run.data && (
        <Card className="overflow-auto">
          <Table>
            <thead>
              <tr>
                {run.data.fields.map((field) => (
                  <Th key={field.name}>
                    <span className="font-mono text-ink-2">{field.name}</span>{" "}
                    <span className="font-mono font-normal text-faint">{field.type}</span>
                  </Th>
                ))}
              </tr>
            </thead>
            <tbody>
              {run.data.rows.map((row, rowIndex) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: result rows have no identity
                <tr key={rowIndex}>
                  {row.map((value, columnIndex) => (
                    // biome-ignore lint/suspicious/noArrayIndexKey: result cells have no identity
                    <Td key={columnIndex} className="font-mono text-[13px] whitespace-pre-wrap">
                      {valueText(value)}
                    </Td>
                  ))}
                </tr>
              ))}
            </tbody>
          </Table>
          {run.data.truncated && (
            <div className="px-[18px] pb-2">
              <Alert>{t("query.truncated")}</Alert>
            </div>
          )}
        </Card>
      )}
    </>
  );
}
