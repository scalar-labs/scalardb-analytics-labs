# Query Engine

The Query Engine is DuckDB, embedded in the application. It runs SQL across the registered sources
and returns an Apache Arrow stream.

## Sources

Each registered source is attached once, when the engine starts, as a DuckDB database named after
it. SQL addresses its tables as `source.namespace.table`.

```mermaid
flowchart LR
  app[Application] -->|one attachment per source| qe[DuckDB]
  qe --> ext[Connectors extension] --> c1[PostgreSQL connector]
  ext --> c2[MySQL connector]
```

Every source is read through a connector from the connectors distribution, so a new kind of source
is added as a connector, not in the engine.

## What SQL can do

| Allowed | Rejected |
| --- | --- |
| A single read-only `SELECT` | Writes and other statements (`INVALID_QUERY`) |
| Joins across attached sources | Attaching sources after start |
| | Functions that run SQL given as a value, such as `query` |
| | Installing or auto-loading extensions at run time |

A query can read anything the source account can read, so give each source a read-only account
limited to the data meant for analysis.

## Results and errors

- The engine returns the Arrow schema and record batches; it has no value model of its own.
- The CLI turns them into JSON: at most 1,000 rows, with `truncated` when more exist.
- Errors are typed and redacted; DuckDB diagnostics, which can quote SQL or connection details, do
  not cross the boundary.

## Learn more

- [`docs/query-engine.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/docs/query-engine.md)
