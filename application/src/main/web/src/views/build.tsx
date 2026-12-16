import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Play, RotateCcw, Square } from "lucide-react";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { BuildIndicator } from "@/components/ui/glyph";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { api, type BuildTask } from "@/lib/api";
import { t } from "@/lib/i18n";
import { useBuild, useTasks } from "@/lib/queries";
import { cn } from "@/lib/utils";

type TaskState = BuildTask["status"]["state"];

const TASK_STATES: readonly TaskState[] = ["created", "running", "succeeded", "failed"];

/** A task's state as a word with its own mark: only a failure takes colour. */
function TaskStatus({ state }: { state: TaskState }) {
  return (
    <span
      className={cn(
        "inline-flex items-center gap-1.5 text-xs whitespace-nowrap",
        state === "failed"
          ? "text-destructive"
          : state === "running"
            ? "text-primary"
            : "text-muted-foreground",
      )}
    >
      <TaskMark state={state} />
      {t(`task.${state}`)}
    </span>
  );
}

function TaskMark({ state }: { state: TaskState }) {
  switch (state) {
    case "created":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className="shrink-0">
          <circle cx="6" cy="6" r="4.5" fill="none" stroke="currentColor" strokeWidth="1.2" />
        </svg>
      );
    case "running":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className="shrink-0">
          <circle cx="6" cy="6" r="4.5" fill="none" stroke="currentColor" strokeWidth="1.2" />
          <path d="M6 1.5a4.5 4.5 0 0 1 4.5 4.5H6z" fill="currentColor" />
        </svg>
      );
    case "succeeded":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className="shrink-0">
          <path d="m2.5 6.2 2.3 2.3 4.7-5" fill="none" stroke="currentColor" strokeWidth="1.5" />
        </svg>
      );
    case "failed":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className="shrink-0">
          <path d="m3 3 6 6M9 3 3 9" stroke="currentColor" strokeWidth="1.5" />
        </svg>
      );
    default: {
      const unreachable: never = state;
      return unreachable;
    }
  }
}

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
  const counts = list.reduce<Partial<Record<TaskState, number>>>((acc, task) => {
    acc[task.status.state] = (acc[task.status.state] ?? 0) + 1;
    return acc;
  }, {});

  return (
    <>
      <PageHead title={t("nav.build")} lead={t("build.lead")} />
      <Card className="mb-4">
        <CardHeader>
          <CardTitle>{t("build.watch")}</CardTitle>
          <CardAction>
            <span className="flex items-center gap-2 text-[13px]">
              <BuildIndicator running={build.data?.running ?? false} />
              <span className="text-foreground">
                {build.data?.running ? t("build.running") : t("build.stopped")}
              </span>
            </span>
          </CardAction>
        </CardHeader>
        <CardContent className="flex items-center gap-3">
          {build.data?.running ? (
            <Button variant="destructive" onClick={() => stop.mutate()} disabled={stop.isPending}>
              <Square />
              {t("build.stop")}
            </Button>
          ) : (
            <Button onClick={() => start.mutate()} disabled={start.isPending}>
              <Play />
              {t("build.start")}
            </Button>
          )}
          <div className="ml-auto flex gap-6">
            {TASK_STATES.map((state) => (
              <span key={state} className="flex items-baseline gap-2">
                <TaskStatus state={state} />
                <span
                  className={cn(
                    "font-mono text-[22px] leading-none",
                    state === "failed" && (counts[state] ?? 0) > 0
                      ? "text-destructive"
                      : "text-foreground",
                  )}
                >
                  {counts[state] ?? 0}
                </span>
              </span>
            ))}
          </div>
        </CardContent>
        {((start.error ?? stop.error) || errors.length > 0) && (
          <CardContent className="pt-0 pb-3">
            {(start.error ?? stop.error) && <Failure error={start.error ?? stop.error} />}
            {errors.slice(-1).map((error) => (
              <Failure
                key={String(error.executionId)}
                error={new Error(`${String(error.code)}: ${String(error.message)}`)}
              />
            ))}
          </CardContent>
        )}
      </Card>
      <Card className="mb-4">
        <CardHeader>
          <CardTitle>{t("build.output")}</CardTitle>
        </CardHeader>
        {recent.length === 0 ? (
          <p className="m-0 px-[18px] py-4 text-muted-foreground">{t("build.noOutput")}</p>
        ) : (
          <ul className="m-0 list-none divide-y divide-line-soft p-0">
            {recent.map((event) => {
              const task = event.task as BuildTask;
              return (
                <li key={task.number} className="flex items-center gap-3 px-[18px] py-2">
                  <span className="w-20">
                    <TaskStatus state={task.status.state} />
                  </span>
                  <span className="w-12 font-mono text-xs text-muted-foreground">
                    #{task.number}
                  </span>
                  <span className="font-mono text-[13px]">{workLabel(task.work)}</span>
                  <span className="ml-auto text-xs text-muted-foreground">
                    {t("build.awaiting")}{" "}
                    <span className="font-mono text-foreground">
                      {String(event.awaitingReview)}
                    </span>
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </Card>
      <Card className="mb-4">
        <CardHeader>
          <CardTitle>{t("build.tasks")}</CardTitle>
          <CardAction>{list.length}</CardAction>
        </CardHeader>
        {tasks.error && (
          <CardContent className="py-0">
            <Failure error={tasks.error} />
          </CardContent>
        )}
        {!tasks.data ? (
          <CardContent>
            <Loading />
          </CardContent>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-16">#</TableHead>
                <TableHead>{t("build.work")}</TableHead>
                <TableHead className="w-28">{t("build.state")}</TableHead>
                <TableHead />
              </TableRow>
            </TableHeader>
            <TableBody>
              {list.slice(0, 300).map((task) => (
                <TableRow key={task.number}>
                  <TableCell className="font-mono text-xs text-muted-foreground">
                    {task.number}
                  </TableCell>
                  <TableCell>
                    <span className="font-mono text-[13px]">{workLabel(task.work)}</span>
                    {task.status.state === "failed" && (
                      <div className="mt-1 text-xs leading-[1.7] text-destructive">
                        {task.status.reason}
                      </div>
                    )}
                  </TableCell>
                  <TableCell>
                    <TaskStatus state={task.status.state} />
                  </TableCell>
                  <TableCell className="text-right">
                    {task.status.state === "failed" && <Resume task={task.number} />}
                    <Details value={task} />
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Card>
    </>
  );
}
