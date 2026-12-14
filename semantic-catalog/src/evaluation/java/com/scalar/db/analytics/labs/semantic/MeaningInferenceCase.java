/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.semantic.TableMetadataObservation.Read;
import com.scalar.db.analytics.labs.semantic.TableMetadataObservation.SourceMetadata;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.ReaderQuestion;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import com.scalar.db.analytics.labs.semantic.model.BuildTask;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ElementKind;
import com.scalar.db.analytics.labs.semantic.policy.PolicyEvaluationModel;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;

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
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
  private static final AtomicLong VERSIONS = new AtomicLong();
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

  /** One check on what a run recorded. */
  private record Check(String name, Function<Run, Outcome> evaluate) {}

  private final List<Check> checks =
      List.of(
          // Row meaning: the comments and the glossary say what one row is.
          allowed("orders-row-kind", ROW, dataset("orders"), Vocabulary.ROW_KIND, "event"),
          allowed(
              "customers-row-kind",
              ROW,
              dataset("customers"),
              Vocabulary.ROW_KIND,
              "current-state"),
          allowed(
              "daily-sales-row-kind",
              ROW,
              dataset("daily_sales"),
              Vocabulary.ROW_KIND,
              "pre-aggregated"),
          read(
              "daily-sales-row-grain",
              ROW,
              dataset("daily_sales"),
              Vocabulary.ROW_GRAIN,
              new ReaderQuestion(
                  "What does one row of daily_sales stand for?",
                  List.of("One day", "One order", "One customer on one day"),
                  0)),
          read(
              "orders-row-inclusion",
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
              FIELD,
              field("orders", "total_amount"),
              Vocabulary.VALUE_KIND,
              "amount"),
          allowed(
              "total-amount-unit", FIELD, field("orders", "total_amount"), Vocabulary.UNIT, "JPY"),
          read(
              "total-amount-meaning",
              FIELD,
              field("orders", "total_amount"),
              Vocabulary.MEANING,
              new ReaderQuestion(
                  "Does total_amount include consumption tax?",
                  List.of("Yes", "No", "The statement does not say"),
                  0)),
          allowed(
              "status-value-kind",
              FIELD,
              field("orders", "status"),
              Vocabulary.VALUE_KIND,
              "classification"),
          allowed(
              "email-value-kind",
              FIELD,
              field("customers", "email"),
              Vocabulary.VALUE_KIND,
              "identifier"),
          read(
              "shipped-on-null-meaning",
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
          absent("customer-id-has-no-unit", FIELD, field("orders", "customer_id"), Vocabulary.UNIT),
          // Demo rehearsal: one malformed answer failed the whole field meaning run. A run that
          // failed without any answer from the model, such as when it could not be reached, says
          // nothing about that, so it has no answer rather than failing.
          new Check(
              "field-meaning-run-completes",
              run ->
                  run.failure(FIELD)
                      .<Outcome>map(
                          reason ->
                              run.model().lastAnswer(FIELD).isPresent()
                                  ? new Outcome.Failed(FIELD + " failed: " + reason)
                                  : new Outcome.NoAnswer(FIELD + " failed: " + reason))
                      .orElseGet(Outcome.Passed::new)));

  @Override
  public String name() {
    return "ec-orders-meaning";
  }

  @Override
  public List<String> checks() {
    return checks.stream().map(Check::name).toList();
  }

  @Override
  public Map<String, Outcome> run(Models models) {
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
                  new AskingConsent(), data, model, ModelInputSettings.defaults()),
              BuildRun.drain(),
              task -> {});
      var run = new Run(scenario, summary, model, models.reader());
      var outcomes = new LinkedHashMap<String, Outcome>();
      checks.forEach(check -> outcomes.put(check.name(), check.evaluate().apply(run)));
      return outcomes;
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  // Checks

  /** An element by its identifier, resolved against the run's domain. */
  private record Element(ElementKind kind, String identifier) {}

  private static Element dataset(String table) {
    return new Element(ElementKind.DATASET, "shop.public." + table);
  }

  private static Element field(String table, String column) {
    return new Element(ElementKind.FIELD, "shop.public." + table + "." + column);
  }

  /** Every value proposed at the Fact Address is one of the allowed values. */
  private static Check allowed(
      String name, String generator, Element element, String predicate, String... allowed) {
    var values = Set.of(allowed);
    return new Check(
        name,
        run ->
            run.proposed(generator, element, predicate)
                .map(
                    facts -> {
                      var outside =
                          facts.stream()
                              .map(fact -> text(fact.value()))
                              .filter(value -> !values.contains(value))
                              .toList();
                      return outside.isEmpty()
                          ? (Outcome) new Outcome.Passed()
                          : new Outcome.Failed(
                              predicate
                                  + " of "
                                  + element.identifier()
                                  + " is "
                                  + outside
                                  + ", not one of "
                                  + values);
                    })
                .orElseGet(() -> run.missing(generator, element, predicate)));
  }

  /** A reader given only the proposed value answers a question about the data correctly. */
  private static Check read(
      String name, String generator, Element element, String predicate, ReaderQuestion question) {
    return new Check(
        name,
        run ->
            run.proposed(generator, element, predicate)
                .map(
                    facts ->
                        question.ask(
                            run.reader(),
                            "The "
                                + predicate
                                + " of "
                                + element.identifier()
                                + " is: "
                                + facts.stream()
                                    .map(fact -> text(fact.value()))
                                    .collect(Collectors.joining(" / "))))
                .orElseGet(() -> run.missing(generator, element, predicate)));
  }

  /** Nothing is proposed at the Fact Address. */
  private static Check absent(String name, String generator, Element element, String predicate) {
    return new Check(
        name,
        run -> {
          if (run.failure(generator).isPresent()) {
            return run.missing(generator, element, predicate);
          }
          var facts = run.facts(element, predicate);
          return facts.isEmpty()
              ? new Outcome.Passed()
              : new Outcome.Failed(
                  predicate
                      + " of "
                      + element.identifier()
                      + " was proposed: "
                      + facts.stream().map(fact -> text(fact.value())).toList());
        });
  }

  private static String text(JsonNode value) {
    return value.isTextual() ? value.asText() : value.toString();
  }

  /** What one run recorded. */
  private record Run(
      Scenario scenario, BuildRun.Summary summary, RoutedModel model, LanguageModel reader) {
    /** Why the Generator's run failed, if it did; a run that never started counts as failed. */
    Optional<String> failure(String generator) {
      var runs =
          summary.finished().stream()
              .filter(
                  task ->
                      task.work() instanceof BuildTask.Work.GeneratorRun run
                          && run.generator().equals(generator))
              .toList();
      if (runs.isEmpty()) {
        return Optional.of("it did not run");
      }
      return runs.stream()
          .map(BuildTask::status)
          .filter(BuildTask.Status.Failed.class::isInstance)
          .map(status -> ((BuildTask.Status.Failed) status).reason())
          .findFirst()
          .map(
              reason ->
                  model
                      .lastAnswer(generator)
                      .map(answer -> reason + "; the model's last answer: " + answer)
                      .orElse(reason));
    }

    List<FactRevision> facts(Element element, String predicate) {
      return EcPosSample.facts(
          scenario, EcPosSample.element(scenario, element.kind(), element.identifier()), predicate);
    }

    /** The Facts proposed at the address; empty when there are none or the Generator failed. */
    Optional<List<FactRevision>> proposed(String generator, Element element, String predicate) {
      if (failure(generator).isPresent()) {
        return Optional.empty();
      }
      var facts = facts(element, predicate);
      return facts.isEmpty() ? Optional.empty() : Optional.of(facts);
    }

    /** No answer when the Generator failed; a failure when it ran and proposed nothing here. */
    Outcome missing(String generator, Element element, String predicate) {
      return failure(generator)
          .<Outcome>map(reason -> new Outcome.NoAnswer(generator + " failed: " + reason))
          .orElseGet(
              () ->
                  new Outcome.Failed(
                      "no " + predicate + " of " + element.identifier() + " was proposed"));
    }
  }

  // Input

  /** The shop's data in an in-memory DuckDB, under the names the table metadata gives. */
  private static DuckDbConstructionSql data() {
    return new DuckDbConstructionSql(1000)
        .run(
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
  }

  private static void registerTables(Scenario s) {
    register(
        s,
        "customers",
        "会員登録した EC の顧客",
        "customer_id",
        column("customer_id", "int", false),
        column("email", "text", false),
        column("registered_on", "date", false));
    register(
        s,
        "orders",
        "EC の注文",
        "order_id",
        column("order_id", "int", false),
        column("customer_id", "int", false),
        column("total_amount", "int", false),
        column("status", "text", false),
        column("ordered_at", "timestamp", false),
        column("shipped_on", "date", true));
    register(
        s,
        "daily_sales",
        "日次売上",
        "sales_date",
        column("sales_date", "date", false),
        column("order_count", "int", false),
        column("total_amount", "int", false));
  }

  private static ObjectNode column(String name, String kind, boolean nullable) {
    return JSON.objectNode()
        .put("name", name)
        .put("nullable", nullable)
        .put("dataSourceType", kind)
        .set("analyticsType", JSON.objectNode().put("kind", kind));
  }

  /** Registers a table with its primary key and comment, as the PostgreSQL connector reads them. */
  private static void register(
      Scenario s, String table, String comment, String key, ObjectNode... columns) {
    var identifier = "shop.public." + table;
    var metadata = JSON.objectNode();
    metadata.putArray("table").add("public").add(table);
    metadata.put("kind", "table");
    var array = metadata.putArray("columns");
    for (var index = 0; index < columns.length; index++) {
      array.add(columns[index].put("ordinal", index + 1));
    }
    metadata.put("columnsMayBeHidden", false);
    var primaryKey =
        metadata
            .putObject("constraints")
            .put("state", "value")
            .putArray("value")
            .addObject()
            .put("kind", "primary-key")
            .put("name", table + "_pkey")
            .put("enforced", true);
    primaryKey.putArray("columns").add(key);
    var version = VERSIONS.incrementAndGet();
    s.store.registerTableMetadata(
        s.domain,
        "app",
        new TableMetadataObservation(
            identifier,
            Optional.of(Scenario.table(identifier)),
            version,
            new Read(
                true,
                metadata,
                new SourceMetadata(
                    "postgresql", JSON.objectNode().put("comment", comment).set("table", metadata)),
                Scenario.SCHEMA,
                Instant.parse("2026-11-16T00:00:00Z")),
            JSON.objectNode(),
            "digest-" + version));
  }

  /** Asks for consent on every candidate, so what the Generators proposed stays as proposed. */
  private static final class AskingConsent implements PolicyEvaluationModel {
    @Override
    public JsonNode version() {
      return JSON.objectNode().put("model", "asking-consent");
    }

    @Override
    public Decision evaluate(Subject subject) {
      return new Decision.RequestConsent("an evaluation", JSON.objectNode());
    }
  }
}
