# Getting started

Install the CLI and run a first query.

## Requirements

- macOS on Apple silicon, or Linux on x86_64 or arm64
- Java 25 or later, through `JAVA_HOME` or `java` on `PATH`
- A PostgreSQL database for the catalog store

## 1. Install

Download the archive for your platform (`osx_arm64`, `linux_amd64`, or `linux_arm64`) from
[GitHub Releases](https://github.com/scalar-labs/scalardb-analytics-labs/releases):

```sh
gh release download v<version> --repo scalar-labs/scalardb-analytics-labs \
  --pattern 'scalardb-analytics-<version>-<platform>.tar.gz'
tar -xzf scalardb-analytics-<version>-<platform>.tar.gz
cd scalardb-analytics-<version>-<platform>
```

## 2. Create a workspace

A workspace points the CLI at its catalog store. The password is read from the named environment
variable and never written to disk.

```sh
export CATALOG_PASSWORD=...
bin/scalardb-analytics workspace init \
  --workspace ./analytics-workspace \
  --catalog analytics \
  --store-jdbc-url jdbc:postgresql://localhost:5432/catalog \
  --store-user catalog_user \
  --store-password-env CATALOG_PASSWORD
```

## 3. Run a query

```sh
bin/scalardb-analytics query --workspace ./analytics-workspace --sql "SELECT 1 AS answer"
```

```json
{
  "schema": "scalardb-analytics/query-result",
  "schemaVersion": "1",
  "fields": [{ "name": "answer", "type": "Int(32, true)", "nullable": true, "children": [] }],
  "rows": [[1]],
  "truncated": false
}
```

The output is abridged and pretty-printed; the CLI prints one line.

## Next steps

- [Quickstart runbook](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/examples/quickstart/README.md):
  register PostgreSQL and MySQL sources and join across them.
- [Agent-loop runbook](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/examples/agent-loop/README.md):
  have an AI agent build the Semantic Catalog and answer a business question.
