# Physical Catalog

The Physical Catalog records the registered data sources and what their tables contain, so the
Query Engine can bind names and types without connecting to every source first. It records
structure, never business meaning.

## Inside the process

The catalog is the upstream `scalardb-analytics` catalog, started in the application process with
no network listener. Two callers reach it through different doors:

```mermaid
flowchart LR
  app[Application use cases] -->|typed operations:<br/>create, register, resolve, list| pc[PhysicalCatalog]
  ext[DuckDB extension] -->|read-only lookups| pc
  pc --> store[(Catalog store)]
```

Administrative operations are reachable only from the application, never from SQL.

## Registration

`source register` connects to the source, resolves its schema, and records each table's columns
and types. Registration is always explicit: starting the application never creates a catalog or a
source.

## Credentials

The catalog stores source passwords, and the boundary keeps them inside:

- responses leave with credential fields removed;
- failures leave with only their codes;
- only the application's own connection resolution returns a password, and it hands it to the
  Query Engine as a bound parameter, never as SQL text.

## Learn more

- [`docs/physical-catalog.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/docs/physical-catalog.md)
