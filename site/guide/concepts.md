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
3. **Review** the candidates. As far as the user policy allows, machine judgement confirms what
   checks against the data or a separate call to the configured model judge sound. The model sends
   the rest to the semantics owner with review material: the evidence and a suggested answer.
4. **Ask**. The Query Agent reads confirmed knowledge, composes SQL, and runs it in the Query
   Engine.
5. **Feed back**. The agent registers knowledge it found missing, and corrections. A correction to a
   Fact is revised in the next build; building new knowledge from what was missing is planned.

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
| Domain | A catalog's Semantic Catalog, with its own policy and languages; workspaces that name the same catalog share it |
| Fact | One claim, such as "an order counts as a sale unless it is cancelled or returned" |
| Candidate | A Fact a build proposed and nobody has confirmed yet |
| Confirmed | Adopted by machine judgement or by the semantics owner's consent; adopted, not proven |
| Semantics owner's answers | Recorded as the person running the CLI. Callers are not authenticated yet, so anyone who can run the CLI on the workspace can answer; the Query Agent Skill tells the agent to record only your answers |
| Generator | The build step that proposes one kind of Fact |
| User policy | How much machine judgement may confirm: `full-auto` (everything), `auto` (the default: what checks or a model judge sound), or `manual` (nothing) |
| Fact Address | The point a Fact answers: an element (a table, column, or business term) and a predicate (what is said about it). Two confirmed Facts at one address are a conflict |
| Commit | One recorded change to the domain, such as a confirmation |
| Catalog Snapshot | The domain as of one commit; an agent reads one throughout a question |
| URN | The identifier of a snapshot, a Fact, or a Fact revision (a Fact as of one change), cited in answers |
| Semantics owner | The person accountable for what a domain's data means |

The agent cites the Catalog Snapshot and the Facts it used, so an answer can be traced to the
knowledge behind it.

URNs in a domain named `sales` look like this:

| Names | Example |
| --- | --- |
| A Catalog Snapshot | `urn:scalardb:analytics:sales:catalog-snapshot:3` |
| A table (dataset) | `urn:scalardb:analytics:sales:dataset:shop.public.orders` |
| A column (field) | `urn:scalardb:analytics:sales:field:shop.public.orders.amount` |
| A business concept (measure) | `urn:scalardb:analytics:sales:measure:ec-sales` |
| A Fact Address | `urn:scalardb:analytics:sales:fact-address:field:shop.public.orders.amount/meaning` |
| A Fact | `urn:scalardb:analytics:sales:fact:field:shop.public.orders.amount/meaning/1` |
| A Fact revision | `urn:scalardb:analytics:sales:fact-revision:field:shop.public.orders.amount/meaning/1@c2.32` |

Pass URNs as given. Their text helps a person read them, but programs must not parse them.

## Why a catalog, not a prompt

An agent could read a glossary directly. The catalog adds what a prompt cannot:

| A glossary in the prompt | The Semantic Catalog |
| --- | --- |
| Prose the agent interprets anew on every question | Facts tied to tables and columns, checked against the data |
| No record of who agreed to it | Each Fact confirmed by policy or by the semantics owner, with its evidence |
| Changes silently between questions | One Catalog Snapshot per question, cited with the answer |
| Gaps go unnoticed | The agent is instructed to report missing knowledge instead of guessing, and the report is recorded |

## What machine judgement can check

| Kind of knowledge | How it is checked |
| --- | --- |
| Keys declared by the source | Read from the schema |
| A column set is unique | A query over a sample of the table |
| Values of one column all appear in another, such as customer IDs | A query over samples of both tables |
| Meaning, such as which orders count as sales | Not checkable from data: inferred by the model from names and documents, then confirmed by a model call under `auto` or by the semantics owner |

## Limits to know

- Confirmed knowledge is adopted, not proven. Under `auto`, a model call can confirm without a person.
- Checks against the data run on a sample of each table (100,000 rows by default).
- The agent's behavior, such as citing, reporting gaps instead of guessing, and recording only your
  answers, comes from the packaged Query Agent Skill's instructions; citations are what the agent
  reports.
- There is no command to remove a registered source yet.
- Every registered source is attached when a query starts, so an unreachable source fails the query.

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
