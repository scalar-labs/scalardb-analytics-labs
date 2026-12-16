# Semantic Catalog

The Semantic Catalog records what the data means, and the evidence for it, so an agent can combine
data from different sources correctly. It turns the semantics owner's work from writing that
knowledge into judging candidates that come with their reasons.

## What it records

| Layer | Answers | Examples |
| --- | --- | --- |
| Data semantics | What does the data represent, and how can it be combined? | Row meaning, keys, which IDs denote the same customer, whether a join multiplies rows |
| Analytical semantics | How is a business quantity computed? | Measures such as sales, filter conditions, the date that places an order in a month |

Knowledge is recorded per claim. Each claim is a **Fact**, and every change to how a Fact is
treated is appended to one log per domain. A **Catalog Snapshot** is the catalog as of one commit
in that log.

## How knowledge is built

```mermaid
flowchart TB
  input[Source metadata, documents, feedback] --> tasks[Build tasks]
  tasks --> gen[Generators propose candidates<br/>with data checks and a language model]
  gen --> policy{User policy}
  policy -->|checks or a model settle it| machine[Machine judgement]
  policy -->|needs a person| review[Review by the semantics owner]
  machine --> confirmed[Confirmed]
  review --> confirmed
  confirmed --> snapshot[Catalog Snapshot]
  confirmed -->|enables further| tasks
```

- **Generators** each propose one kind of knowledge and never confirm it.
- **The user policy** (`full-auto`, `auto`, or `manual`) sets how much machine judgement may
  confirm. Under `auto`, a separate model weighs what deterministic checks do not settle.
- **Confirmed** means adopted, not proven: each Fact keeps its checks, sources, and who consented.

## How knowledge is read

1. The agent fixes one Catalog Snapshot for the whole question.
2. It finds elements and requests knowledge, receiving the confirmed Fact with its evidence, or a
   status of missing, awaiting judgement, or in conflict.
3. It cites the snapshot and Facts with its answer.
4. Missing knowledge and corrections go back as feedback. Feedback about a Fact leads the next build
   to revise it; building new knowledge from other feedback is planned.

## Boundaries

- It never runs SQL or returns rows; data checks go through the application.
- Its storage is unreachable from user or model SQL.
- A catalog has one domain, and domains do not yet refer to each other. A domain declares the
  languages its readers use, and texts reach other languages as translations.

## Learn more

- [`docs/semantic-catalog.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/docs/semantic-catalog.md) and the documents under
  [`docs/semantic-catalog/`](https://github.com/scalar-labs/scalardb-analytics-labs/tree/main/docs/semantic-catalog)
