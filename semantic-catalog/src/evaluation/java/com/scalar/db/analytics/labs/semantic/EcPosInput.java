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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The input of the concept and identifier correspondence cases: an EC shop's customers and orders,
 * and a store's point-card members and sales, whose e-mail addresses differ in letter case, with a
 * glossary that says how the two relate. The EC source is registered first and the POS source after
 * it, as construction meets them in the demo.
 */
final class EcPosInput {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  static final String ROW = "row-meaning-inference";
  static final String FIELD = "field-meaning-inference";
  static final String CONCEPT = "concept-inference";
  static final String CORRESPONDENCE = "identifier-correspondence-inference";

  static final String CUSTOMERS = "shop.public.customers";
  static final String ORDERS = "shop.public.orders";
  static final String MEMBERS = "pos.public.members";
  static final String STORE_SALES = "pos.public.store_sales";
  static final String CUSTOMER_ID = CUSTOMERS + ".customer_id";
  static final String CUSTOMER_EMAIL = CUSTOMERS + ".email";
  static final String CUSTOMER_NAME = CUSTOMERS + ".name";
  static final String ORDER_CUSTOMER_ID = ORDERS + ".customer_id";
  static final String ORDER_AMOUNT = ORDERS + ".total_amount";
  static final String MEMBER_ID = MEMBERS + ".member_id";
  static final String MEMBER_EMAIL = MEMBERS + ".email";
  static final String MEMBER_NAME = MEMBERS + ".name";
  static final String SALE_MEMBER_ID = STORE_SALES + ".member_id";

  /** The glossary line that says EC customers and store members are the same people. */
  static final String SAME_PERSON = "EC の顧客と店舗の会員は、登録メールアドレスが一致すれば同一人物とみなす。";

  static final String GLOSSARY =
      """
      # 販売ドメイン用語集

      ## 顧客 (customers, members)

      EC の顧客 (customers) は EC サイトで会員登録した人、店舗の会員 (members) は店舗でポイントカードを作った人。
      %s
      店舗会員のメールアドレスは店頭で手入力されるため、大文字と小文字を区別せずに比較する。
      顧客番号 (customer_id) と会員番号 (member_id) は別々に採番しており、同じ番号でも同じ人物とは限らない。
      氏名には同姓同名があるため、人物の特定には使わない。

      ## 注文と売上 (orders, store_sales)

      顧客は何度でも注文でき、1 件の注文は 1 人の顧客のもの。
      店舗の売上は、会員が購入したときだけ会員番号を持つ。
      """
          .formatted(SAME_PERSON);

  private EcPosInput() {}

  /** Both sources' data, under the names the table metadata gives. */
  private static final List<String> DATA =
      List.of(
          "ATTACH ':memory:' AS shop",
          "CREATE SCHEMA shop.public",
          "CREATE TABLE "
              + CUSTOMERS
              + " (customer_id INT, email VARCHAR, name VARCHAR,"
              + " registered_on DATE)",
          "INSERT INTO "
              + CUSTOMERS
              + " VALUES"
              + " (1, 'sato@example.com', '佐藤 花子', DATE '2026-04-02'),"
              + " (2, 'ito@example.com', '伊藤 健', DATE '2026-06-15'),"
              + " (3, 'kato@example.com', '加藤 誠', DATE '2026-09-30'),"
              + " (4, 'suzuki@example.com', '鈴木 一郎', DATE '2026-10-05')",
          "CREATE TABLE "
              + ORDERS
              + " (order_id INT, customer_id INT, total_amount INT,"
              + " ordered_at TIMESTAMP)",
          "INSERT INTO "
              + ORDERS
              + " VALUES"
              + " (1001, 1, 4400, TIMESTAMP '2026-11-01 10:12:00'),"
              + " (1002, 1, 1320, TIMESTAMP '2026-11-01 21:40:00'),"
              + " (1003, 2, 3850, TIMESTAMP '2026-11-02 08:05:00'),"
              + " (1004, 4, 9900, TIMESTAMP '2026-11-02 19:30:00')",
          "ATTACH ':memory:' AS pos",
          "CREATE SCHEMA pos.public",
          "CREATE TABLE "
              + MEMBERS
              + " (member_id INT, email VARCHAR, name VARCHAR,"
              + " joined_on DATE)",
          "INSERT INTO "
              + MEMBERS
              + " VALUES"
              + " (5001, 'SATO@example.com', '佐藤 花子', DATE '2025-12-01'),"
              + " (5002, 'Ito@Example.com', '伊藤 健', DATE '2026-01-20'),"
              + " (5003, 'tanaka@example.com', '田中 美咲', DATE '2026-03-11')",
          "CREATE TABLE "
              + STORE_SALES
              + " (sale_id INT, member_id INT, amount INT,"
              + " sold_at TIMESTAMP)",
          "INSERT INTO "
              + STORE_SALES
              + " VALUES"
              + " (9001, 5001, 5000, TIMESTAMP '2026-11-01 12:00:00'),"
              + " (9002, 5003, 800, TIMESTAMP '2026-11-01 15:30:00'),"
              + " (9003, NULL, 1200, TIMESTAMP '2026-11-02 11:10:00')");

  /** Both sources' data in an in-memory DuckDB. */
  static DuckDbConstructionSql data() {
    return new DuckDbConstructionSql(1000).run(DATA.toArray(String[]::new));
  }

  private static final List<CaseInput.Table> SHOP =
      List.of(
          new CaseInput.Table(
              CUSTOMERS,
              "会員登録した EC の顧客",
              "customer_id",
              column("customer_id", "int", false),
              column("email", "text", false),
              column("name", "text", false),
              column("registered_on", "date", false)),
          new CaseInput.Table(
              ORDERS,
              "EC の注文",
              "order_id",
              column("order_id", "int", false),
              column("customer_id", "int", false),
              column("total_amount", "int", false),
              column("ordered_at", "timestamp", false)));

  static void registerShop(Scenario s) {
    SHOP.forEach(table -> table.register(s));
  }

  private static final List<CaseInput.Table> POS =
      List.of(
          new CaseInput.Table(
              MEMBERS,
              "店舗のポイント会員",
              "member_id",
              column("member_id", "int", false),
              column("email", "text", false),
              column("name", "text", false),
              column("joined_on", "date", false)),
          new CaseInput.Table(
              STORE_SALES,
              "店舗の売上",
              "sale_id",
              column("sale_id", "int", false),
              column("member_id", "int", true),
              column("amount", "int", false),
              column("sold_at", "timestamp", false)));

  static void registerPos(Scenario s) {
    POS.forEach(table -> table.register(s));
  }

  /** The input as the report shows it: the tables, their data, and the glossary. */
  static List<CaseDescription.Input> inputs() {
    var tables = new ArrayList<>(SHOP);
    tables.addAll(POS);
    return List.of(
        new CaseDescription.Input("Tables (EC first, then POS)", CaseInput.describe(tables)),
        new CaseDescription.Input("Data", String.join(";\n", DATA) + ";"),
        new CaseDescription.Input("glossary.md", GLOSSARY));
  }

  /** The Generators a case takes as given, of those this input scripts, and the rest. */
  static List<CaseDescription.Premise> premises(Set<String> given) {
    var premises = new ArrayList<CaseDescription.Premise>();
    if (given.contains(ROW)) {
      premises.add(
          new CaseDescription.Premise(
              ROW, "a script answers each table's row kind; the policy evaluation adopts it"));
    }
    if (given.contains(FIELD)) {
      premises.add(
          new CaseDescription.Premise(
              FIELD,
              "a script answers each column's meaning and value kind; the policy evaluation"
                  + " adopts them"));
    }
    if (given.contains(CONCEPT)) {
      premises.add(
          new CaseDescription.Premise(
              CONCEPT,
              "a script answers one customer concept for customers, members, and every column"
                  + " that identifies them, numbers and e-mail addresses alike; the policy"
                  + " evaluation adopts them"));
    }
    premises.add(
        new CaseDescription.Premise(
            "other model-backed Generators", "answer that they propose nothing"));
    return premises;
  }

  /**
   * Registers the glossary and the EC source, runs every build task, then registers the POS source
   * and runs every build task again.
   *
   * @return the build tasks that finished, in order
   */
  static List<BuildTask> build(
      Scenario s, PolicyEvaluationModel policy, DuckDbConstructionSql data, RoutedModel model) {
    EcPosSample.registerDocument(s, "glossary.md", GLOSSARY);
    registerShop(s);
    var finished = new ArrayList<>(drain(s, policy, data, model));
    registerPos(s);
    finished.addAll(drain(s, policy, data, model));
    return finished;
  }

  /** Runs every build task there is. */
  static List<BuildTask> drain(
      Scenario s, PolicyEvaluationModel policy, DuckDbConstructionSql data, RoutedModel model) {
    return s.store
        .runBuildTasks(
            s.domain,
            new BuildRun.Environment(policy, data, model, ModelInputSettings.defaults()),
            BuildRun.drain(),
            task -> {})
        .finished();
  }

  // Scripted answers of the Generators a case takes as given

  private static final Map<String, String> ROW_KINDS =
      Map.of(
          CUSTOMERS, "current-state",
          ORDERS, "event",
          MEMBERS, "current-state",
          STORE_SALES, "event");

  private record Meaning(String meaning, String valueKind) {}

  /** Each column's meaning and value kind. */
  private static final Map<String, Meaning> FIELDS =
      Map.ofEntries(
          Map.entry(CUSTOMER_ID, new Meaning("EC の顧客番号", "identifier")),
          Map.entry(CUSTOMER_EMAIL, new Meaning("顧客が会員登録したメールアドレス", "identifier")),
          Map.entry(CUSTOMER_NAME, new Meaning("顧客の氏名", "string")),
          Map.entry(CUSTOMERS + ".registered_on", new Meaning("会員登録した日", "time-or-date")),
          Map.entry(ORDERS + ".order_id", new Meaning("注文番号", "identifier")),
          Map.entry(ORDER_CUSTOMER_ID, new Meaning("注文した顧客の顧客番号", "identifier")),
          Map.entry(ORDER_AMOUNT, new Meaning("注文の合計金額（円）", "amount")),
          Map.entry(ORDERS + ".ordered_at", new Meaning("注文を受け付けた日時", "time-or-date")),
          Map.entry(MEMBER_ID, new Meaning("店舗の会員番号", "identifier")),
          Map.entry(MEMBER_EMAIL, new Meaning("会員が登録したメールアドレス", "identifier")),
          Map.entry(MEMBER_NAME, new Meaning("会員の氏名", "string")),
          Map.entry(MEMBERS + ".joined_on", new Meaning("会員になった日", "time-or-date")),
          Map.entry(STORE_SALES + ".sale_id", new Meaning("売上番号", "identifier")),
          Map.entry(SALE_MEMBER_ID, new Meaning("購入した会員の会員番号。会員以外の購入では空", "identifier")),
          Map.entry(STORE_SALES + ".amount", new Meaning("売上金額（円）", "amount")),
          Map.entry(STORE_SALES + ".sold_at", new Meaning("販売日時", "time-or-date")));

  /** The concept each table's rows and each identifying column stand for. */
  private static final Map<String, String> CONCEPTS =
      Map.ofEntries(
          Map.entry(CUSTOMERS, "customer"),
          Map.entry(MEMBERS, "customer"),
          Map.entry(ORDERS, "order"),
          Map.entry(STORE_SALES, "store-sale"),
          Map.entry(CUSTOMER_ID, "customer"),
          Map.entry(CUSTOMER_EMAIL, "customer"),
          Map.entry(ORDER_CUSTOMER_ID, "customer"),
          Map.entry(ORDERS + ".order_id", "order"),
          Map.entry(MEMBER_ID, "customer"),
          Map.entry(MEMBER_EMAIL, "customer"),
          Map.entry(SALE_MEMBER_ID, "customer"),
          Map.entry(STORE_SALES + ".sale_id", "store-sale"));

  private static final Map<String, String> CONCEPT_MEANINGS =
      Map.of(
          "customer", "EC サイトまたは店舗で買い物をする人",
          "order", "EC サイトでの 1 件の注文",
          "store-sale", "店舗での 1 件の売上");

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
    return input -> {
      var answer = JSON.objectNode();
      var targets = answer.putArray("targets");
      for (var target : input.path("targets")) {
        var ref = target.path("ref").asText();
        var field = FIELDS.get(ref);
        if (field != null) {
          var values = targets.addObject().put("ref", ref).putObject("values");
          values.putObject("meaning").put("value", field.meaning()).put("basis", "the column name");
          values
              .putObject("value-kind")
              .put("value", field.valueKind())
              .put("basis", "the column name");
        }
      }
      return answer.toString();
    };
  }

  /**
   * Concept inference: one customer concept for EC customers and store members and their
   * identifying columns, e-mail addresses and numbers alike; a concept not in use is declared once
   * per call.
   */
  static Function<JsonNode, String> concepts() {
    return input -> {
      var inUse = new HashSet<String>();
      input.path("concepts").forEach(concept -> inUse.add(concept.path("ref").asText()));
      var declared = new HashSet<String>();
      var answer = JSON.objectNode();
      var conceptNodes = answer.putArray("concepts");
      var targetNodes = answer.putArray("targets");
      for (var target : input.path("targets")) {
        var ref = target.path("ref").asText();
        var slug = CONCEPTS.get(ref);
        if (slug == null) {
          continue;
        }
        if (!inUse.contains(slug) && declared.add(slug)) {
          conceptNodes
              .addObject()
              .put("slug", slug)
              .putObject("meaning")
              .put("value", CONCEPT_MEANINGS.get(slug))
              .put("basis", "the glossary");
        }
        targetNodes
            .addObject()
            .put("ref", ref)
            .putObject("concept")
            .put("value", slug)
            .put("basis", "the glossary");
      }
      return answer.toString();
    };
  }
}
