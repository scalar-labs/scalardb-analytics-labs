// The build as a person follows it: whether it works, what kind of work each task is, and what the
// finished tasks produced. Everything here is read from the build status and the task list.

import type { BuildLine, BuildStatus, BuildTask, BuildTaskEvent, BuildWork } from "./api";
import { isMessageKey, predicateName, t } from "./i18n";
import { useBuild, useTasks } from "./queries";

/**
 * What the build is doing. The watching build can be off, on with nothing to run, or on and
 * working through tasks; a task left running by a build that stopped is interrupted, not running.
 */
export type BuildActivity =
  | { state: "stopped"; queued: number; interrupted: BuildTask[] }
  | { state: "waiting" }
  | { state: "working"; current: BuildTask | null; queued: number };

export function buildActivity(build: BuildStatus, tasks: readonly BuildTask[]): BuildActivity {
  const created = tasks.filter((task) => task.status.state === "created");
  const running = tasks.filter((task) => task.status.state === "running");
  if (!build.running) {
    return { state: "stopped", queued: created.length + running.length, interrupted: running };
  }
  if (running.length === 0 && created.length === 0) return { state: "waiting" };
  return { state: "working", current: running[0] ?? null, queued: created.length };
}

/** The build's activity once both the build status and the task list have arrived. */
export function useBuildActivity(): BuildActivity | null {
  const build = useBuild();
  const tasks = useTasks();
  if (!build.data || !tasks.data) return null;
  return buildActivity(build.data, tasks.data.tasks);
}

/** The words for an activity, as a short status. */
export function activityLabel(activity: BuildActivity): string {
  switch (activity.state) {
    case "stopped":
      return t("build.stopped");
    case "waiting":
      return t("build.waiting");
    case "working":
      return activity.current
        ? t("build.workingOn", { work: workName(activity.current.work) })
        : t("build.startingNext");
    default: {
      const unreachable: never = activity;
      return unreachable;
    }
  }
}

// ---- kinds of work -------------------------------------------------------------------------

/** Where a kind of work gets what it records, in the order the build reaches them. */
export type WorkGroup = "schema" | "data" | "inference" | "decision" | "other";

export const WORK_GROUPS: readonly WorkGroup[] = [
  "schema",
  "data",
  "inference",
  "decision",
  "other",
];

const GENERATORS: Record<string, WorkGroup> = {
  "table-and-column-ingestion": "schema",
  "key-from-primary-key": "schema",
  "uniqueness-declaration-ingestion": "schema",
  "correspondence-from-foreign-key": "schema",
  "value-kind-from-source-type": "schema",
  "uniqueness-check": "data",
  "candidate-key-discovery": "data",
  "inclusion-discovery": "data",
  "set-relationship-check": "data",
  "row-meaning-inference": "inference",
  "field-meaning-inference": "inference",
  "concept-inference": "inference",
  "identifier-correspondence-inference": "inference",
  "analytical-semantics-inference": "inference",
};

const ORDER = [...Object.keys(GENERATORS), "policy-evaluation", "policy-re-evaluation"];

/** The work's identifier as the CLI names it: the Generator for a run, the kind otherwise. */
export function workId(work: BuildWork): string {
  return work.kind === "generator-run" ? work.generator : work.kind;
}

export function workGroup(work: BuildWork): WorkGroup {
  return work.kind === "generator-run" ? (GENERATORS[work.generator] ?? "other") : "decision";
}

/** The position of a kind of work in the build's order; unknown kinds come last. */
export function workOrder(id: string): number {
  const index = ORDER.indexOf(id);
  return index === -1 ? ORDER.length : index;
}

/** A kind of work's name for the reader; its identifier when the screen has no name for it. */
export function workName(work: BuildWork | string): string {
  const id = typeof work === "string" ? work : workId(work);
  const key = `work.${id}`;
  return isMessageKey(key) ? t(key) : id;
}

/** What a kind of work does, in one sentence; empty when the screen has no words for it. */
export function workAbout(id: string): string {
  const key = `work.${id}.about`;
  return isMessageKey(key) ? t(key) : "";
}

/** The Fact a policy evaluation concerns, as what is said about which element. */
export function factSubject(fact: string): { element: string; predicate: string } | null {
  const rest = fact.split(":fact:")[1];
  if (!rest) return null;
  const [address, predicate] = rest.split("/");
  if (!address || !predicate) return null;
  const element = address.slice(address.indexOf(":") + 1);
  return { element, predicate: predicate.split(";")[0] ?? predicate };
}

/** A task's subject in words: the Fact it evaluates, or nothing for a Generator run. */
export function taskSubject(task: BuildTask): string | null {
  if (task.work.kind !== "policy-evaluation") return null;
  const subject = factSubject(task.work.fact);
  return subject
    ? t("build.factOf", { predicate: predicateName(subject.predicate), element: subject.element })
    : task.work.fact;
}

/** What a succeeded task did, in words. */
export function outcomeText(task: BuildTask): string {
  const status = task.status;
  switch (status.state) {
    case "created":
      return t("build.outcome.created");
    case "running":
      return t("build.outcome.running");
    case "failed":
      return t("build.outcome.failed");
    case "succeeded":
      break;
    default: {
      const unreachable: never = status;
      return unreachable;
    }
  }
  const result = status.result;
  switch (result.outcome) {
    case "generated":
      return result.commit === null ? t("build.outcome.unchanged") : t("build.outcome.recorded");
    case "evaluated":
      return t("build.outcome.evaluated");
    case "evaluated-inline":
      return t("build.outcome.evaluatedInline");
    case "no-longer-awaiting":
      return t("build.outcome.noLongerAwaiting");
    case "superseded":
      return t("build.outcome.superseded", { task: result.followUp });
    case "re-evaluated":
      return t("build.outcome.reEvaluated", { n: result.evaluationTasks.length });
    default: {
      const unreachable: never = result;
      return unreachable;
    }
  }
}

// ---- what the finished work produced -------------------------------------------------------

/** One kind of work, with how its tasks went and what the succeeded ones produced. */
export type WorkSummary = {
  id: string;
  group: WorkGroup;
  done: number;
  failed: number;
  queued: number;
  /** Generator runs that recorded something, and those whose output changed nothing. */
  recorded: number;
  unchanged: number;
  /** What the Generator could not work out, once each, as the server worded it. */
  missingInputs: string[];
  /** Evaluations by the predicate evaluated, most first. */
  predicates: { predicate: string; count: number }[];
  /** Evaluations that recorded nothing, because the Fact moved on while the model ran. */
  setAside: number;
};

export function summarise(tasks: readonly BuildTask[]): WorkSummary[] {
  const summaries = new Map<string, WorkSummary>();
  const predicates = new Map<string, Map<string, number>>();
  const missing = new Map<string, Set<string>>();
  for (const task of tasks) {
    const id = workId(task.work);
    let summary = summaries.get(id);
    if (!summary) {
      summary = {
        id,
        group: workGroup(task.work),
        done: 0,
        failed: 0,
        queued: 0,
        recorded: 0,
        unchanged: 0,
        missingInputs: [],
        predicates: [],
        setAside: 0,
      };
      summaries.set(id, summary);
    }
    const status = task.status;
    if (status.state === "failed") summary.failed++;
    if (status.state === "created" || status.state === "running") summary.queued++;
    if (status.state !== "succeeded") continue;
    summary.done++;
    const result = status.result;
    if (result.outcome === "generated") {
      if (result.commit === null) summary.unchanged++;
      else summary.recorded++;
      const seen = missing.get(id) ?? new Set<string>();
      for (const input of result.missingInputs) seen.add(input);
      missing.set(id, seen);
    }
    if (result.outcome === "no-longer-awaiting" || result.outcome === "superseded") {
      summary.setAside++;
    }
    if (task.work.kind === "policy-evaluation") {
      const subject = factSubject(task.work.fact);
      if (subject) {
        const counts = predicates.get(id) ?? new Map<string, number>();
        counts.set(subject.predicate, (counts.get(subject.predicate) ?? 0) + 1);
        predicates.set(id, counts);
      }
    }
  }
  for (const summary of summaries.values()) {
    summary.missingInputs = [...(missing.get(summary.id) ?? [])];
    summary.predicates = [...(predicates.get(summary.id) ?? [])]
      .map(([predicate, count]) => ({ predicate, count }))
      .sort((a, b) => b.count - a.count);
  }
  return [...summaries.values()].sort((a, b) => workOrder(a.id) - workOrder(b.id));
}

// ---- the watching build's lines ------------------------------------------------------------

export function isTaskEvent(output: Record<string, unknown>): output is BuildTaskEvent {
  return output.schema === "scalardb-analytics/build-task-event";
}

export function taskEvents(lines: readonly BuildLine[]): BuildTaskEvent[] {
  return lines.map((line) => line.output).filter(isTaskEvent);
}

/** The errors the watching build printed, such as another process already running the build. */
export function buildErrors(lines: readonly BuildLine[]): { code: string; message: string }[] {
  return lines
    .map((line) => line.output)
    .filter((output) => output.schema === "scalardb-analytics/error")
    .map((output) => ({ code: String(output.code ?? ""), message: String(output.message ?? "") }));
}
