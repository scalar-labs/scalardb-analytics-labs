---
layout: home

hero:
  name: ScalarDB Analytics Labs
  text: Query data sources with SQL from one command-line application
  tagline: A non-interactive CLI runs SQL across registered data sources with an embedded DuckDB Query Engine, returns versioned JSON, and keeps a Semantic Catalog of what the data means for an external Query Agent.
  actions:
    - theme: brand
      text: Get started
      link: /guide/getting-started
    - theme: alt
      text: Quickstart runbook
      link: /examples/quickstart/README
    - theme: alt
      text: Developer documentation
      link: /docs/README

features:
  - title: One process per command
    details: Each command runs in one process with no background service, and needs only a Java 25 runtime. DuckDB and its extensions ship inside the distribution.
    link: /guide/getting-started
  - title: Machine-readable CLI
    details: Commands return versioned JSON envelopes, so an external Query Agent can drive the CLI through the packaged Query Agent Skill.
    link: /application/README#standalone-cli
  - title: Semantic Catalog
    details: An AI agent builds the catalog's knowledge of the data, has it reviewed, and answers business questions with cited SQL.
    link: /examples/agent-loop/README
---
