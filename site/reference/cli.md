# CLI

```text
scalardb-analytics <command> [options]
```

## Common behavior

| Item | Behavior |
| --- | --- |
| Workspace | `--workspace DIR`, or the `SCALARDB_ANALYTICS_WORKSPACE` environment variable |
| Output | One versioned JSON envelope per line on standard output |
| Exit code | `0` success, `1` classified failure (an `error` envelope), `2` invalid usage (a usage message on standard error) |
| Secrets | Passwords come from an environment variable or standard input, never from arguments, and never appear in output |
| `--file -` | `semantic` commands read their JSON input from standard input; `query` uses `--stdin` instead |

Every envelope names its schema and version:

```json
{"schema":"scalardb-analytics/error","schemaVersion":"1","executionId":"...","code":"INVALID_QUERY","message":"Only a single read-only SELECT query is allowed."}
```

## Workspace

### `workspace init`

Creates a workspace and its catalog in a PostgreSQL store.

```sh
scalardb-analytics workspace init --workspace ./workspace --catalog analytics \
  --store-jdbc-url jdbc:postgresql://localhost:5432/catalog \
  --store-user catalog_user --store-password-env CATALOG_PASSWORD
```

Later commands need the store password in the named variable. The URL must not embed credentials.
The store user must be able to create schemas and tables; see
[Using your own data](../guide/your-own-data.md#catalog-store).

### Semantic Catalog settings

Set under `semanticCatalog` in `workspace.json`:

| Key | Default | Meaning |
| --- | --- | --- |
| `languageModel` | none | `{"adapter": "claude" \| "codex" \| "command", "model": ...}`; required by `semantic build` and `semantic translate`. See [Language model](../guide/your-own-data.md#language-model) |
| `languages` | `["en"]` | The languages the domain's readers use, as BCP 47 tags |
| `primaryLanguage` | first of `languages` | The language descriptions are recorded in; fixed once the domain is created by the first `source register` or `semantic` command |
| `modelInput` | `{"countStatistics": true, "valueSamples": false}` | Whether sample statistics and up to five values per column reach the model |
| `sampleSize` | `100000` | The most rows a data check reads from a table |
| `constructionQueryTimeLimitSeconds` | `60` | The time limit of one data-check query |

```json
"semanticCatalog": {
  "languageModel": { "adapter": "claude", "model": "claude-sonnet-5-5" },
  "languages": ["ja", "en"]
}
```

## Sources and metadata

| Command | Does |
| --- | --- |
| `source register --name N --type postgresql\|mysql --host H --port P --database D --user U (--password-env VAR \| --password-stdin)` | Registers a source and retrieves its table metadata. Use a read-only account |
| `source list` | Lists registered sources |
| `source show NAME` | Shows one source, without its password |
| `metadata list --source NAME` | Lists namespaces, tables, and columns; see the [example output](../tutorials/cross-source-query.md#_4-look-at-the-tables) |
| `metadata retrieve --source NAME` | Retrieves table metadata again after the source changed |

## Query

```sh
scalardb-analytics query --workspace ./workspace --sql 'SELECT * FROM warehouse.public.orders LIMIT 10'
scalardb-analytics query --workspace ./workspace --file query.sql
echo 'SELECT 1' | scalardb-analytics query --workspace ./workspace --stdin
```

| Option | Meaning |
| --- | --- |
| `--sql`, `--file`, `--stdin` | Exactly one, giving a single read-only `SELECT` |
| `--time-limit-seconds N` | Stops the query after `N` seconds |

The result carries Arrow types in `fields`, such as `Int(32, true)` for a signed 32-bit integer, and
at most 1,000 rows, with `truncated` set when more exist. Dates and times are ISO-8601 strings.
`Ctrl-C` cancels a running query.

## Semantic Catalog

### Build and review

| Command | Does |
| --- | --- |
| `semantic document register FILE [--resource R]` | Registers a document, such as a glossary, for the build to read and cite. To register a new version of the same document, pass the `inputResource` an earlier registration printed |
| `semantic build [--watch]` | Runs the pending build tasks and returns; `--watch` keeps running new ones until `Ctrl-C`, which stops after the current task (a second `Ctrl-C` stops at once). Interrupted tasks run again next time |
| `semantic tasks [--task N] [--state S]` | Lists build tasks |
| `semantic resume N` | Retries a failed build task |
| `semantic review` | Lists the items awaiting review, with their review material |
| `semantic present --kind K --fact URN... --context TEXT` | Records that items were presented for judgement |
| `semantic answer --file FILE` | Submits consent, rejection, or corrections |
| `semantic select --fact-address URN --fact URN --passed-over URN... --wording TEXT` | Resolves a conflict |
| `semantic policy check PRESET` | Shows the current policy and what switching to `PRESET` would change |
| `semantic policy set PRESET --reason TEXT` | Sets the user policy: `full-auto`, `auto` (default), or `manual`; see [User policy](../guide/your-own-data.md#user-policy) |

### Review by hand

The agent normally does this. By hand:

1. `semantic review` lists the items awaiting review, each with its Fact URN and evidence.
2. `semantic present --kind confirmation --fact <urn>... --context "..."` records what you were shown,
   and prints a `presentation` number. It is optional; an answer that cites it records what you
   judged.
3. `semantic answer --file answers.json` records the answers:

```json
{"answers": [
  {"fact": "<fact-urn>", "type": "consent", "wording": "OK", "presentation": 1},
  {"fact": "<fact-urn>", "type": "rejection", "wording": "Returns are not sales", "presentation": 1}
]}
```

| `type` | Meaning |
| --- | --- |
| `consent` | Confirm the candidate |
| `rejection` | Reject it |
| `correction` | Reject it; `wording` says what is right, and `contextSummary` summarizes what you were shown |
| `unknown` | You cannot judge it |

An answer to a retirement proposal also needs `"transition": "retire"`.

When two confirmed Facts give different values at one Fact Address, such as two definitions of the
same measure, `semantic review` lists a conflict. Present it with `--kind conflict` and keep one with
`semantic select --fact-address <address> --fact <kept> --passed-over <other> --wording "<why>"`. The build proposes retiring a confirmed Fact when its basis changes, such as a dropped column; review
lists such proposals, and you present them with `--kind retirement`.

### Read

Reads return the `catalogSnapshot` they read. Pass it as `--snapshot` to keep reading the same
state, and `--language TAG` to read in another declared language.

| Command | Does |
| --- | --- |
| `semantic read [--source S [--namespace N [--table T]]] [--recursive]` | Browses sources and tables with their knowledge |
| `semantic elements [--kind K] [--term TEXT]` | Finds elements: tables, columns, and business concepts such as a measure |
| `semantic knowledge --element URN [--predicate P]` | Reads what is known about an element, or one predicate (kind of statement) of it |
| `semantic fact URN` | Shows a Fact with its checks, dependencies, and who confirmed it |
| `semantic feedback --content TEXT --context TEXT [--related-fact URN...]` | Registers missing knowledge or a correction. With a related Fact, the next `semantic build` revises it; otherwise it is recorded, and building from it is planned |
| `semantic translate` | Translates the texts that reads in other languages queued; run it after such reads |
| `semantic languages` | Shows the domain's languages |

## Error codes

| Code | Cause |
| --- | --- |
| `INVALID_WORKSPACE` | No workspace given, or it is not valid |
| `MISSING_CREDENTIAL` | The store password's variable is not set |
| `ALREADY_EXISTS` | The catalog already exists in the store |
| `DATA_SOURCE_UNREACHABLE` | A source cannot be reached with the given settings |
| `INVALID_QUERY` | The SQL is not a single read-only `SELECT` |
| `EXECUTION_FAILED` | The query failed, for example on a missing table |
| `RESOURCE_LIMIT_EXCEEDED` | The query exceeded its time limit |
| `LANGUAGE_MODEL_NOT_CONFIGURED` | `semantic build` needs `languageModel` |
| `BUILD_RUN_IN_PROGRESS` | Another process is running the build |
| `NOT_FOUND`, `INVALID_REQUEST`, `SEMANTIC_CATALOG_REJECTED` | A `semantic` request named something unknown or was refused |

See [`application/README.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/application/README.md#standalone-cli)
for every option and envelope.
