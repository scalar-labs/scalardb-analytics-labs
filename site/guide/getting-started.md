# Getting started

This guide installs the distribution and runs a first query through a
workspace.

## Install the distribution

Download the archive for your platform from
[GitHub Releases](https://github.com/scalar-labs/scalardb-analytics-labs/releases):
`scalardb-analytics-<version>-<platform>.tar.gz`, where the platform is
`osx_arm64`, `linux_amd64`, or `linux_arm64`. An archive runs only on its
platform. With the `gh` CLI:

```console
gh release download v<version> --repo scalar-labs/scalardb-analytics-labs \
  --pattern 'scalardb-analytics-<version>-<platform>.tar.gz'
tar -xzf scalardb-analytics-<version>-<platform>.tar.gz
cd scalardb-analytics-<version>-<platform>
```

The distribution needs only a Java 25 or later runtime, selected through
`JAVA_HOME` or the `java` command on `PATH`. What the archive contains is in
[Get the distribution](../README.md#get-the-distribution).

## Initialize a workspace

A workspace binds a directory to one Physical Catalog catalog, whose store is a
database you provide. The named environment variable supplies the store
password, which is not written to the workspace:

```console
bin/scalardb-analytics workspace init \
  --workspace ./analytics-workspace \
  --catalog analytics \
  --store-jdbc-url jdbc:postgresql://localhost:5432/catalog \
  --store-user catalog_user \
  --store-password-env CATALOG_PASSWORD
```

## Run a query

```console
bin/scalardb-analytics query \
  --workspace ./analytics-workspace \
  --sql "SELECT 1 AS answer"
```

The command returns a versioned JSON envelope:

```json
{"schema":"scalardb-analytics/query-result","schemaVersion":"1","executionId":"...","fields":[{"name":"answer","type":"Int(32, true)","nullable":true,"children":[]}],"rows":[[1]],"truncated":false}
```

Registered data sources are addressed as `source.namespace.table`.

## Next steps

- Register sample PostgreSQL and MySQL sources and query across them:
  [Quickstart runbook](../examples/quickstart/README.md).
- Have an AI agent build the Semantic Catalog and answer a business question
  with cited SQL: [Agent-loop runbook](../examples/agent-loop/README.md).
- Look up source registration, metadata discovery, SQL input modes, time
  limits, and the Query Agent Skill: [CLI](../application/README.md#standalone-cli).
