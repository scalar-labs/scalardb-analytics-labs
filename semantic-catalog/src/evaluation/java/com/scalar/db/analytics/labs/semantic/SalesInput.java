/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.CaseInput.column;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.model.BuildTask;
import com.scalar.db.analytics.labs.semantic.policy.PolicyEvaluationModel;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The input of the analytical semantics and correction interpretation cases: an EC shop's customers
 * and orders, whose orders have a status, the store's sales, and a document that defines EC sales,
 * the fiscal year, and price bands of orders.
 */
final class SalesInput {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  static final String ROW = "row-meaning-inference";
  static final String FIELD = "field-meaning-inference";
  static final String ANALYTICAL = "analytical-semantics-inference";
  static final String CORRECTION = "correction-interpretation";

  static final String CUSTOMERS = "shop.public.customers";
  static final String ORDERS = "shop.public.orders";
  static final String STORE_SALES = "pos.public.store_sales";
  static final String CUSTOMER_RANK = CUSTOMERS + ".rank";
  static final String ORDER_AMOUNT = ORDERS + ".total_amount";
  static final String ORDER_STATUS = ORDERS + ".status";
  static final String ORDERED_AT = ORDERS + ".ordered_at";

  /** The orders EC sales counts: neither cancelled nor returned. */
  static final List<Long> COUNTED_ORDERS = List.of(1001L, 1002L, 1004L, 1006L, 1008L);

  static final String DOCUMENT =
      """
      # 販売の指標と区分

      ## 会計年度

      当社の会計年度は 4 月 1 日に始まり、翌年 3 月 31 日に終わる。2026 年 4 月 1 日から 2027 年 3 月 31 日までを 2026 年度と呼ぶ。
      会計月は暦の月と同じで、4 月を会計年度の第 1 月とする。

      ## EC売上

      EC売上は、EC の注文の合計金額（税抜）を合計したもの。キャンセルされた注文と返品された注文は含めない。
      どの期間の売上かは注文日時で判定する。EC売上は会計月ごとに報告する。

      ## 注文の価格帯

      注文は合計金額（税抜）で価格帯に分ける。3,000 円未満は「小口」、3,000 円以上 10,000 円未満は「中口」、10,000 円以上は「大口」とする。

      ## 会員ランク

      顧客の会員ランクは customers の rank に gold、silver、bronze のいずれかで記録している。
      """;

  private SalesInput() {}

  private static final List<String> DATA =
      List.of(
          "ATTACH ':memory:' AS shop",
          "CREATE SCHEMA shop.public",
          "CREATE TABLE "
              + CUSTOMERS
              + " (customer_id INT, name VARCHAR, rank VARCHAR, registered_on DATE)",
          "INSERT INTO "
              + CUSTOMERS
              + " VALUES"
              + " (1, '佐藤 花子', 'gold', DATE '2025-04-02'),"
              + " (2, '伊藤 健', 'silver', DATE '2025-06-15'),"
              + " (3, '加藤 誠', 'bronze', DATE '2026-09-30'),"
              + " (4, '株式会社みどり商事', NULL, DATE '2026-10-05')",
          "CREATE TABLE "
              + ORDERS
              + " (order_id INT, customer_id INT, total_amount INT, status VARCHAR,"
              + " ordered_at TIMESTAMP)",
          "INSERT INTO "
              + ORDERS
              + " VALUES"
              + " (1001, 1, 2400, 'delivered', TIMESTAMP '2026-03-31 22:10:00'),"
              + " (1002, 1, 12800, 'delivered', TIMESTAMP '2026-04-01 09:05:00'),"
              + " (1003, 2, 5600, 'cancelled', TIMESTAMP '2026-04-18 13:40:00'),"
              + " (1004, 2, 7200, 'shipped', TIMESTAMP '2026-11-01 10:12:00'),"
              + " (1005, 3, 3300, 'returned', TIMESTAMP '2026-11-20 19:30:00'),"
              + " (1006, 4, 48000, 'delivered', TIMESTAMP '2027-02-10 11:00:00'),"
              + " (1007, 3, 1900, 'cancelled', TIMESTAMP '2027-03-31 23:50:00'),"
              + " (1008, 1, 2980, 'ordered', TIMESTAMP '2027-04-01 00:20:00')",
          "ATTACH ':memory:' AS pos",
          "CREATE SCHEMA pos.public",
          "CREATE TABLE " + STORE_SALES + " (sale_id INT, amount INT, sold_at TIMESTAMP)",
          "INSERT INTO "
              + STORE_SALES
              + " VALUES"
              + " (9001, 5000, TIMESTAMP '2026-11-01 12:00:00'),"
              + " (9002, 800, TIMESTAMP '2026-11-01 15:30:00')");

  /** The data in an in-memory DuckDB, under the names the table metadata gives. */
  static DuckDbConstructionSql data() {
    return new DuckDbConstructionSql(1000).run(DATA.toArray(String[]::new));
  }

  /**
   * Runs one query over a fresh copy of the data and returns its rows, each value as text or null,
   * so that a check can run an expression a Generator proposed.
   *
   * @throws SQLException when the query does not run
   */
  static List<List<String>> query(String sql) throws SQLException {
    try (var connection = DriverManager.getConnection("jdbc:duckdb:");
        var statement = connection.createStatement()) {
      for (var setup : DATA) {
        statement.execute(setup);
      }
      var rows = new ArrayList<List<String>>();
      try (var result = statement.executeQuery(sql)) {
        var columns = result.getMetaData().getColumnCount();
        while (result.next()) {
          var row = new ArrayList<String>();
          for (var i = 1; i <= columns; i++) {
            var value = result.getObject(i);
            row.add(value == null ? null : value.toString());
          }
          rows.add(row);
        }
      }
      return rows;
    }
  }

  private static final List<CaseInput.Table> TABLES =
      List.of(
          new CaseInput.Table(
              CUSTOMERS,
              "EC サイトの顧客",
              "customer_id",
              column("customer_id", "int", false),
              column("name", "text", false),
              column("rank", "text", true),
              column("registered_on", "date", false)),
          new CaseInput.Table(
              ORDERS,
              "EC の注文",
              "order_id",
              column("order_id", "int", false),
              column("customer_id", "int", false),
              column("total_amount", "int", false),
              column("status", "text", false),
              column("ordered_at", "timestamp", false)),
          new CaseInput.Table(
              STORE_SALES,
              "店舗の売上",
              "sale_id",
              column("sale_id", "int", false),
              column("amount", "int", false),
              column("sold_at", "timestamp", false)));

  static void registerTables(Scenario s) {
    TABLES.forEach(table -> table.register(s));
  }

  /** The input as the report shows it: the tables, their data, and the document. */
  static List<CaseDescription.Input> inputs() {
    return List.of(
        new CaseDescription.Input("Tables", CaseInput.describe(TABLES)),
        new CaseDescription.Input("Data", String.join(";\n", DATA) + ";"),
        new CaseDescription.Input("sales.md", DOCUMENT));
  }

  /** Runs every build task there is. */
  static List<BuildTask> drain(
      Scenario s, PolicyEvaluationModel policy, DuckDbConstructionSql data, RoutedModel model) {
    return EcPosInput.drain(s, policy, data, model);
  }

  // Scripted answers of the Generators a case takes as given

  private static final Map<String, String> ROW_KINDS =
      Map.of(CUSTOMERS, "current-state", ORDERS, "event", STORE_SALES, "event");

  private record Meaning(String meaning, String valueKind) {}

  /** Each column's meaning and value kind, as field meaning inference is scripted to give them. */
  static final Map<String, String> FIELD_MEANINGS =
      Map.ofEntries(
          Map.entry(CUSTOMERS + ".customer_id", "顧客番号"),
          Map.entry(CUSTOMERS + ".name", "顧客の氏名または法人名"),
          Map.entry(CUSTOMER_RANK, "顧客の会員ランク（gold、silver、bronze）"),
          Map.entry(CUSTOMERS + ".registered_on", "会員登録した日"),
          Map.entry(ORDERS + ".order_id", "注文番号"),
          Map.entry(ORDERS + ".customer_id", "注文した顧客の顧客番号"),
          Map.entry(ORDER_AMOUNT, "注文の合計金額（円、税抜）"),
          Map.entry(ORDER_STATUS, "注文の状態"),
          Map.entry(ORDERED_AT, "注文を受け付けた日時"),
          Map.entry(STORE_SALES + ".sale_id", "売上番号"),
          Map.entry(STORE_SALES + ".amount", "売上金額（円、税抜）"),
          Map.entry(STORE_SALES + ".sold_at", "販売日時"));

  private static final Map<String, String> VALUE_KINDS =
      Map.ofEntries(
          Map.entry(CUSTOMERS + ".customer_id", "identifier"),
          Map.entry(CUSTOMERS + ".name", "string"),
          Map.entry(CUSTOMER_RANK, "classification"),
          Map.entry(CUSTOMERS + ".registered_on", "time-or-date"),
          Map.entry(ORDERS + ".order_id", "identifier"),
          Map.entry(ORDERS + ".customer_id", "identifier"),
          Map.entry(ORDER_AMOUNT, "amount"),
          Map.entry(ORDER_STATUS, "classification"),
          Map.entry(ORDERED_AT, "time-or-date"),
          Map.entry(STORE_SALES + ".sale_id", "identifier"),
          Map.entry(STORE_SALES + ".amount", "amount"),
          Map.entry(STORE_SALES + ".sold_at", "time-or-date"));

  /** Row meaning: each table's row kind. */
  static Function<JsonNode, String> rowMeanings() {
    return input -> {
      var answer = JSON.objectNode();
      var targets = answer.putArray("targets");
      for (var target : input.path("targets")) {
        var ref = target.path("ref").asText();
        var kind = ROW_KINDS.get(ref);
        if (kind != null) {
          targets
              .addObject()
              .put("ref", ref)
              .putObject("values")
              .putObject("row-kind")
              .put("value", kind)
              .put("basis", "the table comment");
        }
      }
      return answer.toString();
    };
  }

  /** Field meaning: each column's meaning and value kind. */
  static Function<JsonNode, String> fieldMeanings() {
    return fieldMeanings(Map.of());
  }

  /**
   * Field meaning: each column's meaning and value kind, with the meanings given in place of those
   * of {@link #FIELD_MEANINGS}, such as a wrong one a case has a person correct.
   */
  static Function<JsonNode, String> fieldMeanings(Map<String, String> replaced) {
    return input -> {
      var answer = JSON.objectNode();
      var targets = answer.putArray("targets");
      for (var target : input.path("targets")) {
        var ref = target.path("ref").asText();
        var meaning = replaced.getOrDefault(ref, FIELD_MEANINGS.get(ref));
        if (meaning != null) {
          var values = targets.addObject().put("ref", ref).putObject("values");
          values.putObject("meaning").put("value", meaning).put("basis", "the column name");
          values
              .putObject("value-kind")
              .put("value", VALUE_KINDS.get(ref))
              .put("basis", "the column name");
        }
      }
      return answer.toString();
    };
  }
}
