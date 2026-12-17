# Getting started

Install the CLI, connect it to a catalog store, and run a first query.

ScalarDB Analytics is Scalar's analytics product for querying data across databases. ScalarDB
Analytics Labs builds its next architecture as one command-line application. The archive includes
everything it needs; nothing else from ScalarDB is installed.

## Requirements

| For | You need |
| --- | --- |
| Running the CLI | macOS on Apple silicon, or Linux on x86_64 or arm64, with Java 25 or later through `JAVA_HOME` or `java` on `PATH` |
| The catalog store | A PostgreSQL database and a user that can create schemas and tables in it, such as its owner |
| Building the Semantic Catalog (not needed to query) | A signed-in [Claude Code](https://claude.com/claude-code) or Codex CLI; see [Using your own data](./your-own-data.md#language-model) |

The catalog store keeps the catalogs: the registered sources and what the Semantic Catalog knows.
It can be an empty database; the CLI creates what it needs on first use.

## 1. Install

Download the archive for your platform (`osx_arm64`, `linux_amd64`, or `linux_arm64`) from
[GitHub Releases](https://github.com/scalar-labs/scalardb-analytics-labs/releases). The
[changelog](../changelog.md) lists the versions. With the `gh` CLI:

```sh
gh release download v2026.11.24 --repo scalar-labs/scalardb-analytics-labs \
  --pattern 'scalardb-analytics-2026.11.24-linux_amd64.tar.gz'
tar -xzf scalardb-analytics-2026.11.24-linux_amd64.tar.gz
cd scalardb-analytics-2026.11.24-linux_amd64
```

The archive contains everything else, including DuckDB and the connectors.

## 2. Create a workspace

A workspace is a directory holding `workspace.json`, which names the catalog store and one catalog
in it. The store password is read from the environment variable you name and never written to the
workspace.

```sh
export CATALOG_PASSWORD=...
bin/scalardb-analytics workspace init \
  --workspace ./analytics-workspace \
  --catalog analytics \
  --store-jdbc-url jdbc:postgresql://localhost:5432/catalog \
  --store-user catalog_user \
  --store-password-env CATALOG_PASSWORD
```

| Option | Meaning |
| --- | --- |
| `--catalog` | A name for this catalog; one store can hold several. It does not appear in SQL |
| `--store-jdbc-url` | The catalog store database, without credentials |

## 3. Run a query

```sh
bin/scalardb-analytics query --workspace ./analytics-workspace --sql "SELECT 1 AS answer"
```

```json
{
  "schema": "scalardb-analytics/query-result",
  "schemaVersion": "1",
  "executionId": "...",
  "fields": [{ "name": "answer", "type": "Int(32, true)", "nullable": true, "children": [] }],
  "rows": [[1]],
  "truncated": false
}
```

The CLI prints this on one line. `executionId` identifies the run, and error envelopes carry it too. `schemaVersion` is the version of
the output format. This query reads no data source yet; the tutorials register some.

::: warning Before registering your own sources
The first `source register` fixes the Semantic Catalog's primary language. Read
[Using your own data](./your-own-data.md) before registering real databases.
:::

## Next steps

- [Concepts](./concepts.md): what the product is made of and how its parts work together.
- [Query across sources](../tutorials/cross-source-query.md): register PostgreSQL and MySQL
  sources and join them.
- [Answer with the Semantic Catalog](../tutorials/agent-loop.md): have an AI agent build the
  catalog and answer a business question.
- [Using your own data](./your-own-data.md): what to set up before pointing the CLI at real
  databases.
