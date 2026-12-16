# How does the Web UI talk with an AI agent?

## Current answer

The local workspace process runs agent sessions through an **agent adapter**, which `serve` selects
with `--agent`. An adapter starts an external agent host, passes it the person's messages one turn
at a time, and translates the host's output into the product's agent events. Two adapters exist:

- `claude` runs a locally installed, signed-in Claude Code as `claude -p` once per turn, with
  `stream-json` output, the distribution's Claude Code plugin, and its tools limited to the plugin's
  CLI wrapper and skills. No user, project, or local settings file and no MCP server is loaded, so
  none can add tools or approvals; managed settings still apply. Later turns resume the first turn's Claude Code session. An appended
  system prompt says only what the Web UI changes about the session: the CLI path, that the Web UI
  runs the watching build, and that the person may answer on the review screen.
- `command` runs a configured shell command once per turn, to connect another agent host. It reads
  the message on standard input, finds the workspace in `SCALARDB_ANALYTICS_WORKSPACE` and a stable
  conversation identifier in `SCALARDB_ANALYTICS_AGENT_CONVERSATION`, and writes the turn's events
  as JSON lines.

The Web UI reads only `scalardb-analytics/agent-event` objects, version 1, each with a `sequence`
number within its session and a `type`:

| Type | From | Fields |
| --- | --- | --- |
| `user-message` | Session | `text` |
| `text` | Adapter | `text` |
| `operation` | Adapter | `id`, `tool`, `command` |
| `operation-result` | Adapter | `id`, `output`, `failed` |
| `presentation` | Session | `presentation`, found in a `review-presentation` envelope in an operation's output |
| `turn-end` | Session | `outcome` (`completed`, `failed`, or `cancelled`), `message` |

A session keeps its events for the life of the process, and the Web UI reads them on from the last
`sequence` it saw. A session runs one turn at a time.

The agent is configured on `serve`, not in the workspace configuration.

## Rationale

- **The Query Agent stays external.** The adapter starts and talks to an agent host; it does not
  plan, prompt, or compose SQL. The agent uses the CLI through the Agent Skill, as it does outside
  the Web UI, so the product keeps one Query Agent interface (see
  [`../application.md`](../application.md#query-agents)).
- **The same shape as the language model of construction.** Construction reaches its model through
  interchangeable `claude`, `codex`, and `command` adapters. An agent host is reached the same way,
  so other hosts, or a model API driven by an adapter's own tool loop, can be added without
  changing the Web UI.
- **A product event schema decouples the screen from the host.** Adding a host adds one adapter,
  not a second rendering path in the Web UI.
- **Configuration on `serve` keeps the workspace format unchanged.** A new member in
  `workspace.json` would need a new `schemaVersion`, which a released CLI would refuse. Moving the
  agent into the workspace configuration is open until the configuration changes for another reason.

## Constraints

- The agent never answers for the semantics owner. When it registers a review presentation, the
  Web UI links to the review screen, where the person answers as themselves; the person may also
  answer in the conversation, as with the Agent Skill outside the Web UI. Until callers are
  authenticated, that the agent does not submit answers on its own rests on the Agent Skill and, for
  `claude`, on the tools it is allowed (see [`../application.md`](../application.md#callers-and-authority)).
- The agent gets no connection to Semantic Catalog storage: it reaches the catalog only through the
  CLI.

## Alternatives considered

- **An agent loop in the product, on a model API.** Rejected as the only option: it would make the
  product own planning and prompts. It remains possible as one adapter.
- **The Web UI reading Claude Code's output directly.** Rejected: it would tie the screen to one
  host's format.
