import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Play, RotateCcw, Square } from "lucide-react";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Badge, type BadgeTone } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardTitle } from "@/components/ui/card";
import { Table, Td, Th } from "@/components/ui/table";
import { api, type BuildTask } from "@/lib/api";
import { t } from "@/lib/i18n";
import { useBuild, useTasks } from "@/lib/queries";

const STATE_TONE: Record<BuildTask["status"]["state"], BadgeTone> = {
  created: "neutral",
  running: "machine",
  succeeded: "human",
  failed: "bad",
};

function workLabel(work: BuildTask["work"]): string {
  return work.generator ?? work.kind;
}

function useAction(path: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => api<unknown>("web-build-status", "POST", path, {}),
    onSuccess: () => client.invalidateQueries({ queryKey: ["build"] }),
  });
}

function Resume({ task }: { task: number }) {
  const client = useQueryClient();
  const resume = useMutation({
    mutationFn: () => api("build-task", "POST", `/api/semantic/resume/${task}`, {}),
    onSuccess: () => client.invalidateQueries({ queryKey: ["tasks"] }),
  });
  return (
    <Button variant="outline" size="sm" disabled={resume.isPending} onClick={() => resume.mutate()}>
      <RotateCcw />
      {t("build.resume")}
    </Button>
  );
}

export function BuildView() {
  const build = useBuild();
  const tasks = useTasks();
  const start = useAction("/api/build/start");
  const stop = useAction("/api/build/stop");
  const recent = (build.data?.lines ?? [])
    .map((line) => line.output)
    .filter((output) => output.schema === "scalardb-analytics/build-task-event")
    .slice(-12)
    .reverse();
  const errors = (build.data?.lines ?? [])
    .map((line) => line.output)
    .filter((output) => output.schema === "scalardb-analytics/error");
  const list = [...(tasks.data?.tasks ?? [])].reverse();
  const counts = list.reduce<Record<string, number>>((acc, task) => {
    acc[task.status.state] = (acc[task.status.state] ?? 0) + 1;
    return acc;
  }, {});

  return (
    <>
      <PageHead title={t("nav.build")} lead={t("build.lead")} />
      <Card>
        <CardTitle aside={build.data?.running ? t("build.running") : t("build.stopped")}>
          {t("build.watch")}
        </CardTitle>
        <div className="flex items-center gap-3">
          {build.data?.running ? (
            <Button variant="danger" onClick={() => stop.mutate()} disabled={stop.isPending}>
              <Square />
              {t("build.stop")}
            </Button>
          ) : (
            <Button onClick={() => start.mutate()} disabled={start.isPending}>
              <Play />
              {t("build.start")}
            </Button>
          )}
          <div className="ml-auto flex gap-2">
            {(["created", "running", "succeeded", "failed"] as const).map((state) => (
              <Badge key={state} tone={STATE_TONE[state]}>
                {state} {counts[state] ?? 0}
              </Badge>
            ))}
          </div>
        </div>
        {(start.error ?? stop.error) && <Failure error={start.error ?? stop.error} />}
        {errors.slice(-1).map((error) => (
          <Failure
            key={String(error.executionId)}
            error={new Error(`${String(error.code)}: ${String(error.message)}`)}
          />
        ))}
      </Card>
      <Card>
        <CardTitle>{t("build.output")}</CardTitle>
        {recent.length === 0 ? (
          <p className="text-ink-2">{t("build.noOutput")}</p>
        ) : (
          <ul className="divide-y divide-line">
            {recent.map((event) => {
              const task = event.task as BuildTask;
              return (
                <li key={task.number} className="flex items-center gap-3 py-1.5">
                  <Badge tone={STATE_TONE[task.status.state]}>{task.status.state}</Badge>
                  <span className="tabular-nums text-muted">#{task.number}</span>
                  <span>{workLabel(task.work)}</span>
                  <span className="ml-auto text-xs text-ink-2">
                    {t("build.awaiting")} {String(event.awaitingReview)}
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </Card>
      <Card>
        <CardTitle aside={list.length}>{t("build.tasks")}</CardTitle>
        {tasks.error && <Failure error={tasks.error} />}
        {!tasks.data ? (
          <Loading />
        ) : (
          <Table>
            <thead>
              <tr>
                <Th className="w-16">#</Th>
                <Th>Work</Th>
                <Th>State</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {list.slice(0, 300).map((task) => (
                <tr key={task.number}>
                  <Td className="tabular-nums text-muted">{task.number}</Td>
                  <Td>
                    {workLabel(task.work)}
                    {task.status.state === "failed" && (
                      <div className="text-xs text-bad">{task.status.reason}</div>
                    )}
                  </Td>
                  <Td>
                    <Badge tone={STATE_TONE[task.status.state]}>{task.status.state}</Badge>
                  </Td>
                  <Td className="text-right">
                    {task.status.state === "failed" && <Resume task={task.number} />}
                    <Details value={task} />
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
