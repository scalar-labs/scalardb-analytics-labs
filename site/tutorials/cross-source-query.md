# Query across sources

Register a PostgreSQL and a MySQL source and join them in one query.

```mermaid
flowchart LR
  cli[scalardb-analytics] --> store[(catalog-store<br/>PostgreSQL :15432)]
  cli --> warehouse[(warehouse<br/>PostgreSQL :25432<br/>public.orders)]
  cli --> crm[(crm<br/>MySQL :13306<br/>crm.customers)]
```

## Prerequisites

- The CLI from [Getting started](../guide/getting-started.md)
- Docker with Docker Compose, and ports `15432`, `25432`, and `13306` free
- The sample files:

```sh
git clone https://github.com/scalar-labs/scalardb-analytics-labs.git
cd scalardb-analytics-labs/examples/quickstart
CLI=<distribution>/bin/scalardb-analytics
```

## 1. Start the databases

```sh
docker compose up -d --wait
```

## 2. Create a workspace

```sh
export CATALOG_PASSWORD=catalog-password
"$CLI" workspace init --workspace ./workspace --catalog quickstart \
  --store-jdbc-url jdbc:postgresql://127.0.0.1:15432/catalog \
  --store-user catalog --store-password-env CATALOG_PASSWORD
```

## 3. Register the sources

```sh
export WAREHOUSE_PASSWORD=warehouse-reader-password
"$CLI" source register --workspace ./workspace --name warehouse --type postgresql \
  --host 127.0.0.1 --port 25432 --database warehouse \
  --user reader --password-env WAREHOUSE_PASSWORD

printf '%s\n' crm-reader-password | "$CLI" source register --workspace ./workspace \
  --name crm --type mysql --host 127.0.0.1 --port 13306 --database crm \
  --user reader --password-stdin
```

The catalog keeps the source passwords, so later commands need only `CATALOG_PASSWORD`. This
tutorial leaves the Semantic Catalog at its defaults (English); cleaning up removes the sample catalog
store and everything in it. The sample
accounts are read-only; use read-only accounts for your own sources too.

## 4. Look at the tables

```sh
"$CLI" metadata list --workspace ./workspace --source crm
```

```json
{
  "schema": "scalardb-analytics/physical-metadata",
  "schemaVersion": "1",
  "source": "crm",
  "namespaces": [["crm"]],
  "tables": [{
    "dataSourceName": "crm",
    "namespaceNames": ["crm"],
    "name": "customers",
    "columns": [
      { "name": "id", "type": "{\"kind\":\"INT\"}", "ordinalPosition": 0, "nullable": false },
      { "name": "name", "type": "{\"kind\":\"TEXT\"}", "ordinalPosition": 1, "nullable": false },
      { "name": "region", "type": "{\"kind\":\"TEXT\"}", "ordinalPosition": 2, "nullable": false }
    ]
  }]
}
```

Pretty-printed here. A column's `type` is the catalog's type as a JSON string.

A table is `<source>.<namespace>.<table>`. A MySQL database is its namespace:

| Table | Source |
| --- | --- |
| `warehouse.public.orders` | PostgreSQL |
| `crm.crm.customers` | MySQL |

## 5. Query

One source:

```sh
"$CLI" query --workspace ./workspace \
  --sql 'SELECT id, ordered_on, status, amount FROM warehouse.public.orders ORDER BY id LIMIT 3'
```

```json
{"rows":[[1001,"2026-09-01","shipped",1200],[1002,"2026-09-03","shipped",450],[1003,"2026-09-10","cancelled",300]],"truncated":false,...}
```

Both sources, from `queries/revenue-by-region.sql`: shipped orders from PostgreSQL joined to customer
regions from MySQL.

```sql
SELECT c.region,
       count(*)              AS orders,
       sum(o.amount)::BIGINT AS revenue
FROM warehouse.public.orders AS o
JOIN crm.crm.customers AS c ON o.customer_id = c.id
WHERE o.status = 'shipped'
GROUP BY c.region
ORDER BY revenue DESC
```

```sh
"$CLI" query --workspace ./workspace --file queries/revenue-by-region.sql
```

```json
{"rows":[["APAC",2,3400],["EMEA",3,3150]],"truncated":false,...}
```

The cast keeps `revenue` a 64-bit integer, which the JSON prints as a number; a sum of `BIGINT` is
otherwise a 128-bit decimal, printed as a string.

Here you wrote the SQL and decided yourself that only shipped orders count, which is right for this
sample data. The
[next tutorial](./agent-loop.md) has an agent find such rules in the Semantic Catalog.

## 6. Try a failure

Only a single read-only `SELECT` runs. A failure prints an error envelope on standard output and
exits with `1`:

```sh
"$CLI" query --workspace ./workspace --sql 'DELETE FROM warehouse.public.orders'
```

```json
{"schema":"scalardb-analytics/error","schemaVersion":"1","executionId":"...","code":"INVALID_QUERY","message":"Only a single read-only SELECT query is allowed."}
```

## 7. Clean up

```sh
docker compose down -v
rm -rf workspace
```

## Next

[Answer with the Semantic Catalog](./agent-loop.md) adds the knowledge an AI agent needs to answer a
business question correctly.
