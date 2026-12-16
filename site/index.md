---
layout: home

hero:
  name: ScalarDB Analytics Labs
  text: Let AI agents answer questions across your data sources, correctly
  tagline: An analytics application that queries data sources such as PostgreSQL and MySQL where they are, and builds a Semantic Catalog of what the data means, so that an AI agent composes queries that return the right answer rather than ones that merely run.
  actions:
    - theme: brand
      text: Get started
      link: /guide/getting-started
    - theme: alt
      text: Agent-loop runbook
      link: /examples/agent-loop/README
    - theme: alt
      text: Developer documentation
      link: /docs/README

features:
  - title: Meaning, not only schema
    details: The Semantic Catalog records what a row represents, which identifiers denote the same customer across sources, and whether a join multiplies rows. A build infers this from source metadata, checks against the data, registered documents, and a language model, and the agent reads it in any declared language.
    link: /docs/semantic-catalog
  - title: People judge instead of writing
    details: Each piece of inferred knowledge arrives as a candidate with its rationale. A user policy lets machine judgement adopt what the signals support and routes the rest to a review queue, so the owner of the data's meaning decides rather than documents.
    link: /examples/agent-loop/README
  - title: Query the data where it lives
    details: SQL across registered PostgreSQL and MySQL sources runs in an embedded DuckDB engine, one process per command with no service to run. Results come back as versioned JSON that an AI agent drives through the packaged Query Agent Skill.
    link: /guide/getting-started
---
