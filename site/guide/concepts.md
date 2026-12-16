# Concepts

## The problem

A schema says what tables and columns exist, not what they mean. An AI agent that composes SQL from
the schema alone writes queries that run and return wrong answers:

- counting cancelled orders as sales;
- missing that `SATO@example.com` and `sato@example.com` are the same customer;
- joining a customer to many purchase rows and counting each order several times.

ScalarDB Analytics Labs gives the agent the knowledge it needs, and a person the means to confirm
it.

## The cycle

```mermaid
flowchart TB
  sources[(Data sources)]
  docs[Documents]
  owner([Semantics owner])
  sources -->|1. register| pc[Physical Catalog]
  sources -->|1. register| sc[Semantic Catalog]
  docs --> sc
  sc <-->|2. build, 3. review| owner
  sc -->|4. confirmed knowledge| agent[Query Agent]
  agent -->|4. SQL| qe[Query Engine]
  pc --> qe
  qe -->|reads| sources
  agent -.->|5. missing knowledge| sc
```

1. **Register** data sources. The Physical Catalog records their tables, and the Semantic Catalog
   receives the same metadata.
2. **Build** knowledge. The Semantic Catalog infers candidates from metadata, data, documents, and a
   language model.
3. **Review** the candidates. Machine judgement confirms what checks against the data support, as
   far as the user policy allows, and the semantics owner decides the rest.
4. **Ask**. The Query Agent reads confirmed knowledge, composes SQL, and runs it in the Query
   Engine.
5. **Feed back**. Knowledge the agent found missing becomes input to the next build.

## Parts

| Part | What it is |
| --- | --- |
| Workspace | A directory holding `workspace.json`, which points to one catalog in the catalog store |
| Catalog store | A PostgreSQL database you provide, holding the catalogs |
| Data source | A registered PostgreSQL or MySQL database, addressed in SQL as `source.namespace.table` |
| Physical Catalog | The registered sources and their tables, columns, and types |
| Query Engine | DuckDB, embedded in the CLI, which reads the sources where they are |
| Semantic Catalog | What the data means, as candidates, confirmed knowledge, and the reasons for both |
| Query Agent | An external AI agent that drives the CLI through the packaged Query Agent Skill |

## Semantic Catalog terms

| Term | Meaning |
| --- | --- |
| Domain | A catalog's Semantic Catalog; one per workspace, with its own policy, languages, and owner |
| Fact | One claim, such as "an order counts as a sale unless it is cancelled or returned" |
| Candidate | A Fact a build proposed and nobody has confirmed yet |
| Confirmed | Adopted by machine judgement or by the semantics owner's consent |
| Generator | The build step that proposes one kind of Fact |
| User policy | How much machine judgement may confirm: `full-auto` (everything), `auto` (the default: what checks or a model judge sound), or `manual` (nothing) |
| Commit | One recorded change to the domain, such as a confirmation |
| Catalog Snapshot | The domain as of one commit; an agent reads one throughout a question |
| URN | The identifier of a snapshot, a Fact, or a Fact revision (a Fact as of one change), cited in answers |
| Semantics owner | The person accountable for what a domain's data means |

The agent cites the Catalog Snapshot and the Facts it used, so an answer can be traced to the
knowledge behind it.

## Why a catalog, not a prompt

An agent could read a glossary directly. The catalog adds what a prompt cannot:

| A glossary in the prompt | The Semantic Catalog |
| --- | --- |
| Prose the agent interprets anew on every question | Facts tied to tables and columns, checked against the data |
| No record of who agreed to it | Each Fact confirmed by policy or by the semantics owner, with its evidence |
| Changes silently between questions | One Catalog Snapshot per question, cited with the answer |
| Gaps go unnoticed | The agent reports missing knowledge, which feeds the next build |

## How a command runs

Each command is one process. It opens the workspace, does its work, and exits; there is no server
to run. Results go to standard output as versioned JSON.

```console
$ scalardb-analytics version
{"schema":"scalardb-analytics/version","schemaVersion":"1","productVersion":"2026.11.24"}
```

## Learn more

- [Architecture](../architecture/): how the parts are built.
- [`docs/semantic-catalog.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/docs/semantic-catalog.md):
  the Semantic Catalog's full model.
