// The serve process's JSON API. Catalog reads and operations return the CLI's own envelopes, so
// these types follow the CLI output; each describes only the members the Web UI reads.

export class ApiError extends Error {
  constructor(
    readonly code: string,
    message: string,
  ) {
    super(message);
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * Calls the API and checks that the answer is the envelope of the expected schema. The schema
 * check is the boundary: past it, the envelope is read as the CLI documents it.
 */
export async function api<T>(
  schema: string,
  method: "GET" | "POST",
  path: string,
  body?: unknown,
): Promise<T> {
  const init: RequestInit = { method };
  if (body !== undefined) {
    init.headers = { "Content-Type": "application/json" };
    init.body = JSON.stringify(body);
  }
  const response = await fetch(path, init);
  const json: unknown = await response.json();
  if (!isRecord(json)) throw new ApiError("INVALID_RESPONSE", "The server answered without JSON.");
  if (json.schema === "scalardb-analytics/error" || !response.ok) {
    throw new ApiError(String(json.code ?? response.status), String(json.message ?? ""));
  }
  if (json.schema !== `scalardb-analytics/${schema}`) {
    throw new ApiError("INVALID_RESPONSE", `Expected ${schema}, got ${String(json.schema)}.`);
  }
  return json as T;
}

export function query(parameters: Record<string, string | undefined>): string {
  const search = new URLSearchParams();
  for (const [name, value] of Object.entries(parameters)) {
    if (value !== undefined && value !== "") search.append(name, value);
  }
  const text = search.toString();
  return text ? `?${text}` : "";
}

// ---- Semantic Catalog ----------------------------------------------------------------------

export type Counts = { confirmed: number; awaitingReview: number; missingCorePredicates: number };

export type FactRevision = {
  urn: string;
  fact: string;
  factAddress: string;
  value: unknown;
  state: string;
  confirmationPath: "MACHINE_JUDGEMENT" | "HUMAN_CONSENT" | null;
  checks: { method: string; items: unknown; result: string; finding: string | null }[];
  provenance: unknown;
  event: { commit: number };
};

export type RevisionContent = { revision: FactRevision };

export type Knowledge =
  | { status: "selected"; fact: RevisionContent }
  | { status: "conflict"; eligible: RevisionContent[]; selected: RevisionContent | null }
  | { status: "awaiting-judgement"; candidates: { fact: string; state: string }[] }
  | { status: "missing-knowledge"; rejectedOrRetired: unknown[] };

export type AtAddress = {
  factAddress: string;
  predicate: string;
  language: string | null;
  scopeDescription: string | null;
  knowledge: Knowledge;
};

export type ElementKnowledge = {
  element: { element: string; kind: string; parent: string | null };
  physicalCatalogReference: string | null;
  predicates: {
    addresses: AtAddress[];
    missing: { element: string; predicate: string; language: string | null }[];
  };
};

export type TableUnit = {
  dataset: ElementKnowledge;
  fields: ElementKnowledge[];
  measures: ElementKnowledge[];
  correspondences: ElementKnowledge[];
};

export type TableLevel = {
  registration: string;
  namespace: string;
  table: string;
  canonical: string;
  counts: Counts;
  unit: TableUnit | null;
};
export type NamespaceLevel = {
  registration: string;
  namespace: string;
  counts: Counts;
  tables: TableLevel[];
};
export type DataSourceLevel = {
  registration: string;
  counts: Counts;
  namespaces: NamespaceLevel[];
};
export type RootLevel = {
  counts: Counts;
  dataSources: DataSourceLevel[];
  domainWide: ElementKnowledge[];
};

export type SemanticRead<L> = { catalogSnapshot: string; level: L };

export type ReviewMaterial = {
  question?: string;
  uncertain?: string;
  evidenceFor?: string[];
  evidenceAgainst?: string[];
  suggestedAnswer?: string;
  suggestionReasons?: string[];
};

export type Evaluation = {
  logRecord: string;
  record: { reason: string; evaluator: { reviewMaterial?: ReviewMaterial | null } };
};

export type Target = {
  element: string;
  elementKind: string;
  factAddress: string;
  predicate: string;
  scopeDescription: string | null;
};

export type ReviewItem =
  | {
      item: "candidate";
      target: Target;
      fact: RevisionContent;
      evaluation: Evaluation;
      premiseItems: string[];
      needArose: number;
    }
  | {
      item: "retirement";
      target: Target;
      fact: RevisionContent;
      evaluation: Evaluation;
      needArose: number;
    }
  | {
      item: "conflict";
      target: Target;
      eligible: RevisionContent[];
      selected: RevisionContent | null;
      needArose: number;
    };

export type Review = {
  catalogSnapshot: string;
  groups: { table: string | null; items: ReviewItem[] }[];
};

/** What a build task does: evaluate one Fact, re-evaluate every candidate, or run a Generator. */
export type BuildWork =
  | { kind: "policy-evaluation"; fact: string }
  | { kind: "policy-re-evaluation" }
  | { kind: "generator-run"; generator: string };

/** What a succeeded build task did, by its outcome. */
export type BuildResult =
  | { outcome: "evaluated"; commit: number; modelVersion: unknown }
  | { outcome: "evaluated-inline"; commit: number }
  | { outcome: "no-longer-awaiting" }
  | { outcome: "superseded"; followUp: number }
  | {
      outcome: "re-evaluated";
      policyVersion: string;
      commit: number | null;
      evaluationTasks: number[];
    }
  | {
      outcome: "generated";
      generatorVersion: string;
      commit: number | null;
      missingInputs: string[];
    };

export type BuildTask = {
  number: number;
  work: BuildWork;
  triggers: string[];
  status:
    | { state: "created" }
    | { state: "running" }
    | { state: "succeeded"; result: BuildResult }
    | { state: "failed"; reason: string };
};

/** One line the watching build printed: a finished task, an error, or another envelope. */
export type BuildLine = { sequence: number; output: Record<string, unknown> };

/** A finished task, with the domain's items awaiting review once it finished. */
export type BuildTaskEvent = {
  schema: "scalardb-analytics/build-task-event";
  task: BuildTask;
  awaitingReview: number;
};

export type BuildStatus = {
  running: boolean;
  exitCode: number | null;
  sequence: number;
  lines: BuildLine[];
};

/** A registered data source: its connector and the options whose values are not secret. */
export type Source = { name: string; connector: string; options: Record<string, unknown> };

export type QueryResult = {
  fields: { name: string; type: string }[];
  rows: unknown[][];
  truncated: boolean;
};

export type WorkspaceInfo = { workspace: string; agent: Record<string, string> | null };

// ---- agent sessions --------------------------------------------------------------------------

export type AgentEvent = { sequence: number } & (
  | { type: "user-message"; text: string }
  | { type: "text"; text: string }
  | { type: "operation"; id: string; tool: string; command: string }
  | { type: "operation-result"; id: string; output: string; failed: boolean }
  | { type: "presentation"; presentation: number }
  | { type: "turn-end"; outcome: "completed" | "failed" | "cancelled"; message: string | null }
);

export type AgentEvents = { running: boolean; events: AgentEvent[] };
