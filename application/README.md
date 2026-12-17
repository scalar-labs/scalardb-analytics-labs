# Application module

This Java module is the product composition root and owns the user-facing application lifecycle.
It provides the machine-readable CLI and `ApplicationRuntime`, which starts the embedded Physical
Catalog, then starts the Query Engine with the catalog registered into its extension and the
catalog's data sources attached, in dependency order. It will later assemble the Semantic Catalog,
DuckDB extensions, and connector artifacts into the distributed application.

The module does not own the domain logic of those components. The Query Agent is also outside the
module; the application will provide only its CLI-facing Agent Skill.

The source packages expose the same ownership boundaries as the runtime flow:

- `application` owns process composition, shared runtime lifecycle, and classified application
  failures.
- `application.workspace` owns workspace validation, persistence, and initialization consistency.
- `application.cli` composes picocli and owns the shared machine-readable output contract.
- `application.metadata` owns table metadata retrieval, and `application.construction` owns what
  the Semantic Catalog's build tasks run with and running them.
- `application.cli.workspace`, `.catalog`, `.query`, and `.semantic` contain the command adapters
  for their respective use cases. Command implementations remain package-local behind small
  command-tree factories; only the composition surfaces cross package boundaries, such as the
  build command that takes interrupts.

Dependencies point from the CLI adapters toward the workspace and application runtime. The
workspace opens the runtime without exposing its persisted password or Physical Catalog settings.
This structure is intended to keep changes to one command family locally reviewable without
splitting each individual command into a separate layer or module.

See [`../docs/architecture.md`](../docs/architecture.md) for component ownership and the
representative query flow.

## Standalone CLI

Every state-bearing command uses an initialized workspace. `workspace init` writes
`workspace.json`, which binds the directory to exactly one Physical Catalog catalog. The file stores
the catalog store JDBC URL, optional user, and the name of the environment variable holding the
store password; it never stores the password. Treat the workspace as trusted operator-managed
configuration. The CLI refuses symbolic-link or group/other-writable workspace configuration,
creates new configuration with private permissions on POSIX file systems, and rejects JDBC URLs
that embed usernames or passwords.

Every command that uses a workspace takes it from `--workspace`, or, when the option is omitted, from
the `SCALARDB_ANALYTICS_WORKSPACE` environment variable. With neither, the command fails with
`INVALID_WORKSPACE`.

```console
scalardb-analytics workspace init \
  --workspace ./analytics-workspace \
  --catalog analytics \
  --store-jdbc-url jdbc:postgresql://localhost:5432/catalog \
  --store-user catalog_user \
  --store-password-env CATALOG_PASSWORD
```

`workspace.json` may also set the workspace's Semantic Catalog settings under `semanticCatalog`.
`workspace init` writes none of them, and an unset one takes its default:

| Key | Default | Meaning |
| --- | --- | --- |
| `sampleSize` | `100000` | The most rows construction-run SQL reads of a sampled table, at most `10000000` |
| `constructionQueryTimeLimitSeconds` | `60` | How long one construction-run query may take, at most `86400` |
| `languageModel` | none | The language model the build tasks and translations call; `semantic build` and `semantic translate` need it |
| `modelInput` | see below | Which data reads reach the language model |
| `languages` | `["en"]` | The languages the domain's readers use, such as `["ja", "en"]`, `["zh-Hant"]`, or `["pt-BR", "en"]`; a business term has one name per language. Each is a BCP 47 language tag in its canonical form, so `EN` or `zh-hant` is rejected; the accepted forms are in [`../docs/semantic-catalog/languages.md`](../docs/semantic-catalog/languages.md#declared-languages) |
| `primaryLanguage` | the first of `languages` | The primary one of `languages`, and the language the domain records every description in. It cannot change once the domain exists; an operation on a domain created with another primary language fails with `RECORDING_LANGUAGE_CHANGED` |

`languageModel` names the adapter that reaches the model and the concrete model it uses (see
[`../docs/semantic-catalog/generators.md`](../docs/semantic-catalog/generators.md#reaching-a-language-model)):

| `adapter` | Other keys |
| --- | --- |
| `claude` | `model`, a model ID starting with `claude-` that is not an alias |
| `codex` | `model`, passed to `codex exec -m` |
| `command` | `command`, run with `sh -c`, reading the prompt on stdin and writing the answer to stdout; `model`, the identity of the model it reaches |

Each also takes `timeoutSeconds`, how long one answer may take, `300` by default:

```json
"semanticCatalog": {
  "languageModel": { "adapter": "claude", "model": "claude-sonnet-5-5" }
}
```

`modelInput` decides which data reads meaning inference passes to the model (see
[`../docs/semantic-catalog/generators.md`](../docs/semantic-catalog/generators.md#input-passed-to-external-models)).
A withheld read is not made and is listed among the build task's missing inputs:

| Key | Default | Meaning |
| --- | --- | --- |
| `countStatistics` | `true` | Row count, and each column's null ratio and distinct count, over the sample |
| `valueSamples` | `false` | Up to five distinct values of each column, over the sample |

Register, inspect, and query sources. A source is registered by the name of the Connector that reads
it and the connection options that Connector accepts, given as a JSON object in a file
(`--file FILE`) or on standard input (`--file -`). Every option takes its value in the JSON, the
secret ones included, as a JSON string, integer, or boolean, as the Connector declares. The CLI
resolves no references to environment variables or files. To keep a secret out of files, build the
JSON with it on the way to standard input, for example with `jq`, which also escapes values such as
a PEM private key correctly. Registration refuses an option the Connector does not accept, a
missing required option, and a value of the wrong type, without quoting the value, then opens the
source once and is refused if it cannot be read. Secret values never appear in any output.

```console
jq -n --arg password "$WAREHOUSE_PASSWORD" \
  '{connector: "postgresql",
    options: {host: "localhost", port: 5432, database: "warehouse", user: "reader",
              password: $password}}' |
  scalardb-analytics source register --workspace ./analytics-workspace --name warehouse --file -

jq -n --arg password "$CRM_PASSWORD" \
  '{connector: "mysql",
    options: {host: "localhost", port: 3306, user: "reader", password: $password,
              tinyint1_as_boolean: true}}' |
  scalardb-analytics source register --workspace ./analytics-workspace --name crm --file -

jq -n --arg secret "$SALESFORCE_CLIENT_SECRET" --arg token "$SALESFORCE_REFRESH_TOKEN" \
  '{connector: "salesforce",
    options: {login_url: "https://login.salesforce.com", auth_flow: "refresh_token",
              client_id: "<consumer key>", client_secret: $secret, refresh_token: $token}}' |
  scalardb-analytics source register --workspace ./analytics-workspace --name sales --file -

scalardb-analytics source list --workspace ./analytics-workspace
scalardb-analytics source show --workspace ./analytics-workspace warehouse
scalardb-analytics metadata list --workspace ./analytics-workspace --source warehouse
scalardb-analytics metadata retrieve --workspace ./analytics-workspace --source warehouse
scalardb-analytics query \
  --workspace ./analytics-workspace \
  --time-limit-seconds 30 \
  --sql 'SELECT * FROM warehouse.public.orders LIMIT 10'
```

The options each Connector accepts, and which of them are secret, are in the connectors
distribution's static information. `source list` and `source show` print the Connector and the
options that are not secret. `metadata list` reads the namespaces, tables, and columns through the
Connector, and lists what it could not read under `unreadable`.

Registering a source also retrieves the table metadata of its tables, the ones its Connector lists,
through the source's connector and passes it to the Semantic Catalog; the `tableMetadata` member of the output
says what the Semantic Catalog recorded for each table. `metadata retrieve` runs the retrieval again
for a registered source.
See [`../docs/application.md`](../docs/application.md#table-metadata-retrieval).

Registration creates Semantic Catalog build tasks; `semantic build` runs them:

```console
scalardb-analytics semantic build --workspace ./analytics-workspace
scalardb-analytics semantic build --workspace ./analytics-workspace --watch
```

It prints one `scalardb-analytics/build-task-event` line per finished build task, with the task,
its result or failure reason, and `awaitingReview`, the number of items awaiting review once it
finished, and then one `scalardb-analytics/build-run` line with the tasks a stopped run had left
`running` and returned to `created` (`reset`) and the numbers that `succeeded` and `failed`. A failed
task is reported, not a command failure. Without `--watch` it returns once no created task remains;
with `--watch` it keeps picking up new tasks until interrupted: the first `SIGINT` stops it after
the current task, and a second stops the process at once. Only one process runs the workspace's
build tasks at a time; another fails at once with `BUILD_RUN_IN_PROGRESS`. Without
`semanticCatalog.languageModel` it fails with `LANGUAGE_MODEL_NOT_CONFIGURED` before running any
task.

`semantic document register` registers a document the semantics owner wrote, such as a glossary,
which meaning inference reads and can cite:

```console
scalardb-analytics semantic document register --workspace ./analytics-workspace glossary.md
scalardb-analytics semantic document register --workspace ./analytics-workspace \
  --resource <inputResource> glossary.md
```

It prints one `scalardb-analytics/document-registration` line with `recorded`, the document's
`inputResource`, and its latest `inputObservation`. Without `--resource` it registers a new document;
pass the `inputResource` it printed to register a changed version of the same document. Unchanged
text records nothing and prints `recorded: false`. A `--resource` that names no document fails with
`DOCUMENT_REGISTRATION_FAILED`. A new observation creates a concept-inference and an
identifier-correspondence-inference build task for the tables the document names and an
analytical-semantics-inference build task, which proposes the Measures, calendars,
classifications, and business terms the document defines; the next build tasks of meaning inference also read it.

The other `semantic` commands make one Semantic Catalog read or operation each (see
[`../docs/semantic-catalog/public-api.md`](../docs/semantic-catalog/public-api.md)) and print one
JSON line. Reads take `--snapshot <catalogSnapshot>` to read at that Catalog Snapshot, the latest
commit otherwise, and return the `catalogSnapshot` they read; `--unconfirmed` adds unconfirmed
knowledge to the confirmed knowledge they return by default.

`read`, `knowledge`, `fact`, and `review` take `--language TAG`, a language the domain declares,
for a reader of that language (see
[`../docs/semantic-catalog/languages.md`](../docs/semantic-catalog/languages.md#reading-in-a-language)).
Their fields stay the same, with original text only, and the output adds `language`,
`recordingLanguage`, and `texts`: for each URN in the result whose record holds text, its
`originals` by key with either `"status": "translated"` and the `translation`, or
`"status": "pending"`. A read that found pending texts queues them, and `semantic translate`
translates them. In the recording language `texts` is empty. With `--term`, `elements` takes `--language TAG` to match only that language's
names. A language the domain does not declare is `INVALID_REQUEST`.

| Command | Schema | Does |
| --- | --- | --- |
| `semantic read [--source S [--namespace N [--table T]]] [--recursive]` | `semantic-read` | Reads along the hierarchy: a position with its children and counts, or every table unit below it |
| `semantic elements [--kind K] [--parent URN] [--term TEXT [--language TAG]]` | `semantic-elements` | Finds elements by kind, parent, or a business term's written form |
| `semantic knowledge --element URN [--predicate P]` or `--file FILE` | `semantic-knowledge` | Requests one predicate or every predicate of an element, or a JSON batch `{"requests": [...]}` that can name edges by kind and ends |
| `semantic fact URN` | `semantic-fact` | Retrieves a Fact Revision's content, or a Fact's latest revision at the point |
| `semantic review [position] [--kind K] [--element URN] [--fact-address URN]` | `semantic-review` | Retrieves the review list, grouped per table, with each item's review material |
| `semantic present --kind K --fact URN... [--to PERSON] --context TEXT` | `review-presentation` | Registers that Facts were presented for a judgement and prints the `presentation` number |
| `semantic answer --file FILE` | `answer-submission` | Submits answers `{"answers": [{"fact", "type", "wording", "presentation", ...}]}` in one commit |
| `semantic select --fact-address URN --fact URN --passed-over URN... --wording TEXT` | `conflict-resolution` | Resolves a conflict |
| `semantic feedback --content TEXT --context TEXT [--purpose P] [--related-fact URN...]` | `usage-feedback` | Registers usage feedback, such as missing knowledge met while composing a query |
| `semantic tasks [--task N] [--state S]` | `build-tasks` | Lists build tasks with their state, triggers, and results |
| `semantic resume N` | `build-task` | Returns a failed build task to `created` |
| `semantic translate` | `translation-run` | Translates the queued texts with the workspace's language model, apart from build tasks, and lists the `translated` and `failed` ones by `logRecord` and `language`; a failed one stays queued for the next run. It waits while another process translates |
| `semantic policy check PRESET` / `policy set PRESET --reason TEXT` | `policy-check` / `policy-version` | Checks or sets the user policy version (`full-auto`, `auto`, or `manual`, with `--count-declared-unenforced`) |
| `semantic languages` | `semantic-languages` | Shows the domain's declared languages and its primary one |

`--file -` reads the JSON input from standard input. Until callers are authenticated, the person
running the CLI is the principal behind every operation: the deciding party of answers and
conflict resolutions, whose authority-check reference is `unauthenticated-local-user`, and the
registrant of feedback (see [`../docs/application.md`](../docs/application.md#callers-and-authority)).
Failures are classified as `INVALID_REQUEST`; `NOT_FOUND` when `fact`, `present`, or `tasks --task`
names a Fact, Fact Revision, or task that does not exist at the point; `SEMANTIC_CATALOG_REJECTED`
when the Semantic Catalog refuses the request, with its reason, including any other unknown URN;
`SEMANTIC_CATALOG_UNAVAILABLE` when its store cannot be reached; and `RECORDING_LANGUAGE_CHANGED`
when the primary language differs from the domain's recording language.

`query` accepts exactly one of `--sql`, `--file`, or `--stdin`. Successful commands and classified
operational failures write versioned JSON to stdout and return exit code `0` or `1`, respectively.
Invalid command usage returns exit code `2` through picocli. `SIGINT` cancels an active query.

The distribution packages Query Agent Skill v1 at `skills/query-agent-v1/SKILL.md`, and the
application jar carries the same file at `META-INF/scalardb-analytics/skills/query-agent-v1/SKILL.md`.
It covers building and reviewing the Semantic Catalog with its semantics owner and answering a
question with SQL composed from confirmed knowledge, cited by Catalog Snapshot and Fact Revisions
(see [`../docs/application.md`](../docs/application.md#query-agents)).
[`../examples/agent-loop/`](../examples/agent-loop/README.md) runs both workflows on sample data.

The distribution also carries a Claude Code plugin at `plugins/scalardb-analytics`, which bundles the
same skill. Start Claude Code with `claude --plugin-dir <distribution>/plugins/scalardb-analytics`
and `SCALARDB_ANALYTICS_WORKSPACE` exported, and drive the workflows with
`/scalardb-analytics:setup`, `/scalardb-analytics:build`, `/scalardb-analytics:ask <question>`, and
`/scalardb-analytics:status`. The plugin's `bin/scalardb-analytics` runs the distribution's CLI with
its arguments unchanged. `/scalardb-analytics:build` runs the watching build in the background and
watches its output with Claude Code's `Monitor` tool through `bin/review-notifications`, so a build
event that raises the number of items awaiting review wakes the agent.

## Web UI

`serve` keeps one foreground process with the workspace open and serves the Web UI on
`127.0.0.1` until interrupted. It prints one `scalardb-analytics/serve` line with the `url` to
open:

```console
scalardb-analytics serve --workspace ./analytics-workspace
scalardb-analytics serve --workspace ./analytics-workspace --port 0 --agent none
```

The Web UI shows the catalog along its hierarchy with each element's knowledge, the build tasks,
and the review list with each item's review material. It starts and stops a watching build inside
the process, takes the semantics owner's answers and conflict choices, and runs queries. Each of
these runs the same CLI command and shows its envelope, and every answer is recorded as the person
running `serve` (see [`../docs/design/web-ui-transport.md`](../docs/design/web-ui-transport.md)).
`--port` defaults to `7466`; `0` picks a free port.

A pane beside every screen talks with an AI agent, selected with `--agent` (see
[`../docs/design/web-ui-agent-adapter.md`](../docs/design/web-ui-agent-adapter.md)):

| `--agent` | Agent |
| --- | --- |
| `claude` (default) | A signed-in `claude` on `PATH`, run with the distribution's plugin and without your Claude Code settings files or MCP servers; `--agent-model` picks its model and `--agent-plugin-dir` the plugin outside the distribution |
| `command` | The shell command `--agent-command`, run once per turn: it reads the message on stdin and writes `scalardb-analytics/agent-event` JSON lines |
| `none` | No agent pane |

When the agent registers a review presentation, the conversation links to the review screen, where
the person answers as themselves.
