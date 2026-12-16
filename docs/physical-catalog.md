# Physical Catalog

The Physical Catalog records which source databases are registered as logical data sources and what
their schemas contain, so that a Query Engine can bind names and types without first connecting to
each source. It holds only what query planning, execution, and browsing need, plus what it needs to
manage the versions they use. ScalarDB Analytics does not reimplement it: the application embeds the
existing catalog from the public `scalardb-analytics` repository and owns only the boundary around
it. That boundary decides who may call the catalog, keeps source credentials inside it, and ties its
lifetime to the application process.

## Embedding

The `physical-catalog` module starts the upstream catalog inside the application process. It
assembles the upstream store, use-case, and gRPC service implementations without the upstream
server application, so the catalog opens no network listener. The service implementations are
bound to an in-process gRPC server. Every caller in the process uses the upstream service contracts
unchanged, so labs does not duplicate the catalog data model.

Catalog state lives in a ScalarDB store, which is the source of truth. The embedded catalog applies
the upstream schema migration when it starts and keeps no state of its own. Another process
attached to the same store therefore sees the same catalog. The application supplies the store's
JDBC settings through `PhysicalCatalogSettings`; files such as `application.properties` in the
classpath or working directory are ignored.

The embedded catalog runs with upstream authentication disabled and the upstream no-op
authorization. Every call carries one fixed application identity, because only code in this process
can reach the catalog.

## Callers

Two kinds of caller reach the catalog, and they get different surfaces:

```text
application use cases --typed operations--> PhysicalCatalog --in-process gRPC--> upstream services
DuckDB extension --host ABI--> NativeCatalogProvider --callSerialized--> (read-only methods only)
```

- **Application code** uses the typed `PhysicalCatalog` operations: create a catalog, register a
  data source by its Connector name and connection options, and resolve registered data sources.
  Registration records the options without connecting to the source; the application checks them
  against the Connector first (see [Registrations](#registrations)).
- **The DuckDB extension** reaches the catalog through the host ABI described in
  [`query-engine.md`](query-engine.md#catalog-host). The application registers the catalog's
  `callSerialized` entry point as the extension's catalog provider. That entry point accepts only
  read-only methods: health, catalog, data source, namespace, and table lookups. Administrative
  operations therefore stay unreachable from SQL.

## Registrations

A data source is registered as a `DataSourceRegistration`: the name of the Connector that reads it
and the connection options that Connector accepts, checked against its static information. The
catalog does not interpret the options; the Connector owns their meaning. Each value has the form
the static information declares for its option, text, a 64-bit integer, or a boolean, and becomes
text only where it is handed to the connector API, which takes every value as text. An option the
static information marks as secret is kept as a `Secret`; the Connectors declare every secret option
as text. `DataSourceDescriptor`, which listing and lookup return, carries the Connector name and
only the options that are not secret.

The upstream catalog records only provider types it has a codec and a schema resolver for, so it
cannot record a registration of most Connectors, Salesforce included. Registrations are therefore
kept in a labs table of the same store, `scalardb_analytics_labs.connector_data_sources`, which
`PhysicalCatalog.start` creates through ScalarDB SQL when it is missing. When the catalog is rebuilt
on the upstream catalog components, where registrations are kept is decided again. The table holds
the Connector name and the options as JSON, each as a string, number, or boolean of its form, with
the secret options in their own column, and options are read back into their forms as soon as they
are read; a stored value without a form is reported as unreadable. Like the upstream catalog, which keeps source
passwords in its provider payloads, it stores secret values as they are. A registration records no
tables: the tables of a data source are the ones its Connector lists.

The PostgreSQL and MySQL sources that released versions registered stay in the upstream catalog,
and lookups read them as registrations of the `postgresql` and `mysql` Connectors, with the options
those versions opened the Connector with. A MySQL registration's database is not carried, because
the Connector reads the whole server, and it reads `tinyint(1)` as `Boolean`. A name is registered
once across both stores.

## Credentials

The upstream catalog stores each provider payload, including the source password, and returns the
payload in every data source, namespace, and table message. Upstream error messages and logs can
also quote it. The boundary handles this in one place, at the edge of the in-process server:

- Every response leaves with the credential fields removed from every provider payload, at any
  nesting depth.
- Every failure leaves with only its gRPC code and upstream error code. Descriptions and error
  metadata are dropped.
- Catalog logging is disabled.
- `Secret` never renders its value, and `PhysicalCatalogException` carries fixed messages and no
  upstream cause.

The labs registration table is never reachable through the in-process server, so no serialized
call returns its options. Only `PhysicalCatalog.resolveRegistration` returns a registered data
source's secret options. It reads the labs table, and the upstream catalog through the upstream use
case, rather than the in-process gRPC server, so no serialized call can reach it.
`ApplicationRuntime` resolves every data source of a catalog there when it starts the Query Engine,
and hands each registration to the connector path, which passes the secret to
DuckDB as a bound parameter and never writes it into SQL text; see
[`query-engine.md`](query-engine.md#source-attachment-and-the-connector-path).

## Failure and lifecycle

`PhysicalCatalog.start` fails with a typed initialization error if the store cannot be opened or
migrated. Typed operations report closed `PhysicalCatalogError` variants. `callSerialized` never
throws for call failures; every failure becomes a serialized `google.rpc.Status`.

Catalog work runs on the catalog's own threads:

- A serialized call returns `DEADLINE_EXCEEDED` to its caller once
  `PhysicalCatalogSettings.serializedCallTimeout` elapses (10 seconds by default), even if the store
  has not answered. A DuckDB thread therefore never waits longer than that for one catalog call.
- Typed operations wait for the store without a labs deadline.
- Closing the catalog fails later calls as unavailable.

`ApplicationRuntime` starts the catalog first. It starts at most one Query Engine, for one catalog
and with the data sources registered in it at that moment, and closes the engine before the
catalog, so the extension can never call a stopped catalog. Between the two it shuts down the
connector API library it owns, after the engine that uses it has closed. Every state-bearing CLI invocation
loads one workspace configuration, starts this runtime against its catalog store, and exits after
the requested operation.

## Catalog model

**[Planned]** This section describes the target model, which is not implemented yet. Today, the
embedded catalog offers the operations under [Callers](#callers), and keeps registrations as
described under [Registrations](#registrations).

The catalog provides catalog and data-source registration, listing, lookup, and unregistration;
retrieval of the table metadata of registered tables; versioned persistence of the parts of that
metadata used for planning; a resource identifier for each table; name resolution for Query Engines,
including from a resource identifier to the current table name; and change notifications from
registration and re-retrieval. The application drives retrieval and hands the same metadata to the
Semantic Catalog; see [`application.md`](application.md#table-metadata-retrieval).

The catalog's model is owned by the upstream repository. Every change below, including migrating its
persisted schema, is made upstream, and this repository takes it in by updating the submodule; see
[`design/physical-catalog-source-boundary.md`](design/physical-catalog-source-boundary.md) for when
that boundary should change. In the target composition, registration and re-retrieval obtain table
metadata through the connector's metadata retrieval rather than the upstream `schema-resolver`. The
connector reads the source's own catalog and returns source types and Analytics types, and the
catalog stores the parts used for planning and execution without reinterpreting them. `DataType` and
`ColumnSchema` become able to hold structured types (`ARRAY`, `MAP`, `STRUCT`) and extension-encoded
types, and the gRPC `ColumnSchema.type` becomes a structured message. Every source type has a
connector, so no other component produces table metadata.

A connector returns each table in two layers: **source metadata**, what it read in a shape only that
connector defines, and **table metadata**, the source-independent subset it derives from the source
metadata. The Physical Catalog is built from the table metadata; the Semantic Catalog takes the
source metadata as its input. The table metadata items are divided so that no source declaration is
copied where nothing uses it:

| Item | Physical Catalog | Semantic Catalog |
| --- | --- | --- |
| Catalog, namespace, table name, and table kind | Persisted; used for name resolution | In the source metadata |
| Column name, ordinal, nullability, and source type | Persisted; used for planning and for showing unsupported columns | In the source metadata |
| Column Analytics type, or unsupported | Persisted; used for planning | Not an input |
| Constraints (primary keys, unique constraints and indexes, foreign keys, CHECK constraints) | Not persisted | In the source metadata |
| Source-side identifier | Not persisted | In the source metadata |
| Source schema version | Not persisted | Not recorded; it changes on non-schema events, so it cannot detect a change |
| Completeness, missing items, and "does not exist" | Persisted; used to avoid inferring deletions from missing information | "Does not exist" is an observation |
| "Not retrieved" | Not made a version; reported in the change notification | Not received |
| Retrieval information and content digest | Persisted with the version; used for version management | Kept as a derived record |
| Source metadata schema (the JSON Schema the connector publishes for its source metadata, from the connector library's static information) | Not persisted | Kept once per schema; the derived record names it by digest |

Until the Physical Catalog keeps the table metadata it is built from, the Semantic Catalog also
keeps each version's whole table metadata in its derived record.

Query Engines do not use constraints, so their absence from the Physical Catalog changes neither
planning nor execution. Users and Query Agents who need keys and constraints get them from the
Semantic Catalog. Collation, character set, and comments are needed by the Semantic Catalog to judge
correspondences and propose meanings, but they are not yet items of table metadata.

A **resource identifier** points to one registered table. The catalog issues one per combination of
data-source registration, namespace, and table name, and keeps it until an administrator removes
that table's or source's registration. A column is the pair of a resource identifier and a column
name. The catalog never judges table identity; whether a table was renamed or replaced is a Semantic
Catalog Fact.
[`design/physical-catalog-resource-identifier.md`](design/physical-catalog-resource-identifier.md)
records why identity is by name.

| Change at the source | In the Physical Catalog |
| --- | --- |
| Table renamed | The old name's identifier gets a "does not exist" version. The new name gets a new identifier when a user registers it |
| Dropped and re-created under the same name | Same identifier. A source that returns source-side identifiers produces a new version; one that does not produces none if columns and constraints are also unchanged |
| Dropped | A "does not exist" version. A table later created under the name is a new version of the same identifier |

A **table metadata version** is a monotonically increasing generation per resource identifier. A new
version is created when the content digest differs from the current version's, or when the
connector, its version, the library version, the ADBC driver, its version, or the fixed settings in
the retrieval information differ, because any of those can change Analytics types for the same
source. A change of retrieval time alone updates the time of last confirmation. Digests are compared
only between metadata from the same library MAJOR.MINOR. A different library version always makes a
new version, so a library or connector update passes every table to the Semantic Catalog once, and
the Semantic Catalog records only a derived record where the source metadata did not change. "Not
retrieved" metadata is never a version, so missing privileges or a transient failure cannot remove
columns used for planning. Incomplete metadata is a version, and the catalog infers no deletion from
a missing item.

A **change notification**, returned per table by each retrieval, carries the resource identifier,
the source, namespace, and table name, the previous and new versions, and a state of new, changed,
does not exist, not retrieved, or unchanged.

Analytics types are persisted in a normalized relational form in the ScalarDB store, with the type
category, nesting, sharing, and references visible in the schema;
[`design/physical-catalog-type-persistence.md`](design/physical-catalog-type-persistence.md) records
the shape. The structure of Analytics types themselves is defined by the connectors' [Analytics type
model](https://github.com/scalar-labs/scalardb-analytics-connectors/blob/main/docs/analytics-types.md).

## Ownership

The catalog is authoritative for the physical schemas and Analytics types used for planning and
execution and does not depend on the Semantic Catalog. **[Planned]** A new version becomes new
Semantic Catalog input, never a direct change to a confirmed Fact. Creating a catalog or data source
is an explicit administrative operation; startup, extension loading, and `ATTACH` never create one.
Administrative operations and query-time name resolution use the same catalog use cases.

The catalog does not own:

- business meaning, Facts, candidates, validation results, provenance, or human decisions;
- persistence of source declarations that planning does not use, such as constraints and source-side
  identifiers;
- judging table identity;
- Query Agent discovery or SQL generation;
- reading data rows or executing queries;
- pushdown decisions, which connectors make against current source and session facts rather than the
  catalog's older observation;
- access-policy evaluation or enforcement for a principal; or
- new per-source Java implementations of source-specific behavior.

## Source boundary

The catalog source is the pinned `upstream/scalardb-analytics` submodule. The root build includes
its Gradle build and depends on the catalog modules as projects. The build records the source
revision, the resolved ScalarDB builds, and their licenses in
`META-INF/scalardb-analytics-labs/physical-catalog.properties`.

The decisions behind this shape are recorded in:

- [`design/physical-catalog-hosting.md`](design/physical-catalog-hosting.md)
- [`design/physical-catalog-source-boundary.md`](design/physical-catalog-source-boundary.md)
