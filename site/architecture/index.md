# Architecture

ScalarDB Analytics Labs is one command-line application. Each command runs the components it needs
in one process, and the catalogs keep their state in a PostgreSQL database you provide.

## Components

```mermaid
flowchart TB
  agent[Query Agent or person] --> app
  subgraph process[One CLI process]
    app[Application<br/>CLI, workspace, lifecycle]
    app --> sc[Semantic Catalog]
    app --> pc[Physical Catalog]
    app --> qe[Query Engine<br/>DuckDB]
    qe -->|read-only lookups| pc
    qe --> conn[Connectors]
  end
  sc --> store[(Catalog store<br/>PostgreSQL)]
  pc --> store
  conn --> sources[(PostgreSQL, MySQL sources)]
```

| Component | Owns | Page |
| --- | --- | --- |
| Application | CLI, workspace, startup and shutdown, distribution | [Application](./application.md) |
| Physical Catalog | Registered sources and their tables, columns, and types | [Physical Catalog](./physical-catalog.md) |
| Query Engine | SQL execution in embedded DuckDB, with Arrow results | [Query Engine](./query-engine.md) |
| Semantic Catalog | What the data means, how it was built, and who confirmed it | [Semantic Catalog](./semantic-catalog.md) |
| Connectors | Reading one kind of source; built in [scalardb-analytics-connectors](https://github.com/scalar-labs/scalardb-analytics-connectors) | — |

Rules that hold across them:

- The application composes the components; their logic stays in them.
- The two catalogs never call each other. The application retrieves each table's metadata once and
  passes it to both.
- SQL from a user or a model runs on a read-only connection that cannot reach catalog storage or
  administrative operations.
- Candidates, confirmed knowledge, physical schemas, and query results stay distinct: an agent never
  reads a candidate as confirmed, and query results never become catalog records.

## A query, end to end

```mermaid
sequenceDiagram
  participant C as Caller
  participant A as Application
  participant P as Physical Catalog
  participant Q as Query Engine
  participant S as Source
  C->>A: query --sql
  A->>P: start, resolve data sources
  A->>Q: start with one attachment per source
  Q->>P: resolve names and types
  Q->>S: read through the connector
  Q-->>A: Arrow stream
  A-->>C: JSON envelope, exit code
  A->>Q: close
  A->>P: close
```

## Repository layout

For contributors:

| Module | Language | Role |
| --- | --- | --- |
| `application` | Java | CLI, composition, distribution |
| `physical-catalog` | Java | Embeds the upstream catalog from `upstream/scalardb-analytics` |
| `query-engine`, `duckdb` | Java, C++ | Engine contract and its DuckDB implementation and extension |
| `semantic-catalog` | Java | Knowledge model, construction, and reads |
| `connector` | Java | Fetches the connectors distribution and binds its library |

Root Gradle builds everything, delegating native parts to their own build systems.

## Learn more

- [`docs/architecture.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/docs/architecture.md): ownership, flows, and boundaries in full.
- [`docs/design/`](https://github.com/scalar-labs/scalardb-analytics-labs/tree/main/docs/design): why the boundaries are where they are.
