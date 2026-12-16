# How does the Web UI reach the application services?

## Current answer

`scalardb-analytics serve` runs the local workspace profile as one foreground process on
`127.0.0.1`. It serves the Web UI's static files and a JSON API over HTTP. Each catalog read or
operation of the API runs the same CLI command in process, against the served workspace, and returns
that command's versioned envelope unchanged: `GET /api/semantic/review` returns what
`semantic review` prints, and a classified failure returns the CLI's error envelope with an HTTP
status that matches its code. A `GET` takes the command's options from its query string, a `POST`
from the members of its JSON object body, and a command that reads a JSON file, such as
`semantic answer`, takes the body as that file. A request cannot set `--workspace` or `--file`, and
its values reach the command only as values: each option is passed with its value in one argument,
a positional argument follows the end of options, and no argument names a file of arguments.

The API adds only what the Web UI needs beyond single commands: starting and stopping a watching
build inside the process, and agent sessions (see
[`web-ui-agent-adapter.md`](web-ui-agent-adapter.md)).

The server answers only requests addressed to its own loopback host and port, so a page reached
through DNS rebinding is refused, and accepts a write only as JSON from its own origin, which a page
of another origin cannot send without a preflight the server never grants. No page of another site
may frame it, so none can lure the owner into answering through an overlay.

**[Planned]** The versioned protobuf contract over gRPC, with its REST mapping, replaces this API as
the Web UI's contract (see [`../application.md`](../application.md#interfaces)).

## Rationale

The Web UI must observe the same operations, states, and errors as the CLI, and own no state
transitions. Running the CLI command gives that by construction: the option parsing, validation,
error classification, and envelopes are the CLI's, and the Web UI adds no second mapping that could
drift from them. The Query Agent already uses the same commands, so what a person sees in the Web
UI is what an agent reads.

The gRPC contract is the planned management contract, but designing and versioning it is a larger
change than the Web UI needs to start. The CLI envelopes are already versioned and released, so an
API that returns them adds no new format to keep compatible apart from its paths.

The server is the JDK's built-in HTTP server, so the distribution gains no runtime dependency. The
Web UI is a React application styled with Tailwind CSS and shadcn/ui components, built with Vite
into static files in the application jar. Its build needs Node.js; the archive runs it with Java
alone, and carries the bundled packages' licenses in `licenses/web-ui`.

## Alternatives considered

- **A REST API with its own request and response types.** It would duplicate each command's
  parameters and output, and the duplicate could diverge from the CLI.
- **The gRPC contract first.** Rejected for now as too large a step before the Web UI's needs are
  known; the CLI envelopes the current API returns are the material that contract will be designed
  from.
