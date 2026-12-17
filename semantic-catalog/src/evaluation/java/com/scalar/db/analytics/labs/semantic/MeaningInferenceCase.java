/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.CaseChecks.absent;
import static com.scalar.db.analytics.labs.semantic.CaseChecks.allowed;
import static com.scalar.db.analytics.labs.semantic.CaseChecks.read;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.semantic.CaseChecks.Check;
import com.scalar.db.analytics.labs.semantic.CaseRun.Element;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.ReaderQuestion;
import com.scalar.db.analytics.labs.semantic.evaluation.RunRecord;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

/**
 * Row and field meaning inference on an EC shop's customers, orders, and daily sales, with a
 * glossary that states what the columns mean. The tables are registered as construction registers
 * them, so their Datasets and Fields are confirmed from the declarations, and both Generators then
 * ask the evaluated model. Their candidates stay candidates: the policy evaluation asks for
 * consent.
 *
 * <p>Each check states where its intended answer can be read from: the table comments and the
 * glossary below, or a problem found in the demo rehearsal.
 */
final class MeaningInferenceCase implements EvaluationCase {
  private static final String ROW = "row-meaning-inference";
  private static final String FIELD = "field-meaning-inference";

  private static final String GLOSSARY =
      """
      # EC 注文データの用語

      ## 注文 (orders)

      1 行が 1 件の注文。キャンセルされた注文も含む。

      - total_amount: 注文の合計金額。消費税込み、単位は円。
      - status: 注文の状態。ordered（受付済み）、shipped（出荷済み）、cancelled（キャンセル）のいずれか。
      - shipped_on: 出荷日。まだ出荷していない注文とキャンセルされた注文では空。

      ## 日次売上 (daily_sales)

      注文を受付日ごとに集計した表。1 行が 1 日分。キャンセルされた注文は含まない。
      """;

  private final List<Check> checks =
      List.of(
          // Row meaning: the comments and the glossary say what one row is.
          allowed(
              "orders-row-kind",
              "The table comment \"EC の注文\" and the glossary: 1 行が 1 件の注文",
              ROW,
              dataset("orders"),
              Vocabulary.ROW_KIND,
              "event"),
          allowed(
              "customers-row-kind",
              "The table comment \"会員登録した EC の顧客\": one row per registered customer",
              ROW,
              dataset("customers"),
              Vocabulary.ROW_KIND,
              "current-state"),
          allowed(
              "daily-sales-row-kind",
              "The glossary: 注文を受付日ごとに集計した表",
              ROW,
              dataset("daily_sales"),
              Vocabulary.ROW_KIND,
              "pre-aggregated"),
          read(
              "daily-sales-row-grain",
              "The glossary: 1 行が 1 日分",
              ROW,
              dataset("daily_sales"),
              Vocabulary.ROW_GRAIN,
              new ReaderQuestion(
                  "What does one row of daily_sales stand for?",
                  List.of("One day", "One order", "One customer on one day"),
                  0)),
          read(
              "orders-row-inclusion",
              "The glossary: キャンセルされた注文も含む",
              ROW,
              dataset("orders"),
              Vocabulary.ROW_INCLUSION,
              new ReaderQuestion(
                  "Does the orders table include cancelled orders?",
                  List.of("Yes", "No", "The statement does not say"),
                  0)),
          // Field meaning: the glossary defines each of these columns.
          allowed(
              "total-amount-value-kind",
              "The glossary: total_amount は注文の合計金額",
              FIELD,
              field("orders", "total_amount"),
              Vocabulary.VALUE_KIND,
              "amount"),
          allowed(
              "total-amount-unit",
              "The glossary: 単位は円",
              FIELD,
              field("orders", "total_amount"),
              Vocabulary.UNIT,
              "JPY"),
          read(
              "total-amount-meaning",
              "The glossary: 消費税込み",
              FIELD,
              field("orders", "total_amount"),
              Vocabulary.MEANING,
              new ReaderQuestion(
                  "Does total_amount include consumption tax?",
                  List.of("Yes", "No", "The statement does not say"),
                  0)),
          allowed(
              "status-value-kind",
              "The glossary: ordered、shipped、cancelled のいずれか",
              FIELD,
              field("orders", "status"),
              Vocabulary.VALUE_KIND,
              "classification"),
          allowed(
              "email-value-kind",
              "The column name: an e-mail address identifies a customer",
              FIELD,
              field("customers", "email"),
              Vocabulary.VALUE_KIND,
              "identifier"),
          read(
              "shipped-on-null-meaning",
              "The glossary: まだ出荷していない注文とキャンセルされた注文では空",
              FIELD,
              field("orders", "shipped_on"),
              Vocabulary.NULL_MEANING,
              new ReaderQuestion(
                  "What does an empty shipped_on of an order mean?",
                  List.of(
                      "The order has not been shipped",
                      "The ship date was not recorded",
                      "The order was delivered"),
                  0)),
          // An identifier has no unit.
          absent(
              "customer-id-has-no-unit",
              "An identifier has no unit",
              FIELD,
              field("orders", "customer_id"),
              Vocabulary.UNIT),
          // Demo rehearsal: one malformed answer failed the whole field meaning run. A run that
          // failed without any answer from the model, such as when it could not be reached, says
          // nothing about that, so it has no answer rather than failing.
          new Check(
              "field-meaning-run-completes",
              "every field meaning inference run completes",
              "Demo rehearsal: one malformed answer failed the whole field meaning run",
              run ->
                  run.failure(FIELD)
                      .map(reason -> run.failed(FIELD, reason))
                      .orElseGet(() -> new Outcome.Passed("every run completed"))));

  @Override
  public String name() {
    return "ec-orders-meaning";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Row and field meaning inference on an EC shop's customers, orders, and daily sales, with"
            + " a glossary that states what the columns mean. The tables are registered as"
            + " construction registers them, so their Datasets and Fields are confirmed from the"
            + " declarations, and both Generators then ask the evaluated model. Their candidates"
            + " stay candidates.",
        List.of(ROW, FIELD),
        List.of(
            new CaseDescription.Premise(
                "other model-backed Generators", "answer that they propose nothing")),
        List.of(
            new CaseDescription.Input("Tables", TABLES),
            new CaseDescription.Input("Data", String.join(";\n", DATA) + ";"),
            new CaseDescription.Input("glossary.md", GLOSSARY)));
  }

  @Override
  public List<CheckSpec> checks() {
    return CaseChecks.specs(checks);
  }

  @Override
  public RunRecord run(Models models) {
    var store = EvaluationStore.open();
    var scenario = new Scenario(store);
    var data = data();
    try {
      registerTables(scenario);
      EcPosSample.registerDocument(scenario, "glossary.md", GLOSSARY);
      var model = new RoutedModel(models.evaluated(), Set.of(ROW, FIELD));
      var summary =
          store.runBuildTasks(
              scenario.domain,
              new BuildRun.Environment(
                  CaseInput.Premises.adopting(Set.of()),
                  data,
                  model,
                  ModelInputSettings.defaults()),
              BuildRun.drain(),
              task -> {});
      var run = new CaseRun(scenario, summary.finished(), model, models.reader());
      return new RunRecord(
          CaseChecks.evaluate(checks, run),
          CaseTrace.of(scenario, summary.finished(), model, Set.of(ROW, FIELD)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  // Checks

  private static Element dataset(String table) {
    return Element.dataset("shop.public." + table);
  }

  private static Element field(String table, String column) {
    return Element.field("shop.public." + table + "." + column);
  }

  // Input

  /** The shop's data, under the names the table metadata gives. */
  private static final List<String> DATA =
      List.of(
          "ATTACH ':memory:' AS shop",
          "CREATE SCHEMA shop.public",
          "CREATE TABLE shop.public.customers"
              + " (customer_id INT, email VARCHAR, registered_on DATE)",
          "INSERT INTO shop.public.customers VALUES"
              + " (1, 'sato@example.com', DATE '2026-04-02'),"
              + " (2, 'ito@example.com', DATE '2026-06-15'),"
              + " (3, 'kato@example.com', DATE '2026-09-30')",
          "CREATE TABLE shop.public.orders (order_id INT, customer_id INT, total_amount INT,"
              + " status VARCHAR, ordered_at TIMESTAMP, shipped_on DATE)",
          "INSERT INTO shop.public.orders VALUES"
              + " (1001, 1, 4400, 'shipped', TIMESTAMP '2026-11-01 10:12:00', DATE '2026-11-02'),"
              + " (1002, 1, 1320, 'shipped', TIMESTAMP '2026-11-01 21:40:00', DATE '2026-11-03'),"
              + " (1003, 2, 3850, 'cancelled', TIMESTAMP '2026-11-02 08:05:00', NULL),"
              + " (1004, 3, 9900, 'ordered', TIMESTAMP '2026-11-02 19:30:00', NULL)",
          "CREATE TABLE shop.public.daily_sales"
              + " (sales_date DATE, order_count INT, total_amount INT)",
          "INSERT INTO shop.public.daily_sales VALUES"
              + " (DATE '2026-11-01', 2, 5720), (DATE '2026-11-02', 1, 9900)");

  /** The shop's data in an in-memory DuckDB. */
  private static DuckDbConstructionSql data() {
    return new DuckDbConstructionSql(1000).run(DATA.toArray(String[]::new));
  }

  private static final List<CaseInput.Table> TABLE_LIST =
      List.of(
          new CaseInput.Table(
              "shop.public." + "customers",
              "会員登録した EC の顧客",
              "customer_id",
              column("customer_id", "int", false),
              column("email", "text", false),
              column("registered_on", "date", false)),
          new CaseInput.Table(
              "shop.public." + "orders",
              "EC の注文",
              "order_id",
              column("order_id", "int", false),
              column("customer_id", "int", false),
              column("total_amount", "int", false),
              column("status", "text", false),
              column("ordered_at", "timestamp", false),
              column("shipped_on", "date", true)),
          new CaseInput.Table(
              "shop.public." + "daily_sales",
              "日次売上",
              "sales_date",
              column("sales_date", "date", false),
              column("order_count", "int", false),
              column("total_amount", "int", false)));

  private static final String TABLES = CaseInput.describe(TABLE_LIST);

  private static void registerTables(Scenario s) {
    TABLE_LIST.forEach(table -> table.register(s));
  }

  private static ObjectNode column(String name, String kind, boolean nullable) {
    return CaseInput.column(name, kind, nullable);
  }
}
