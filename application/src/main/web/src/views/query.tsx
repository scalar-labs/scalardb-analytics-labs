import { useMutation } from "@tanstack/react-query";
import { Play } from "lucide-react";
import { useState } from "react";
import { Failure, PageHead } from "@/components/page";
import { Alert } from "@/components/ui/alert";
import { Button } from "@/components/ui/button";
import { Card } from "@/components/ui/card";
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
        <Textarea
          rows={6}
          className="font-mono"
          value={sql}
          onChange={(event) => setSql(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === "Enter" && (event.metaKey || event.ctrlKey)) run.mutate();
          }}
          placeholder="SELECT * FROM source.namespace.table LIMIT 10"
        />
        <Button
          className="mt-2"
          onClick={() => run.mutate()}
          disabled={run.isPending || !sql.trim()}
        >
          <Play />
          {t("query.run")}
        </Button>
      </Card>
      {run.error && <Failure error={run.error} />}
      {run.data && (
        <Card className="overflow-auto">
          <Table>
            <thead>
              <tr>
                {run.data.fields.map((field) => (
                  <Th key={field.name}>{field.name}</Th>
                ))}
              </tr>
            </thead>
            <tbody>
              {run.data.rows.map((row, rowIndex) => (
                // biome-ignore lint/suspicious/noArrayIndexKey: result rows have no identity
                <tr key={rowIndex}>
                  {row.map((value, columnIndex) => (
                    // biome-ignore lint/suspicious/noArrayIndexKey: result cells have no identity
                    <Td key={columnIndex}>{valueText(value)}</Td>
                  ))}
                </tr>
              ))}
            </tbody>
          </Table>
          {run.data.truncated && <Alert>{t("query.truncated")}</Alert>}
        </Card>
      )}
    </>
  );
}
