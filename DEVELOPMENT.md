# Development

This document covers building, checking, and releasing ScalarDB Analytics Labs. To use a released
distribution, see the [README](README.md). The architecture and rationale are documented under
[`docs/`](docs/README.md).

## Repository scope

| Path or artifact | Responsibility | Primary language and build |
| --- | --- | --- |
| `application/` | CLI, composition, lifecycle, and final distribution | Java 25 and Gradle |
| `duckdb/` | Embedded Query Engine boundary and DuckDB integration | Java and C++ product extension |
| `physical-catalog/` | Boundary to the embedded upstream Physical Catalog | Java and Gradle |
| `upstream/scalardb-analytics/` | Pinned upstream Physical Catalog source (submodule) | Java; included Gradle build |
| `connector/` | The connectors distribution and the Java binding of its connector API library | Java and Gradle |
| Semantic Catalog modules | Semantic catalog behavior | Java |
| Connectors distribution | Connector API library, Connectors, their DuckDB extension, and ADBC drivers | Rust and C++, built by `scalardb-analytics-connectors` |

Root Gradle orchestrates these build units while their native build systems remain authoritative.

## Build prerequisites

Java 25 is required. The Gradle wrapper supplies the repository's Gradle version. Building the
embedded Physical Catalog and packaging the connectors also needs:

- the upstream catalog source, the `upstream/scalardb-analytics` submodule. Gradle checks it out at
  its recorded commit when it is missing or behind, which needs network access. A submodule with
  uncommitted changes at another commit fails the build instead of being overwritten.
- network access to the GitHub release of the public `scalar-labs/scalardb-analytics-connectors`
  repository. Gradle downloads the connectors distribution for the build host from it, or uses a
  locally built package that the `connectorsArchive` Gradle property names; see
  [`connector/README.md`](connector/README.md).
- credentials for the private ScalarDB SQL package registry, as the `gprUsername` and
  `gprPassword` Gradle properties or the `GPR_USERNAME` and `GPR_PASSWORD` environment variables

The upstream catalog modules compile with their own Java toolchains, which Gradle provisions
automatically.

The Web UI (`application/src/main/web`) builds with Node.js 24 and its bundled Corepack, which runs
the pnpm version that `package.json` pins. `./gradlew check` also type-checks and lints it. To work
on it with live reload against a running `scalardb-analytics serve`, run `corepack pnpm install`
and `corepack pnpm dev` in that directory; the dev server forwards `/api` to `127.0.0.1:7466`.

## Build the distribution

Build the CLI distribution archive:

```console
./gradlew distTar
```

The task writes `application/build/distributions/scalardb-analytics-<version>-<platform>.tar.gz`.
The packaged DuckDB extensions are built for the build host, so an archive supports only the
platform it was built on: `osx_arm64`, `linux_amd64`, or `linux_arm64`. The build fails on other
hosts.

To try the distribution without an archive, install the same layout unarchived:

```console
./gradlew installDist
cd application/build/install/scalardb-analytics-<platform>
```

## Checks and tests

Run all currently implemented checks:

```console
./gradlew check
```

The Physical Catalog, DuckDB, and application tests start PostgreSQL and MySQL with Testcontainers,
so a running Docker-compatible daemon is required.

All Java packages are `@NullMarked` with JSpecify. NullAway checks both production and test source
sets as compilation errors. New Java packages must declare `@NullMarked` or `@NullUnmarked`
explicitly; use `@Nullable` only where `null` is part of the contract.

Run the distribution smoke test:

```console
./gradlew distSmokeTest
```

The smoke test builds the archive, unpacks it into a clean directory, and runs the launcher with an
isolated `HOME` and temporary directory. It checks version and help output, the Java runtime check,
workspace initialization against a PostgreSQL store, source registration, a typed query, denied
unsafe SQL, and classified, redacted failures. Network access is denied except to the test
databases. On macOS, the launcher runs under `sandbox-exec`. On Linux, it runs in an
`eclipse-temurin:25-jre` container on an internal Docker network that contains only the databases.
The test needs a Docker-compatible daemon, and Gradle provisions a Java 21 toolchain to exercise the
launcher's rejection of older runtimes.

Run the query-path acceptance suite:

```console
./gradlew queryAcceptanceTest
```

It runs the archive in the same restricted environment against a PostgreSQL and a MySQL source
loaded with business fixtures, both read through their Connectors. Starting from an empty workspace, it registers both sources and
queries them with the commands of the Query Agent Skill. It checks type and value fidelity in the
JSON output, a cross-source join, deterministic output and exit codes, pushdown in the SQL each
source server logs, the time limit, output truncation, SIGINT cancellation, unsafe-SQL rejection,
and secret redaction. It fails if an invocation leaves a source session or temporary file behind,
or if a query reaches the network, loads an extension from the user's DuckDB directory, reaches a
database other than the registered sources, or is answered from anything other than the live
source. Row, byte, and memory limits are not covered because the CLI does not expose them yet.

## Generator evaluation

The Generator evaluation measures how well the language-model Generators work with a real model.
It reports scores instead of passing or failing a build, and runs only when its task is named;
`check` runs only the tests of its runner.

```console
./gradlew generatorEvaluation
./gradlew generatorEvaluation --args="--model claude-opus-5-5 --repeat 10"
```

Each case registers tables, data, and documents in a store and runs the Generators as construction
does, so the task needs a running Docker-compatible daemon, as the store tests do. Only the
evaluated Generators' calls reach the model. A Generator whose output an evaluated one needs, such
as row and Field meaning for concept inference, gets fixed answers, and the policy evaluation adopts
them; the other model-backed Generators get answers that propose nothing. The policy evaluation asks
for consent on every other candidate, so what the evaluated Generators propose stays as proposed,
except in a case that runs construction without judgement and adopts every candidate. The cases are
in `semantic-catalog/src/evaluation/`: row and Field meaning inference, concept inference,
identifier correspondence inference, analytical semantics inference, and correction interpretation,
with regression cases for problems found in the demo rehearsal. A correction case first builds with
fixed answers throughout, then submits corrections as the semantics owner would, and evaluates only
the build that follows.

A case checks the Facts proposed:

- a value from a closed range is one of the values allowed, and values that must name the same
  element, such as the Concept of two tables' rows, do;
- an SQL expression, such as a Measure's filter or a level of a calendar or a classification, run on
  the case's data, keeps the expected rows or groups them as expected, whatever its labels;
- a Fact that must not be proposed is absent, and a Fact a person rejected stays rejected; and
- a free-text value lets a reader model, given only that value, answer a multiple-choice question
  about the data correctly. A reply other than one choice letter has no answer.

Each check states where its intended answer can be read from: the case's table comments and
documents, or a problem found earlier. When a Generator's run fails, its checks have no answer, and
the reason quotes the start of the model's last answer.

`--args` takes these options:

| Option | Default | Meaning |
| --- | --- | --- |
| `--adapter` | `claude` | `claude` or `codex`, a locally installed and signed-in CLI, or `command`, a shell command that reads the prompt on standard input and writes the answer on standard output |
| `--model` | `claude-sonnet-5-5` for `claude` | The concrete model under evaluation; required for `codex` and `command` |
| `--command` | | The shell command of the `command` adapter |
| `--reader-model` | `claude-sonnet-5-5` | The model, through the `claude` adapter, that answers the questions about free-text values. Keep it fixed when comparing models |
| `--timeout-seconds` | `300` | How long one answer may take |
| `--repeat` | `5` | How many times each case runs |

**Cost.** Every run calls the models with the accounts the CLIs are signed in to and counts against
their usage or billing. One run of every case made 22 calls to the evaluated model, because a
Generator asks about a bounded number of tables or columns per call, and makes up to 10 to the
reader, one per free-text check. A default run therefore makes about 160 calls, one at a time, and
takes about 20 minutes. The report gives the
number of calls to the evaluated model, not to the reader, and not their price.

**Report.** Each run writes `report.json`, `summary.md`, and `report.html` to a new directory,
`semantic-catalog/evaluation-reports/generator/<start time>/`, and rewrites
`semantic-catalog/evaluation-reports/index.html`. The directory is outside `build/`, so `clean`
keeps it, and Git ignores it, so the runs are kept only on the machine that made them. Delete a
run's directory to drop it; the next run rewrites the index without it. The pages load their
stylesheet and fonts from a CDN, so without a network they show their content unstyled.

`report.html` shows what happened in the run, copied from `report.json`:

- The overview gives, for each check, its outcome in every run, one square per run that links to
  that run, and how many runs it passed. A check without an answer, because a model was not reached
  or its answer was malformed, does not count as passed and is shown apart from a wrong answer.
  Below it are the checks that did not pass, each with what the check found.
- A case's view says what the case evaluates, which Generators it takes as given and how, and its
  input: tables, data, and documents. Each check states what it expects and where its intended
  answer can be read from.
- One tab per run shows each check's outcome and what it found; every call to the model, with its
  input and answer, scripted answers to the Generators taken as given collapsed; what the reader was
  asked and replied; the Facts in the run's domain, with what supports each and every decision on
  it, the evaluated Generators' Facts first; and the build tasks with their missing input.

Counts are shown rather than rates: with a few runs of each case, how many passed is all the runs
can say. `report.json` also gives each check's pass rate with its 95% interval (Wilson), which is
wide for few runs: 5 passes out of 5 give 57% to 100%. Raise the repeat count before reading a
difference between two runs as an effect. `index.html` lists every kept run and shows how many
runs each check passed in the latest 20 runs side by side, so a change of model or prompt can be
compared with earlier runs.

A low score does not fail the task. The task fails, after writing the report, when no run got a
usable answer.

## Versions

The product version uses calendar versioning, `YYYY.M.D`: the release date without zero padding,
such as `2026.11.24`. Gradle takes it from the nearest release tag `v<version>` through
`git describe`. A build of the tagged commit has the tag's version; a later commit appends the
commit count and abbreviated hash, and `dirty` for uncommitted changes, as semver build metadata,
such as `2026.11.24+3.gabc1234`. Without a release tag in the history the version is `0.0.0` with
that metadata, and outside a Git checkout it is `0.0.0+unknown`. The connectors distribution is
versioned separately and pinned in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

## Continuous integration

The [`Package`](.github/workflows/package.yml) workflow runs `check`, `distSmokeTest`, and
`queryAcceptanceTest` on Linux for pull requests, on `main`, and on release tags; the distribution
tests build the Linux archives they test. On `main` and release tags, the workflow also builds the
macOS archive and keeps the archive of every platform as a workflow artifact. The macOS job only
builds, because its runners have no Docker, so it does not run on pull requests. The workflow
reads the ScalarDB SQL package registry with the organization secret `CR_PAT`, which
`scalar-labs/scalardb-analytics` uses for the same registry.

## Documentation site

The [documentation site](https://scalar-labs.github.io/scalardb-analytics-labs/) has its own pages
under `site/`, written for first-time readers; `docs/` stays the canonical reference, as
[`docs/README.md`](docs/README.md#documentation-site) describes. It is built with VitePress and
needs Node.js 24 and pnpm:

```console
pnpm --dir site install --frozen-lockfile
pnpm --dir site dev      # serve with live reload
pnpm --dir site build    # what CI runs; dead links fail it
```

The [`Docs`](.github/workflows/docs.yml) workflow builds the site on pull requests and deploys it
to GitHub Pages on each `main` push.

## Release

1. Move the `Unreleased` entries of [`CHANGELOG.md`](CHANGELOG.md) into a section for the release
   date's version, naming the pinned connectors version when it changed, and merge that to `main`.
2. Push the tag `v<version>` on that commit. The workflow builds the archives with the tag's
   version, checks that the changelog has the version's section, and creates the GitHub Release
   with the three archives and that section as its notes.
3. Roll over the `Next release` milestone to the tag, as described in
   [Issue workflow](docs/issue-workflow.md#at-each-release).
