# Application

The application is what you run. It turns a command into a lifecycle: open the workspace, start the
components the command needs, do the work, and shut them down.

## Workspace

A workspace is the state one command works on:

| Part | Where |
| --- | --- |
| Configuration and credential references | `workspace.json` in the workspace directory |
| Physical Catalog and Semantic Catalog records | The catalog store, a PostgreSQL database |

Passwords are never written to the workspace: `workspace.json` names the environment variable that
holds the store password. Several processes can open one workspace at once; each component keeps
its writes serializable in the store.

## Lifecycle

```mermaid
flowchart TB
  open[Open workspace] --> pc[Start Physical Catalog] --> lib[Initialize connector library]
  lib --> qe[Start Query Engine, attach sources] --> run[Run command] --> close[Close engine, library, catalog]
```

Components start in dependency order and stop in reverse.

## Interfaces

| Consumer | Interface |
| --- | --- |
| Scripts, CI | Non-interactive CLI with versioned JSON |
| Query Agent | The same CLI, guided by the packaged Query Agent Skill and Claude Code plugin |
| Semantics owner | The same CLI, for review and answers |

There is no agent-specific API: a person and an agent call the same operations.

## Isolation

One process does not mean one set of privileges:

- User and model SQL runs on a restricted engine connection that reads only registered data.
- The Semantic Catalog's data checks use a separate entry point that reads only the tables a build
  task declares, through a sample and within time and size limits.
- Credentials never appear in output, logs, or errors.

## Learn more

- [`docs/application.md`](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/docs/application.md)
