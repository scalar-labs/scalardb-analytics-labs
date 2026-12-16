import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Play, RotateCcw, Square } from "lucide-react";
import { Details, Failure, Loading, PageHead } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Card, CardAction, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { BuildIndicator, Glyph } from "@/components/ui/glyph";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { api, type BuildStatus, type BuildTask, type BuildTaskEvent } from "@/lib/api";
import {
  type BuildActivity,
  buildActivity,
  buildErrors,
  outcomeText,
  summarise,
  taskEvents,
  taskSubject,
  WORK_GROUPS,
  type WorkSummary,
  workAbout,
  workId,
  workName,
} from "@/lib/build";
import { predicateName, t } from "@/lib/i18n";
import { useBuild, useTasks } from "@/lib/queries";
import { href } from "@/lib/route";
import { cn } from "@/lib/utils";

type TaskState = BuildTask["status"]["state"];

/** A task's state as a mark: only a failure takes colour. */
function TaskMark({ state, className }: { state: TaskState; className?: string }) {
  const classes = cn(
    "shrink-0",
    state === "failed"
      ? "text-destructive"
      : state === "running"
        ? "text-primary"
        : "text-muted-foreground",
    className,
  );
  switch (state) {
    case "created":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <circle cx="6" cy="6" r="4.5" fill="none" stroke="currentColor" strokeWidth="1.2" />
        </svg>
      );
    case "running":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <circle cx="6" cy="6" r="4.5" fill="none" stroke="currentColor" strokeWidth="1.2" />
          <path d="M6 1.5a4.5 4.5 0 0 1 4.5 4.5H6z" fill="currentColor" />
        </svg>
      );
    case "succeeded":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <path d="m2.5 6.2 2.3 2.3 4.7-5" fill="none" stroke="currentColor" strokeWidth="1.5" />
        </svg>
      );
    case "failed":
      return (
        <svg width="12" height="12" viewBox="0 0 12 12" aria-hidden="true" className={classes}>
          <path d="m3 3 6 6M9 3 3 9" stroke="currentColor" strokeWidth="1.5" />
        </svg>
      );
    default: {
      const unreachable: never = state;
      return unreachable;
    }
  }
}

function useBuildAction(path: string) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () => api<unknown>("web-build-status", "POST", path, {}),
    onSuccess: () => client.invalidateQueries({ queryKey: ["build"] }),
  });
}

// ---- now: whether the build works, and how far along it is ---------------------------------

function Headline({ activity }: { activity: BuildActivity }) {
  switch (activity.state) {
    case "stopped":
      return (
        <>
          <h2 className="m-0 text-[17px] leading-snug font-semibold">{t("build.now.stopped")}</h2>
          <p className="m-0 mt-1 text-[13px] text-muted-foreground">
            {activity.queued > 0
              ? t("build.now.stoppedQueued", { n: activity.queued })
              : t("build.now.stoppedIdle")}
          </p>
          {activity.interrupted.length > 0 && (
            <p className="m-0 mt-1 text-[13px] text-ink-2">
              {t("build.now.interrupted", {
                work: activity.interrupted
                  .map((task) => workName(task.work))
                  .join(t("build.separator")),
              })}
            </p>
          )}
        </>
      );
    case "waiting":
      return (
        <>
          <h2 className="m-0 text-[17px] leading-snug font-semibold">{t("build.now.waiting")}</h2>
          <p className="m-0 mt-1 max-w-[62ch] text-[13px] text-muted-foreground">
            {t("build.now.waitingNote")}
          </p>
        </>
      );
    case "working": {
      const current = activity.current;
      return (
        <>
          <h2 className="m-0 text-[17px] leading-snug font-semibold">
            {current
              ? t("build.workingOn", { work: workName(current.work) })
              : t("build.startingNext")}
          </h2>
          {current && (
            <p className="m-0 mt-1 text-[13px] text-ink-2">
              {taskSubject(current) ?? workAbout(workId(current.work))}
            </p>
          )}
          {activity.queued > 0 && (
            <p className="m-0 mt-0.5 text-[13px] text-muted-foreground">
              {t("build.now.queued", { n: activity.queued })}
            </p>
          )}
        </>
      );
    }
    default: {
      const unreachable: never = activity;
      return unreachable;
    }
  }
}

function Progress({ tasks }: { tasks: readonly BuildTask[] }) {
  const done = tasks.filter((task) => task.status.state === "succeeded").length;
  const failed = tasks.filter((task) => task.status.state === "failed").length;
  const remaining = tasks.length - done - failed;
  const share = (n: number) => `${tasks.length === 0 ? 0 : (n / tasks.length) * 100}%`;
  const figures = [
    { label: t("build.progress.done"), value: done, tone: "text-foreground" },
    {
      label: t("build.progress.failed"),
      value: failed,
      tone: failed > 0 ? "text-destructive" : "text-foreground",
    },
    { label: t("build.progress.remaining"), value: remaining, tone: "text-foreground" },
  ];
  return (
    <section aria-label={t("build.progress")}>
      <div className="flex h-1.5 overflow-hidden rounded-full bg-raised">
        <i className="block bg-primary" style={{ width: share(done) }} />
        <i className="block bg-destructive" style={{ width: share(failed) }} />
      </div>
      <div className="mt-3 flex items-baseline gap-7">
        {figures.map((figure) => (
          <span key={figure.label} className="flex items-baseline gap-2 text-[13px]">
            <span className="text-muted-foreground">{figure.label}</span>
            <span className={cn("font-mono text-[20px] leading-none", figure.tone)}>
              {figure.value}
            </span>
          </span>
        ))}
        <span className="ml-auto text-xs text-muted-foreground">
          {t("build.progress.total", { n: tasks.length })}
        </span>
      </div>
    </section>
  );
}

function Now({ build, tasks }: { build: BuildStatus; tasks: readonly BuildTask[] }) {
  const start = useBuildAction("/api/build/start");
  const stop = useBuildAction("/api/build/stop");
  const activity = buildActivity(build, tasks);
  const last = build.lines.at(-1);
  const lastError = last && !build.running ? buildErrors([last])[0] : undefined;
  const actionError = start.error ?? stop.error;
  return (
    <Card className="mb-4">
      <CardContent className="flex items-start gap-4 pt-[18px] pb-4">
        <BuildIndicator state={activity.state} className="mt-1 size-5" />
        <div className="min-w-0 flex-1">
          <Headline activity={activity} />
        </div>
        {build.running ? (
          <Button variant="outline" onClick={() => stop.mutate()} disabled={stop.isPending}>
            <Square />
            {t("build.stop")}
          </Button>
        ) : (
          <Button onClick={() => start.mutate()} disabled={start.isPending}>
            <Play />
            {t("build.start")}
          </Button>
        )}
      </CardContent>
      {(actionError || lastError) && (
        <CardContent className="grid gap-2 pb-4">
          {actionError && <Failure error={actionError} />}
          {lastError && <Failure error={new Error(`${lastError.code}: ${lastError.message}`)} />}
        </CardContent>
      )}
      <CardContent className="border-t border-line-soft pt-4 pb-[18px]">
        <Progress tasks={tasks} />
      </CardContent>
    </Card>
  );
}

// ---- what failed -----------------------------------------------------------------------------

function Resume({ task }: { task: number }) {
  const client = useQueryClient();
  const resume = useMutation({
    mutationFn: () => api("build-task", "POST", `/api/semantic/resume/${task}`, {}),
    onSuccess: () => client.invalidateQueries({ queryKey: ["tasks"] }),
  });
  return (
    <div className="grid justify-items-end gap-2">
      <Button
        variant="outline"
        size="sm"
        disabled={resume.isPending}
        onClick={() => resume.mutate()}
      >
        <RotateCcw />
        {t("build.resume")}
      </Button>
      {resume.error && <Failure error={resume.error} />}
    </div>
  );
}

function Failures({ tasks }: { tasks: readonly BuildTask[] }) {
  const failed = tasks.filter((task) => task.status.state === "failed");
  if (failed.length === 0) return null;
  return (
    <Card className="mb-4 border-destructive/40">
      <CardHeader>
        <CardTitle className="text-destructive">{t("build.failures")}</CardTitle>
        <CardAction className="text-xs font-normal text-muted-foreground">
          {t("build.failures.note")}
        </CardAction>
      </CardHeader>
      <ul className="m-0 list-none divide-y divide-line-soft p-0">
        {failed.map((task) => (
          <li key={task.number} className="flex items-start gap-3 px-[18px] py-3">
            <TaskMark state="failed" className="mt-1.5" />
            <div className="min-w-0 flex-1">
              <div className="font-medium">{workName(task.work)}</div>
              {taskSubject(task) && (
                <div className="text-[13px] text-ink-2">{taskSubject(task)}</div>
              )}
              {task.status.state === "failed" && (
                <p className="m-0 mt-1 text-[13px] leading-[1.7] text-destructive">
                  {task.status.reason}
                </p>
              )}
              <Details value={task} />
            </div>
            <Resume task={task.number} />
          </li>
        ))}
      </ul>
    </Card>
  );
}

// ---- what the finished work produced -------------------------------------------------------

function SummaryResult({ summary }: { summary: WorkSummary }) {
  const shown = summary.predicates.slice(0, 6);
  const hidden = summary.predicates.length - shown.length;
  return (
    <div className="mt-1 grid gap-0.5 text-[13px] text-ink-2">
      {summary.recorded + summary.unchanged > 0 && (
        <span>
          {t("build.result.recorded", {
            n: summary.recorded,
            total: summary.recorded + summary.unchanged,
          })}
        </span>
      )}
      {shown.length > 0 && (
        <span>
          <span className="mr-1 text-muted-foreground">{t("build.result.judged")}</span>
          {[
            ...shown.map(({ predicate, count }) => `${predicateName(predicate)} ${count}`),
            ...(hidden > 0 ? [t("build.result.more", { n: hidden })] : []),
          ].join(t("build.separator"))}
        </span>
      )}
      {summary.setAside > 0 && <span>{t("build.result.setAside", { n: summary.setAside })}</span>}
      {summary.missingInputs.length > 0 && (
        <details className="text-[13px]">
          <summary className="cursor-pointer text-muted-foreground hover:text-foreground">
            {t("build.result.missing", { n: summary.missingInputs.length })}
          </summary>
          <ul className="m-0 mt-1.5 grid max-h-56 list-none gap-0.5 overflow-auto rounded-md border border-line-soft bg-well px-3 py-2 text-xs leading-[1.7] text-muted-foreground">
            {summary.missingInputs.map((input) => (
              <li key={input}>{input}</li>
            ))}
          </ul>
        </details>
      )}
    </div>
  );
}

function Produced({ tasks }: { tasks: readonly BuildTask[] }) {
  const summaries = summarise(tasks);
  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("build.produced")}</CardTitle>
      </CardHeader>
      {summaries.length === 0 && (
        <p className="m-0 px-[18px] py-4 text-muted-foreground">{t("build.activity.none")}</p>
      )}
      {WORK_GROUPS.map((group) => {
        const members = summaries.filter((summary) => summary.group === group);
        if (members.length === 0) return null;
        return (
          <section key={group} className="border-b border-line-soft last:border-b-0">
            <h3 className="m-0 px-[18px] pt-3.5 pb-1 text-[13px] font-medium text-muted-foreground">
              {t(`build.group.${group}`)}
            </h3>
            <ul className="m-0 list-none p-0">
              {members.map((summary) => (
                <li key={summary.id} className="flex gap-4 px-[18px] py-2.5">
                  <div className="min-w-0 flex-1">
                    <div className="font-medium">{workName(summary.id)}</div>
                    {workAbout(summary.id) && (
                      <div className="text-[13px] text-muted-foreground">
                        {workAbout(summary.id)}
                      </div>
                    )}
                    <SummaryResult summary={summary} />
                  </div>
                  <div className="grid shrink-0 content-start justify-items-end text-[13px]">
                    <span className="text-foreground">
                      {t("build.count.done", { n: summary.done })}
                    </span>
                    {summary.failed > 0 && (
                      <span className="text-destructive">
                        {t("build.count.failed", { n: summary.failed })}
                      </span>
                    )}
                    {summary.queued > 0 && (
                      <span className="text-muted-foreground">
                        {t("build.count.queued", { n: summary.queued })}
                      </span>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          </section>
        );
      })}
    </Card>
  );
}

// ---- items awaiting review, as the build reports them ---------------------------------------

function Awaiting({ events }: { events: readonly BuildTaskEvent[] }) {
  const first = events[0];
  const latest = events.at(-1);
  return (
    <Card className="mb-4">
      <CardHeader>
        <CardTitle className="text-awaiting">
          <Glyph state="review" />
          {t("build.awaiting.title")}
        </CardTitle>
        <CardAction>
          <a
            href={href("review")}
            className="text-[13px] text-awaiting no-underline hover:underline"
          >
            {t("build.awaiting.open")}
          </a>
        </CardAction>
      </CardHeader>
      <CardContent className="py-3.5">
        {first && latest ? (
          <>
            <div className="flex items-baseline gap-2.5">
              <span className="font-mono text-[26px] leading-none text-awaiting">
                {latest.awaitingReview}
              </span>
              <span className="text-[13px] text-muted-foreground">
                {t("build.awaiting.latest")}
              </span>
            </div>
            {events.length > 1 && (
              <p className="m-0 mt-2 text-[13px] text-ink-2">
                {t("build.awaiting.trend", {
                  from: first.awaitingReview,
                  to: latest.awaitingReview,
                  k: events.length,
                })}
              </p>
            )}
          </>
        ) : (
          <p className="m-0 text-[13px] text-muted-foreground">{t("build.awaiting.none")}</p>
        )}
      </CardContent>
    </Card>
  );
}

// ---- recent activity -------------------------------------------------------------------------

function Change({ before, after }: { before: number | undefined; after: number }) {
  if (before === undefined || before === after) return null;
  const delta = after - before;
  return (
    <span className={cn("font-mono", delta > 0 ? "text-awaiting" : "text-person")}>
      {delta > 0 ? ` +${delta}` : ` ${delta}`}
    </span>
  );
}

function Activity({
  events,
  tasks,
}: {
  events: readonly BuildTaskEvent[];
  tasks: readonly BuildTask[];
}) {
  const rows: { task: BuildTask; awaiting: number | null; before: number | undefined }[] =
    events.length > 0
      ? events.map((event, index) => ({
          task: event.task,
          awaiting: event.awaitingReview,
          before: events[index - 1]?.awaitingReview,
        }))
      : tasks
          .filter((task) => task.status.state !== "created")
          .map((task) => ({ task, awaiting: null, before: undefined }));
  const recent = rows.slice(-12).reverse();
  return (
    <Card>
      <CardHeader>
        <CardTitle>{t("build.activity")}</CardTitle>
      </CardHeader>
      {events.length === 0 && recent.length > 0 && (
        <p className="m-0 px-[18px] pt-3 text-xs text-muted-foreground">
          {t("build.activity.fallback")}
        </p>
      )}
      {recent.length === 0 ? (
        <p className="m-0 px-[18px] py-4 text-muted-foreground">{t("build.activity.none")}</p>
      ) : (
        <ol className="m-0 list-none divide-y divide-line-soft p-0">
          {recent.map(({ task, awaiting, before }) => (
            <li key={task.number} className="flex gap-2.5 px-[18px] py-2.5">
              <TaskMark state={task.status.state} className="mt-[5px]" />
              <div className="min-w-0 flex-1">
                <div className="flex items-baseline gap-3">
                  <span className="min-w-0 truncate font-medium">{workName(task.work)}</span>
                  {awaiting !== null && (
                    <span className="ml-auto shrink-0 text-xs text-muted-foreground">
                      {t("build.activity.awaiting", { n: awaiting })}
                      <Change before={before} after={awaiting} />
                    </span>
                  )}
                </div>
                {taskSubject(task) && (
                  <div className="truncate text-[13px] text-ink-2">{taskSubject(task)}</div>
                )}
                <div
                  className={cn(
                    "text-xs",
                    task.status.state === "failed" ? "text-destructive" : "text-muted-foreground",
                  )}
                >
                  {outcomeText(task)}
                </div>
                <Details value={task} />
              </div>
            </li>
          ))}
        </ol>
      )}
    </Card>
  );
}

// ---- every task, raw, for engineers ----------------------------------------------------------

function AllTasks({ tasks }: { tasks: readonly BuildTask[] }) {
  const list = [...tasks].reverse();
  return (
    <details className="group mt-4 rounded-md border border-border bg-card">
      <summary className="cursor-pointer px-[18px] py-3 text-[13px] text-muted-foreground hover:text-foreground">
        {t("build.raw", { n: tasks.length })}
      </summary>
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
                <div>{workName(task.work)}</div>
                <div className="font-mono text-xs text-muted-foreground">
                  {task.work.kind === "policy-evaluation" ? task.work.fact : workId(task.work)}
                </div>
              </TableCell>
              <TableCell>
                <span className="inline-flex items-center gap-1.5 text-xs whitespace-nowrap">
                  <TaskMark state={task.status.state} />
                  {t(`task.${task.status.state}`)}
                </span>
              </TableCell>
              <TableCell className="text-right">
                <Details value={task} />
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </details>
  );
}

export function BuildView() {
  const build = useBuild();
  const tasks = useTasks();
  const error = build.error ?? tasks.error;
  if (error) return <Failure error={error} />;
  if (!build.data || !tasks.data) return <Loading />;
  const list = tasks.data.tasks;
  const events = taskEvents(build.data.lines);
  return (
    <>
      <PageHead title={t("nav.build")} lead={t("build.lead")} />
      <Now build={build.data} tasks={list} />
      <Failures tasks={list} />
      <div className="grid grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)] items-start gap-4">
        <Produced tasks={list} />
        <div>
          <Awaiting events={events} />
          <Activity events={events} tasks={list} />
        </div>
      </div>
      <AllTasks tasks={list} />
    </>
  );
}
