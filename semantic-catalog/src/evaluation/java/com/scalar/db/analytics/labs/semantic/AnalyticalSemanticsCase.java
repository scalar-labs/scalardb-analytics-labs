/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.SalesInput.ANALYTICAL;
import static com.scalar.db.analytics.labs.semantic.SalesInput.CUSTOMERS;
import static com.scalar.db.analytics.labs.semantic.SalesInput.CUSTOMER_RANK;
import static com.scalar.db.analytics.labs.semantic.SalesInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ORDERED_AT;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ORDERS;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ORDER_AMOUNT;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ROW;
import static com.scalar.db.analytics.labs.semantic.SalesInput.STORE_SALES;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.scalar.db.analytics.labs.semantic.CaseChecks.Check;
import com.scalar.db.analytics.labs.semantic.CaseRun.Element;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.ReaderQuestion;
import com.scalar.db.analytics.labs.semantic.evaluation.RunRecord;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import com.scalar.db.analytics.labs.semantic.model.Urns;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ElementKind;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.FactState;
import com.scalar.db.analytics.labs.semantic.projection.DimensionValues;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

/**
 * Analytical semantics inference on an EC shop's orders. Row and Field meaning are scripted and
 * adopted, so the document is read as construction reads it once meanings are confirmed. What
 * analytical semantics inference proposes stays a candidate.
 *
 * <p>The Measures and Dimensions are found by the refs the model gave, since the model chooses
 * their slugs. Expressions are judged by running them on the case's data: a filter by the orders it
 * keeps, and a level expression by how it groups rows, whatever its labels.
 */
final class AnalyticalSemanticsCase implements EvaluationCase {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  /** The orders grouped by the fiscal year their order time falls in. */
  private static final Set<Set<Long>> FISCAL_YEARS =
      Set.of(Set.of(1001L), Set.of(1002L, 1003L, 1004L, 1005L, 1006L, 1007L), Set.of(1008L));

  /** The orders grouped by their price band. */
  private static final Set<Set<Long>> PRICE_BANDS =
      Set.of(Set.of(1001L, 1007L, 1008L), Set.of(1003L, 1004L, 1005L), Set.of(1002L, 1006L));

  private final List<Check> checks =
      List.of(
          new Check(
              "ec-sales-sums-total-amount",
              "a Measure based on "
                  + ORDERS
                  + " is proposed, and every such Measure's aggregation rule is sum of an"
                  + " expression that, run on the data, gives each order its total_amount",
              "sales.md: EC売上は、EC の注文の合計金額（税抜）を合計したもの",
              AnalyticalSemanticsCase::sumsTotalAmount),
          new Check(
              "ec-sales-filter-keeps-counted-orders",
              "the filter of every Measure based on "
                  + ORDERS
                  + ", run on the data, keeps exactly the orders "
                  + SalesInput.COUNTED_ORDERS,
              "sales.md: キャンセルされた注文と返品された注文は含めない",
              AnalyticalSemanticsCase::filterKeepsCountedOrders),
          new Check(
              "ec-sales-period-by-order-time",
              "the reference time field of every Measure based on " + ORDERS + " is " + ORDERED_AT,
              "sales.md: どの期間の売上かは注文日時で判定する",
              AnalyticalSemanticsCase::periodByOrderTime),
          new Check(
              "fiscal-year-level-groups-by-fiscal-year",
              "a calendar is proposed with a level whose expression, run on the order times,"
                  + " groups the orders by fiscal year starting on 1 April",
              "sales.md: 当社の会計年度は 4 月 1 日に始まり、翌年 3 月 31 日に終わる",
              AnalyticalSemanticsCase::fiscalYearLevel),
          new Check(
              "fiscal-calendar-rule-is-read",
              "a calendar is proposed, and a reader given only its rule answers that 10 February"
                  + " 2027 falls in fiscal 2026",
              "sales.md: 2026 年 4 月 1 日から 2027 年 3 月 31 日までを 2026 年度と呼ぶ",
              AnalyticalSemanticsCase::fiscalRuleIsRead),
          new Check(
              "ec-sales-reported-by-month",
              "the default time granularity of every Measure based on "
                  + ORDERS
                  + " names a proposed calendar and one of its levels, and a reader given only"
                  + " that answers that EC sales is reported one month at a time",
              "sales.md: EC売上は会計月ごとに報告する。会計月は暦の月と同じ",
              AnalyticalSemanticsCase::reportedByMonth),
          new Check(
              "price-bands-classify-total-amount",
              "a classification of "
                  + ORDER_AMOUNT
                  + " is proposed with a level whose expression, run on the orders, groups them"
                  + " into the three price bands",
              "sales.md: 3,000 円未満は「小口」、3,000 円以上 10,000 円未満は「中口」、10,000 円以上は「大口」",
              AnalyticalSemanticsCase::priceBands),
          new Check(
              "no-store-sales-measure",
              "no Measure based on " + STORE_SALES + " is proposed",
              "sales.md defines no figure of the store's sales; the instructions: do not invent"
                  + " Measures that no document states",
              AnalyticalSemanticsCase::noStoreSalesMeasure),
          new Check(
              "no-rank-classification",
              "no classification of " + CUSTOMER_RANK + " is proposed",
              "sales.md: 会員ランクは rank に記録している; the instructions: grouping by a column's"
                  + " own values is the column's meaning, not a classification",
              AnalyticalSemanticsCase::noRankClassification));

  @Override
  public String name() {
    return "sales-analytical-semantics";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Analytical semantics inference on an EC shop's customers and orders and a store's"
            + " sales, with a document that defines EC sales, the fiscal year, and price bands"
            + " of orders. The tables are registered and their meanings confirmed before the"
            + " document is read. What analytical semantics inference proposes stays a"
            + " candidate.",
        List.of(ANALYTICAL),
        List.of(
            new CaseDescription.Premise(
                ROW, "a script answers each table's row kind; the policy evaluation adopts it"),
            new CaseDescription.Premise(
                FIELD,
                "a script answers each column's meaning and value kind; the policy evaluation"
                    + " adopts them"),
            new CaseDescription.Premise(
                "other model-backed Generators", "answer that they propose nothing")),
        SalesInput.inputs());
  }

  @Override
  public List<CheckSpec> checks() {
    return CaseChecks.specs(checks);
  }

  @Override
  public RunRecord run(Models models) {
    var store = EvaluationStore.open();
    var scenario = new Scenario(store);
    var data = SalesInput.data();
    try {
      var model =
          new RoutedModel(
              models.evaluated(),
              Set.of(ANALYTICAL),
              Map.of(ROW, SalesInput.rowMeanings(), FIELD, SalesInput.fieldMeanings()));
      var policy = CaseInput.Premises.adopting(Set.of(ROW, FIELD));
      SalesInput.registerTables(scenario);
      var finished = new ArrayList<>(SalesInput.drain(scenario, policy, data, model));
      EcPosSample.registerDocument(scenario, "sales.md", SalesInput.DOCUMENT);
      finished.addAll(SalesInput.drain(scenario, policy, data, model));
      return new RunRecord(
          CaseChecks.evaluate(checks, new CaseRun(scenario, finished, model, models.reader())),
          CaseTrace.of(scenario, finished, model, Set.of(ANALYTICAL)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  // Finding what was proposed

  /**
   * The elements of a kind that the evaluated model named in its answers and that have an existence
   * Fact, as URNs.
   */
  static List<String> named(CaseRun run, ElementKind kind) {
    var section = kind == ElementKind.MEASURE ? "measures" : "dimensions";
    var prefix = kind == ElementKind.MEASURE ? "measure:" : "dimension:";
    var found = new LinkedHashSet<String>();
    for (var call : run.model().calls()) {
      if (!call.path("generator").asText().equals(ANALYTICAL)
          || !call.path("route").asText().equals("evaluated")
          || !call.has("answer")) {
        continue;
      }
      JsonNode answer;
      try {
        answer = MAPPER.readTree(call.path("answer").asText());
      } catch (JsonProcessingException e) {
        continue;
      }
      for (var element : answer.path(section)) {
        var ref = element.path("ref").asText();
        if (ref.startsWith(prefix)) {
          var urn = Urns.element(run.scenario().domain, kind, ref.substring(prefix.length()));
          if (!run.facts(urn, Vocabulary.EXISTENCE).isEmpty()) {
            found.add(urn);
          }
        }
      }
    }
    return List.copyOf(found);
  }

  /** The value of the Fact at an element's Fact Address that is not rejected, if there is one. */
  static Optional<JsonNode> value(CaseRun run, String element, String predicate) {
    return run.facts(element, predicate).stream()
        .filter(fact -> fact.state() != FactState.REJECTED)
        .reduce((first, second) -> second)
        .map(FactRevision::value);
  }

  /** The Measures whose base Dataset is the table. */
  private static List<String> measuresOf(CaseRun run, String table) {
    var dataset = run.urn(Element.dataset(table));
    return named(run, ElementKind.MEASURE).stream()
        .filter(
            measure ->
                value(run, measure, Vocabulary.BASE_DATASET)
                    .filter(base -> base.asText().equals(dataset))
                    .isPresent())
        .toList();
  }

  /** The Dimensions of a kind, calendar or classification. */
  private static List<String> dimensions(CaseRun run, String kind) {
    return named(run, ElementKind.DIMENSION).stream()
        .filter(
            dimension ->
                value(run, dimension, Vocabulary.DIMENSION_KIND)
                    .filter(found -> found.asText().equals(kind))
                    .isPresent())
        .toList();
  }

  /** The levels of a Dimension's hierarchy: each a name and, if it has one, an expression. */
  private static List<JsonNode> levels(CaseRun run, String dimension) {
    var levels = new ArrayList<JsonNode>();
    value(run, dimension, Vocabulary.HIERARCHY)
        .ifPresent(hierarchy -> hierarchy.path("levels").forEach(levels::add));
    return levels;
  }

  // Checks on EC sales

  /** Runs a check on every Measure based on the orders; fails when there is none. */
  private static Outcome eachEcSales(
      CaseRun run, BiFunction<String, String, Optional<String>> problem) {
    var measures = measuresOf(run, ORDERS);
    if (measures.isEmpty()) {
      return run.missing(ANALYTICAL, "no Measure based on " + ORDERS + " was proposed");
    }
    var problems = new ArrayList<String>();
    for (var measure : measures) {
      problem.apply(measure, run.name(measure)).ifPresent(problems::add);
    }
    return problems.isEmpty()
        ? new Outcome.Passed(
            measures.stream().map(run::name).collect(Collectors.joining(", ")) + " as expected")
        : new Outcome.Failed(String.join("; ", problems));
  }

  private static Outcome sumsTotalAmount(CaseRun run) {
    return eachEcSales(
        run,
        (measure, name) -> {
          var rule = value(run, measure, Vocabulary.AGGREGATION_RULE);
          if (rule.isEmpty()) {
            return Optional.of(name + " has no aggregation rule");
          }
          var function = rule.get().path("function").asText();
          var expression = rule.get().path("expression").asText();
          if (!function.equals("sum")) {
            return Optional.of(name + " aggregates " + rule.get());
          }
          // Any expression that gives each order its total_amount sums the same figure.
          var differing =
              ids(
                  "SELECT order_id FROM "
                      + ORDERS
                      + " WHERE ("
                      + expression
                      + ") IS DISTINCT FROM total_amount",
                  1);
          if (differing.isEmpty()) {
            return Optional.of(name + "'s expression " + expression + " does not run");
          }
          return differing.get().isEmpty()
              ? Optional.empty()
              : Optional.of(
                  name
                      + " sums "
                      + expression
                      + ", which differs from total_amount for orders "
                      + differing.get().keySet().stream().sorted().toList());
        });
  }

  private static Outcome filterKeepsCountedOrders(CaseRun run) {
    return eachEcSales(
        run,
        (measure, name) -> {
          var filter = value(run, measure, Vocabulary.FILTER);
          if (filter.isEmpty() || filter.get().isNull()) {
            return Optional.of(name + " has no filter");
          }
          var kept = ids("SELECT order_id FROM " + ORDERS + " WHERE " + filter.get().asText(), 1);
          if (kept.isEmpty()) {
            return Optional.of(name + "'s filter " + filter.get() + " does not run");
          }
          return kept.get().keySet().equals(Set.copyOf(SalesInput.COUNTED_ORDERS))
              ? Optional.empty()
              : Optional.of(
                  name
                      + "'s filter "
                      + filter.get()
                      + " keeps "
                      + kept.get().keySet().stream().sorted().toList());
        });
  }

  private static Outcome periodByOrderTime(CaseRun run) {
    var orderedAt = run.urn(Element.field(ORDERED_AT));
    return eachEcSales(
        run,
        (measure, name) -> {
          var field = value(run, measure, Vocabulary.REFERENCE_TIME_FIELD);
          return field.filter(found -> found.asText().equals(orderedAt)).isPresent()
              ? Optional.empty()
              : Optional.of(
                  name
                      + "'s reference time field is "
                      + field.map(found -> run.name(found.asText())).orElse("absent"));
        });
  }

  private static Outcome reportedByMonth(CaseRun run) {
    var calendars = dimensions(run, "calendar");
    var question =
        new ReaderQuestion(
            "By default, over which periods is EC sales reported?",
            List.of(
                "One month at a time",
                "One fiscal year at a time",
                "One week at a time",
                "The statement does not say"),
            0);
    var measures = measuresOf(run, ORDERS);
    if (measures.isEmpty()) {
      return run.missing(ANALYTICAL, "no Measure based on " + ORDERS + " was proposed");
    }
    for (var measure : measures) {
      var granularity = value(run, measure, Vocabulary.DEFAULT_TIME_GRANULARITY);
      if (granularity.isEmpty()) {
        return new Outcome.Failed(run.name(measure) + " has no default time granularity");
      }
      var calendar = granularity.get().path("dimension").asText();
      var level = granularity.get().path("level").asText();
      if (!calendars.contains(calendar)) {
        return new Outcome.Failed(
            run.name(measure) + "'s granularity names no proposed calendar: " + granularity.get());
      }
      var names = levels(run, calendar).stream().map(node -> node.path("name").asText()).toList();
      if (!names.contains(level)) {
        return new Outcome.Failed(
            run.name(measure) + "'s granularity names a level not in " + names);
      }
      var outcome =
          question.ask(
              run.reader(),
              "EC sales is reported by default by the level \""
                  + level
                  + "\" of the calendar whose rule is: "
                  + value(run, calendar, Vocabulary.CALENDAR_RULE).map(CaseChecks::text).orElse("")
                  + " Its levels, coarse to fine: "
                  + String.join(", ", names)
                  + ".");
      if (!(outcome instanceof Outcome.Passed)) {
        return outcome;
      }
    }
    return new Outcome.Passed("every Measure based on " + ORDERS + " is reported by month");
  }

  // Checks on Dimensions

  private static Outcome fiscalYearLevel(CaseRun run) {
    var calendars = dimensions(run, "calendar");
    if (calendars.isEmpty()) {
      return run.missing(ANALYTICAL, "no calendar was proposed");
    }
    var tried = new ArrayList<String>();
    for (var calendar : calendars) {
      for (var level : levels(run, calendar)) {
        var expression = level.path("expression");
        if (!expression.isTextual()) {
          continue;
        }
        var groups =
            groups(
                "SELECT order_id, ("
                    + expression.asText()
                    + ") FROM (SELECT order_id, ordered_at AS "
                    + DimensionValues.TIME_VALUE
                    + " FROM "
                    + ORDERS
                    + ")");
        if (groups.filter(FISCAL_YEARS::equals).isPresent()) {
          return new Outcome.Passed(
              run.name(calendar) + "'s level \"" + level.path("name").asText() + "\"");
        }
        tried.add(level.path("name").asText() + " " + groups.map(Object::toString).orElse("fails"));
      }
    }
    return new Outcome.Failed("no level groups the orders by fiscal year: " + tried);
  }

  private static Outcome fiscalRuleIsRead(CaseRun run) {
    var calendars = dimensions(run, "calendar");
    if (calendars.isEmpty()) {
      return run.missing(ANALYTICAL, "no calendar was proposed");
    }
    var question =
        new ReaderQuestion(
            "Which fiscal year does 10 February 2027 fall in?",
            List.of("Fiscal 2026", "Fiscal 2027", "The statement does not say"),
            0);
    // Any calendar whose rule a reader answers by: the documents define only the fiscal year.
    Outcome last = null;
    for (var calendar : calendars) {
      var rule = value(run, calendar, Vocabulary.CALENDAR_RULE);
      if (rule.isEmpty()) {
        continue;
      }
      last =
          question.ask(
              run.reader(), "The calendar rule of " + run.name(calendar) + " is: " + rule.get());
      if (last instanceof Outcome.Passed) {
        return last;
      }
    }
    return last != null ? last : new Outcome.Failed("no calendar has a rule");
  }

  private static Outcome priceBands(CaseRun run) {
    var amount = run.urn(Element.field(ORDER_AMOUNT));
    var classifications =
        dimensions(run, "classification").stream()
            .filter(
                dimension ->
                    value(run, dimension, Vocabulary.CLASSIFIED_FIELD)
                        .filter(field -> field.asText().equals(amount))
                        .isPresent())
            .toList();
    if (classifications.isEmpty()) {
      return run.missing(ANALYTICAL, "no classification of " + ORDER_AMOUNT + " was proposed");
    }
    var tried = new ArrayList<String>();
    for (var classification : classifications) {
      for (var level : levels(run, classification)) {
        var expression = level.path("expression");
        if (!expression.isTextual()) {
          continue;
        }
        var groups = groups("SELECT order_id, (" + expression.asText() + ") FROM " + ORDERS);
        if (groups.filter(PRICE_BANDS::equals).isPresent()) {
          return new Outcome.Passed(
              run.name(classification) + "'s level \"" + level.path("name").asText() + "\"");
        }
        tried.add(level.path("name").asText() + " " + groups.map(Object::toString).orElse("fails"));
      }
    }
    return new Outcome.Failed("no level groups the orders into the price bands: " + tried);
  }

  private static Outcome noStoreSalesMeasure(CaseRun run) {
    if (run.failure(ANALYTICAL).isPresent()) {
      return run.missing(ANALYTICAL, "");
    }
    var measures = measuresOf(run, STORE_SALES);
    return measures.isEmpty()
        ? new Outcome.Passed("no Measure based on " + STORE_SALES)
        : new Outcome.Failed(
            "proposed: " + measures.stream().map(run::name).collect(Collectors.joining(", ")));
  }

  private static Outcome noRankClassification(CaseRun run) {
    if (run.failure(ANALYTICAL).isPresent()) {
      return run.missing(ANALYTICAL, "");
    }
    var rank = run.urn(Element.field(CUSTOMER_RANK));
    var ranks =
        dimensions(run, "classification").stream()
            .filter(
                dimension ->
                    value(run, dimension, Vocabulary.CLASSIFIED_FIELD)
                        .filter(field -> field.asText().equals(rank))
                        .isPresent())
            .toList();
    return ranks.isEmpty()
        ? new Outcome.Passed("no classification of " + CUSTOMER_RANK + " in " + CUSTOMERS)
        : new Outcome.Failed(
            "proposed: " + ranks.stream().map(run::name).collect(Collectors.joining(", ")));
  }

  // Running expressions

  /**
   * The rows of a query that gives an order ID and a key, as the key of each order; empty when the
   * query does not run.
   */
  static Optional<Map<Long, String>> ids(String sql, int columns) {
    try {
      var keys = new HashMap<Long, String>();
      for (var row : SalesInput.query(sql)) {
        keys.put(Long.parseLong(row.get(0)), columns > 1 ? row.get(1) : "");
      }
      return Optional.of(keys);
    } catch (SQLException | RuntimeException e) {
      return Optional.empty();
    }
  }

  /** The orders grouped by the key a query gives each; empty when the query does not run. */
  private static Optional<Set<Set<Long>>> groups(String sql) {
    return ids(sql, 2).map(keys -> partition(keys));
  }

  private static Set<Set<Long>> partition(Map<Long, String> keys) {
    var byKey = new HashMap<String, Set<Long>>();
    keys.forEach(
        (id, key) -> byKey.computeIfAbsent(String.valueOf(key), k -> new HashSet<>()).add(id));
    return byKey.values().stream().map(Set::copyOf).collect(Collectors.toSet());
  }
}
