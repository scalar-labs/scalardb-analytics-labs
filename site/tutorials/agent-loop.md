# Answer with the Semantic Catalog

Have an AI agent build the Semantic Catalog, review it with you, and answer a business question with
cited SQL.

## The question

> 2026年9月に EC と店舗の両方で購入した顧客の、9月の EC 売上の合計は?
>
> What were the September 2026 online sales of the customers who bought both online and in store
> that month?

The answer is **18,000 yen from two customers**. Getting there needs knowledge no table declares:

| Knowledge | Without it |
| --- | --- |
| Cancelled and returned orders are not sales | 26,000 |
| Email addresses match without letter case | 6,000: `SATO@example.com` is missed |
| An online customer and a store member are the same person when their email addresses match | No way to link the two sources |

A Japanese [glossary](https://github.com/scalar-labs/scalardb-analytics-labs/blob/main/examples/agent-loop/docs/glossary.md)
states this knowledge in prose. The catalog turns it into Facts.

```mermaid
flowchart LR
  shop[(shop<br/>PostgreSQL :25433)] --> sc[Semantic Catalog]
  pos[(pos<br/>MySQL :13307)] --> sc
  glossary[glossary.md] --> sc
  sc <-->|review| you([You, the semantics owner])
  sc --> agent[Claude Code]
  agent -->|SQL| shop
  agent -->|SQL| pos
```

## Prerequisites

- The CLI from [Getting started](../guide/getting-started.md), on `PATH` as `scalardb-analytics`
- Docker with Docker Compose, and ports `15433`, `25433`, and `13307` free
- Claude Code, signed in: `claude -p "say ok"` works
- `jq`
- The sample files:

```sh
git clone https://github.com/scalar-labs/scalardb-analytics-labs.git
cd scalardb-analytics-labs/examples/agent-loop
docker compose up -d --wait
```

## 1. Create the workspace

```sh
export CATALOG_PASSWORD=catalog-password
scalardb-analytics workspace init --workspace ./workspace --catalog sales \
  --store-jdbc-url jdbc:postgresql://127.0.0.1:15433/catalog \
  --store-user catalog --store-password-env CATALOG_PASSWORD
```

Give the catalog a language model, and Japanese as its language:

```sh
jq '.semanticCatalog = {
      "languageModel": {"adapter": "claude", "model": "claude-sonnet-5-5"},
      "languages": ["ja"]
    }' workspace/workspace.json > workspace/workspace.json.new \
  && mv workspace/workspace.json.new workspace/workspace.json
```

## 2. Register the sources and the glossary

```sh
export SHOP_PASSWORD=shop-reader-password
scalardb-analytics source register --workspace ./workspace --name shop --type postgresql \
  --host 127.0.0.1 --port 25433 --database shop --user reader --password-env SHOP_PASSWORD

printf '%s\n' pos-reader-password | scalardb-analytics source register --workspace ./workspace \
  --name pos --type mysql --host 127.0.0.1 --port 13307 --database pos \
  --user reader --password-stdin

scalardb-analytics semantic document register --workspace ./workspace docs/glossary.md
```

Each registration queues build tasks for the catalog.

## 3. Start the agent

```sh
export SCALARDB_ANALYTICS_WORKSPACE="$PWD/workspace"
claude --plugin-dir <distribution>/plugins/scalardb-analytics
```

The plugin adds four commands:

| Command | Does |
| --- | --- |
| `/scalardb-analytics:setup` | Checks that the session reaches the workspace |
| `/scalardb-analytics:build` | Builds the catalog and brings you what needs review |
| `/scalardb-analytics:ask <question>` | Answers a question from confirmed knowledge |
| `/scalardb-analytics:status` | Summarizes the catalog, the review list, and the build |

## 4. Build and review

```text
/scalardb-analytics:build
```

The agent runs the build in the background and presents items per table as they become reviewable:
those the evidence supports together, and those that need your judgement one by one. Reply with
"all OK", or say which are wrong and what is right.

New items appear for a while, because confirmed knowledge lets further steps run. The review is
done when nothing awaits review and the build is idle.

## 5. Ask

```text
/scalardb-analytics:ask 2026年9月に EC と店舗の両方で購入した顧客の、9月の EC 売上の合計は?
```

The agent reads one Catalog Snapshot, composes one `SELECT`, runs it, and answers with the URNs of
the snapshot and the Facts it used. If knowledge is missing, it says so and registers feedback
instead of guessing.

To see why a cited Fact holds:

```sh
scalardb-analytics semantic fact --workspace ./workspace --snapshot <snapshot> <fact-revision-urn>
```

## 6. Clean up

```sh
docker compose down -v
rm -rf workspace
```

## More

- [CLI reference](../reference/cli.md#semantic-catalog): the commands the agent runs, to follow the
  loop by hand.
- [Concepts](../guide/concepts.md#semantic-catalog-terms): Facts, Catalog Snapshots, and user
  policies.
