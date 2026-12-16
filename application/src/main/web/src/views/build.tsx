import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Play, RotateCcw, Square } from "lucide-react";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Card, CardBody, CardTitle } from "@/components/ui/card";
import { BuildIndicator } from "@/components/ui/glyph";
import { Table, Td, Th } from "@/components/ui/table";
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
        state === "failed" ? "text-danger" : state === "running" ? "text-accent" : "text-muted",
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
      <Card>
        <CardTitle
          aside={
            <span className="flex items-center gap-2 text-[13px]">
              <BuildIndicator running={build.data?.running ?? false} />
              <span className="text-ink">
                {build.data?.running ? t("build.running") : t("build.stopped")}
              </span>
            </span>
          }
        >
          {t("build.watch")}
        </CardTitle>
        <CardBody className="flex items-center gap-3">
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
          <div className="ml-auto flex gap-6">
            {TASK_STATES.map((state) => (
              <span key={state} className="flex items-baseline gap-2">
                <TaskStatus state={state} />
                <span
                  className={cn(
                    "font-mono text-[22px] leading-none",
                    state === "failed" && (counts[state] ?? 0) > 0 ? "text-danger" : "text-ink",
                  )}
                >
                  {counts[state] ?? 0}
                </span>
              </span>
            ))}
          </div>
        </CardBody>
        {((start.error ?? stop.error) || errors.length > 0) && (
          <div className="px-[18px] pb-3">
            {(start.error ?? stop.error) && <Failure error={start.error ?? stop.error} />}
            {errors.slice(-1).map((error) => (
              <Failure
                key={String(error.executionId)}
                error={new Error(`${String(error.code)}: ${String(error.message)}`)}
              />
            ))}
          </div>
        )}
      </Card>
      <Card>
        <CardTitle>{t("build.output")}</CardTitle>
        {recent.length === 0 ? (
          <p className="m-0 px-[18px] py-4 text-muted">{t("build.noOutput")}</p>
        ) : (
          <ul className="m-0 list-none divide-y divide-line-soft p-0">
            {recent.map((event) => {
              const task = event.task as BuildTask;
              return (
                <li key={task.number} className="flex items-center gap-3 px-[18px] py-2">
                  <span className="w-20">
                    <TaskStatus state={task.status.state} />
                  </span>
                  <span className="w-12 font-mono text-xs text-muted">#{task.number}</span>
                  <span className="font-mono text-[13px]">{workLabel(task.work)}</span>
                  <span className="ml-auto text-xs text-muted">
                    {t("build.awaiting")}{" "}
                    <span className="font-mono text-ink">{String(event.awaitingReview)}</span>
                  </span>
                </li>
              );
            })}
          </ul>
        )}
      </Card>
      <Card>
        <CardTitle aside={list.length}>{t("build.tasks")}</CardTitle>
        {tasks.error && (
          <div className="px-[18px]">
            <Failure error={tasks.error} />
          </div>
        )}
        {!tasks.data ? (
          <div className="px-[18px] py-4">
            <Loading />
          </div>
        ) : (
          <Table>
            <thead>
              <tr>
                <Th className="w-16">#</Th>
                <Th>{t("build.work")}</Th>
                <Th className="w-28">{t("build.state")}</Th>
                <Th />
              </tr>
            </thead>
            <tbody>
              {list.slice(0, 300).map((task) => (
                <tr key={task.number}>
                  <Td className="font-mono text-xs text-muted">{task.number}</Td>
                  <Td>
                    <span className="font-mono text-[13px]">{workLabel(task.work)}</span>
                    {task.status.state === "failed" && (
                      <div className="mt-1 text-xs leading-[1.7] text-danger">
                        {task.status.reason}
                      </div>
                    )}
                  </Td>
                  <Td>
                    <TaskStatus state={task.status.state} />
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
