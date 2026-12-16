# Using your own data

What to set up before pointing the CLI at real databases, and what leaves your environment.

## Checklist

| Item | Do |
| --- | --- |
| Catalog store | A dedicated PostgreSQL database, with access limited like the sources themselves |
| Source accounts | A read-only account per source, limited to the data meant for analysis |
| Language model | A signed-in Claude Code or Codex CLI, set in `workspace.json` before the first `source register` |
| Languages | `languages` in `workspace.json`, also before the first `source register` |
| User policy | Check it with `semantic policy check`; a new catalog starts with `auto` |
| Model input | Decide whether value samples may reach the model; they do not by default |

## Catalog store

The store holds both catalogs: the registered sources, including their passwords, and the Semantic
Catalog's records. The CLI keeps source passwords out of its output, logs, and errors, but anyone
who can read the store database directly can read them. Restrict access to it as you would to the
sources.

The store user needs to create schemas and tables: the catalogs create them on first use.

## Source accounts

A query can read anything the source account can read, including the source's system catalogs. The
CLI accepts only a single read-only `SELECT`, but give each source a read-only account anyway, limited
to the data meant for analysis.

## Language model

Only the Semantic Catalog needs a language model: to build knowledge, to judge candidates under the
`auto` policy, and to translate. Querying does not.

| `adapter` | Runs | Authentication |
| --- | --- | --- |
| `claude` | `claude -p`, the Claude Code CLI | Its own sign-in; `model` must be a full model ID such as `claude-sonnet-5-5` |
| `codex` | `codex exec`, the Codex CLI | Its own sign-in |
| `command` | Any shell command that reads the prompt on standard input and writes the answer to standard output | Whatever the command does; `model` names the model it reaches |

For `command`, put the shell command under `"command"`. Every adapter needs `model`, and takes
`timeoutSeconds` for one answer (300 by default). The CLI holds no provider key; calls count
against the account the CLI is signed in to. A build makes model calls per table and per kind of
knowledge, so cost grows with the number of tables.

## What reaches the model

| Sent | Setting |
| --- | --- |
| Table and column names, types, and declared constraints | Always |
| Documents you register, such as a glossary | Always |
| Row counts, null ratios, and distinct counts over a sample | `modelInput.countStatistics`, on by default |
| Up to five distinct values per column | `modelInput.valueSamples`, off by default |

Query results are never sent to the model by the CLI; the Query Agent you run sees what it queries.

## Languages and the domain

A catalog's Semantic Catalog is called its **domain**: one per workspace. The domain is created by
the first command that uses the Semantic Catalog, usually the first `source register`. Its primary
language, which descriptions are recorded in, is fixed from then on. It is `primaryLanguage`, or the
first entry of `languages`; without either, English.

Readers of the other languages get translations: a read in another language queues texts, and
`semantic translate` translates them with the language model.

## workspace.json

`workspace init` writes the store settings. Add `semanticCatalog` before the first
`source register`:

```json
{
  "schema": "scalardb-analytics/workspace-configuration",
  "schemaVersion": "1",
  "catalogName": "analytics",
  "storeJdbcUrl": "jdbc:postgresql://localhost:5432/catalog",
  "storeUsername": "catalog_user",
  "storePasswordEnv": "CATALOG_PASSWORD",
  "semanticCatalog": {
    "languageModel": { "adapter": "claude", "model": "claude-sonnet-5-5" },
    "languages": ["en", "ja"],
    "modelInput": { "countStatistics": true, "valueSamples": false }
  }
}
```

## User policy

| Preset | Machine judgement confirms |
| --- | --- |
| `full-auto` | Every candidate |
| `auto` (default) | Candidates that deterministic checks fully support, and those a separate model call adopts; the rest go to review |
| `manual` | Nothing; every candidate goes to review |

```sh
scalardb-analytics semantic policy check --workspace ./workspace manual
scalardb-analytics semantic policy set --workspace ./workspace manual --reason "Review every Fact"
```
