# Changelog

All notable changes to this project are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project
uses calendar versioning in the form `YYYY.M.D`, the release date without zero padding.

## [Unreleased]

### Added

- Registration of a data source of any connector in the connectors distribution, such as
  Salesforce, by its connector name and connection options. `source register --file` takes them
  as JSON from a file or standard input and never shows the options the connector marks as secret.
  It replaces the `--type`, `--host`, `--port`, `--database`, `--user`,
  and password options, and `source list` and `source show` print the connector and its non-secret
  options in `schemaVersion` 2. `metadata list` reads namespaces, tables, and columns through the
  connector, gives each column's data source type, null when the connector could not read it, and
  lists what it could not read under `unreadable`, in `schemaVersion` 2. Sources registered by
  earlier versions stay readable.

### Fixed

- A Semantic Catalog build no longer fails when the language model writes malformed JSON, such as
  an unbalanced bracket: the `claude` and `codex` adapters hold the model to the form of each
  answer, and the command adapter gives its command that form in the
  `SCALARDB_ANALYTICS_ANSWER_SCHEMA` environment variable.

## [2026.11.24] - 2026-11-24

### Added

- `scalardb-analytics` CLI with versioned JSON output for an external Query Agent: workspace
  initialization against a PostgreSQL store, PostgreSQL and MySQL source registration, table
  metadata discovery, and read-only SQL queries with time limits, cancellation, unsafe-SQL
  rejection, and secret redaction.
- Semantic Catalog that a build infers from source metadata, data checks, registered documents,
  and a language model, reviewed through a user policy and a review queue, and read in any declared
  language.
- Query Agent Skill and a Claude Code plugin that deliver the agent workflows.
- Distribution archives for `osx_arm64`, `linux_amd64`, and `linux_arm64` that need only a Java 25
  runtime and include scalardb-analytics-connectors 0.1.0.

[Unreleased]: https://github.com/scalar-labs/scalardb-analytics-labs/compare/v2026.11.24...HEAD
[2026.11.24]: https://github.com/scalar-labs/scalardb-analytics-labs/releases/tag/v2026.11.24
