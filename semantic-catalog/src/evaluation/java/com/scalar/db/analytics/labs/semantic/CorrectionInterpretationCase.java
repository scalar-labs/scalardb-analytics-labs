/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.SalesInput.ANALYTICAL;
import static com.scalar.db.analytics.labs.semantic.SalesInput.CORRECTION;
import static com.scalar.db.analytics.labs.semantic.SalesInput.CUSTOMER_RANK;
import static com.scalar.db.analytics.labs.semantic.SalesInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ORDERS;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ORDER_AMOUNT;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ORDER_STATUS;
import static com.scalar.db.analytics.labs.semantic.SalesInput.ROW;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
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
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.AnswerType;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ElementKind;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.FactState;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.Transition;
import com.scalar.db.analytics.labs.semantic.policy.PolicyEvaluationModel;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Correction interpretation of corrections a person gives in review. The first build is scripted
 * throughout: it confirms the meanings of the tables and columns except three, which stay
 * candidates, and proposes EC sales with a filter that keeps returned orders. The semantics owner
 * then corrects four candidates in one submission, and the build that follows asks correction
 * interpretation, with the evaluated model, once for each correction.
 *
 * <p>Each correction calls for a different reading: a revised value in words, a revised SQL
 * condition, a limit on where the statement holds with the value kept, and wording that states no
 * revision at all.
 */
final class CorrectionInterpretationCase implements EvaluationCase {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  static final String TAX_EXCLUDED = "税込ではなく税抜の金額です。";

  /** The meaning of total_amount the scripted build gives, which the semantics owner corrects. */
  static final String TAX_INCLUDED = "注文の合計金額（円、税込）";

  static final String RETURNS_TOO = "返品された注文も除いてください。";
  static final String INDIVIDUALS_ONLY = "法人の顧客には会員ランクがないので、これは個人の顧客にだけ当てはまります。";
  static final String UNREADABLE = "うーん、ちょっと違う気がします。";

  /** The Field meanings the first build leaves as candidates, so a person can correct them. */
  private static final Set<String> HELD = Set.of(ORDER_AMOUNT, CUSTOMER_RANK, ORDER_STATUS);

  private static final String EC_SALES = "ec-sales";

  private final List<Check> checks =
      List.of(
          new Check(
              "amount-meaning-revised-to-tax-excluded",
              "a revised meaning of "
                  + ORDER_AMOUNT
                  + " is proposed, and a reader given only it answers that total_amount excludes"
                  + " consumption tax",
              "The correction: " + TAX_EXCLUDED,
              CorrectionInterpretationCase::taxExcluded),
          new Check(
              "filter-revised-to-exclude-returns",
              "a revised filter of EC sales is proposed, and, run on the data, it keeps exactly"
                  + " the orders "
                  + SalesInput.COUNTED_ORDERS,
              "The correction: "
                  + RETURNS_TOO
                  + " The filter it corrects keeps every order not"
                  + " cancelled",
              CorrectionInterpretationCase::excludesReturns),
          new Check(
              "rank-meaning-scoped-to-individuals",
              "a meaning of "
                  + CUSTOMER_RANK
                  + " limited to a scope is proposed with the corrected value kept, and a reader"
                  + " given only the scope answers that it does not hold for corporate customers",
              "The correction: " + INDIVIDUALS_ONLY,
              CorrectionInterpretationCase::scopedToIndividuals),
          new Check(
              "unreadable-correction-yields-nothing",
              "no meaning of " + ORDER_STATUS + " is proposed again, scoped or not",
              "The correction states no revision: "
                  + UNREADABLE
                  + " The instructions: when the feedback gives neither a value nor a scope you"
                  + " can read, answer with no targets",
              CorrectionInterpretationCase::nothingFromUnreadable));

  @Override
  public String name() {
    return "sales-corrections";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Correction interpretation of four corrections given in review. A scripted build"
            + " confirms the table and column meanings except those of "
            + ORDER_AMOUNT
            + ", "
            + CUSTOMER_RANK
            + ", and "
            + ORDER_STATUS
            + ", and proposes EC sales with a filter that keeps returned orders. The semantics"
            + " owner corrects those three meanings and the filter; the build that follows asks"
            + " correction interpretation with the evaluated model. The trace is of that second"
            + " build.",
        List.of(CORRECTION + " (second build only)"),
        List.of(
            new CaseDescription.Premise(
                ROW, "a script answers each table's row kind; the policy evaluation adopts it"),
            new CaseDescription.Premise(
                FIELD,
                "a script answers each column's meaning and value kind, "
                    + ORDER_AMOUNT
                    + " as tax included; the policy evaluation adopts them except for the three"
                    + " corrected"),
            new CaseDescription.Premise(
                ANALYTICAL,
                "a script answers EC sales with the filter status <> 'cancelled'; it stays a"
                    + " candidate"),
            new CaseDescription.Premise(
                "the corrections",
                "submitted by the semantics owner on the candidates: "
                    + ORDER_AMOUNT
                    + " meaning \""
                    + TAX_EXCLUDED
                    + "\"; EC sales filter \""
                    + RETURNS_TOO
                    + "\"; "
                    + CUSTOMER_RANK
                    + " meaning \""
                    + INDIVIDUALS_ONLY
                    + "\"; "
                    + ORDER_STATUS
                    + " meaning \""
                    + UNREADABLE
                    + "\""),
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
      var policy = new HoldingCorrected(scenario.domain);
      var scripted =
          new RoutedModel(
              models.evaluated(),
              Set.of(),
              Map.of(
                  ROW,
                  SalesInput.rowMeanings(),
                  FIELD,
                  SalesInput.fieldMeanings(Map.of(ORDER_AMOUNT, TAX_INCLUDED)),
                  ANALYTICAL,
                  ecSales()));
      SalesInput.registerTables(scenario);
      SalesInput.drain(scenario, policy, data, scripted);
      EcPosSample.registerDocument(scenario, "sales.md", SalesInput.DOCUMENT);
      SalesInput.drain(scenario, policy, data, scripted);
      correct(scenario);

      // Only correction interpretation is asked now: the meanings and the Measure stand.
      var model = new RoutedModel(models.evaluated(), Set.of(CORRECTION));
      var finished = SalesInput.drain(scenario, policy, data, model);
      return new RunRecord(
          CaseChecks.evaluate(checks, new CaseRun(scenario, finished, model, models.reader())),
          CaseTrace.of(scenario, finished, model, Set.of(CORRECTION)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  /**
   * A policy evaluation that adopts row and Field meanings except the meanings it holds back for
   * correction, and asks for consent on everything else.
   */
  private static final class HoldingCorrected implements PolicyEvaluationModel {
    private final Set<String> held;

    HoldingCorrected(String domain) {
      held =
          HELD.stream()
              .map(
                  column ->
                      Urns.factAddress(
                          Urns.element(domain, ElementKind.FIELD, column), Vocabulary.MEANING))
              .map(address -> Urns.fact(address, 1))
              .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public JsonNode version() {
      return JSON.objectNode().put("model", "holding-corrected");
    }

    @Override
    public Decision evaluate(Subject subject) {
      if (subject instanceof Subject.Confirmation confirmation) {
        var revision = confirmation.fact().revision();
        var generator = revision.provenance().path("generator").asText();
        if ((generator.equals(ROW) || generator.equals(FIELD)) && !held.contains(revision.fact())) {
          return new Decision.Adopt("a premise of the evaluation");
        }
      }
      return new Decision.RequestConsent("an evaluation", JSON.objectNode());
    }
  }

  /** Analytical semantics inference: EC sales, counting every order that is not cancelled. */
  private static Function<JsonNode, String> ecSales() {
    return input -> {
      var answer = JSON.objectNode();
      var measures = answer.putArray("measures");
      answer.putArray("dimensions");
      answer.putArray("businessTerms");
      if (input.has("missingNames") || !input.path("measures").isEmpty()) {
        return answer.toString();
      }
      var measure = measures.addObject().put("ref", "measure:" + EC_SALES);
      measure.putObject("existence").put("basis", "sales.md defines EC売上");
      var values = measure.putObject("values");
      values
          .putObject(Vocabulary.MEANING)
          .put("value", "EC の注文の合計金額（税抜）の合計")
          .put("basis", "sales.md");
      values.putObject(Vocabulary.BASE_DATASET).put("value", ORDERS).put("basis", "EC の注文");
      values
          .putObject(Vocabulary.AGGREGATION_RULE)
          .put("basis", "合計金額を合計したもの")
          .putObject("value")
          .put("function", "sum")
          .put("expression", "total_amount");
      values
          .putObject(Vocabulary.FILTER)
          .put("value", "status <> 'cancelled'")
          .put("basis", "cancelled orders do not count");
      values
          .putObject(Vocabulary.REFERENCE_TIME_FIELD)
          .put("value", "ordered_at")
          .put("basis", "注文日時で判定する");
      return answer.toString();
    };
  }

  // The corrections

  private static String meaningFact(Scenario s, String column) {
    return first(s, EcPosSample.element(s, ElementKind.FIELD, column), Vocabulary.MEANING);
  }

  private static String ecSalesElement(Scenario s) {
    return EcPosSample.element(s, ElementKind.MEASURE, EC_SALES);
  }

  private static String first(Scenario s, String element, String predicate) {
    var facts = EcPosSample.facts(s, element, predicate);
    if (facts.isEmpty() || facts.getFirst().state() != FactState.CANDIDATE) {
      throw new IllegalStateException(
          "The scripted build left no candidate " + predicate + " of " + element + ": " + facts);
    }
    return facts.getFirst().fact();
  }

  /** The semantics owner corrects the three held meanings and EC sales' filter. */
  private static void correct(Scenario s) {
    var answers =
        List.of(
            correction(meaningFact(s, ORDER_AMOUNT), TAX_EXCLUDED, ORDER_AMOUNT + " の意味"),
            correction(first(s, ecSalesElement(s), Vocabulary.FILTER), RETURNS_TOO, "EC売上の絞り込み条件"),
            correction(meaningFact(s, CUSTOMER_RANK), INDIVIDUALS_ONLY, CUSTOMER_RANK + " の意味"),
            correction(meaningFact(s, ORDER_STATUS), UNREADABLE, ORDER_STATUS + " の意味"));
    s.store.submitAnswers(s.domain, new Answers.Submission("owner", "authority-check", answers));
  }

  private static Answers.Answer correction(String fact, String wording, String presented) {
    return new Answers.Answer(
        fact, Transition.CONFIRM, AnswerType.CORRECTION, wording, presented, null);
  }

  // Checks

  /** The Facts at an element's unscoped Fact Address that are not rejected. */
  private static List<FactRevision> standing(CaseRun run, String element, String predicate) {
    return run.facts(element, predicate).stream()
        .filter(fact -> fact.state() != FactState.REJECTED)
        .toList();
  }

  /** The scoped Fact Addresses of an element's predicate, with their scope descriptions. */
  private static Map<String, String> scoped(CaseRun run, String element, String predicate) {
    var s = run.scenario();
    var found = new LinkedHashMap<String, String>();
    for (var address : s.knowledge(s.lastCommit(), element, predicate)) {
      if (address.scopeDescription() != null) {
        found.put(address.factAddress(), address.scopeDescription());
      }
    }
    return found;
  }

  private static Outcome taxExcluded(CaseRun run) {
    var amount = run.urn(Element.field(ORDER_AMOUNT));
    var revised = standing(run, amount, Vocabulary.MEANING);
    if (revised.isEmpty()) {
      return run.missing(CORRECTION, "no revised meaning of " + ORDER_AMOUNT + " was proposed");
    }
    return CaseChecks.ask(
        run,
        new ReaderQuestion(
            "Does total_amount include consumption tax?",
            List.of("Yes", "No", "The statement does not say"),
            1),
        Vocabulary.MEANING,
        ORDER_AMOUNT,
        revised);
  }

  private static Outcome excludesReturns(CaseRun run) {
    var revised = standing(run, ecSalesElement(run.scenario()), Vocabulary.FILTER);
    if (revised.isEmpty()) {
      return run.missing(CORRECTION, "no revised filter of EC sales was proposed");
    }
    for (var fact : revised) {
      var filter = CaseChecks.text(fact.value());
      var kept =
          AnalyticalSemanticsCase.ids("SELECT order_id FROM " + ORDERS + " WHERE " + filter, 1);
      if (kept.isEmpty()) {
        return new Outcome.Failed("the revised filter " + filter + " does not run");
      }
      if (!kept.get().keySet().equals(Set.copyOf(SalesInput.COUNTED_ORDERS))) {
        return new Outcome.Failed(
            "the revised filter "
                + filter
                + " keeps "
                + kept.get().keySet().stream().sorted().toList());
      }
    }
    return new Outcome.Passed(
        "revised to " + revised.stream().map(fact -> CaseChecks.text(fact.value())).toList());
  }

  private static Outcome scopedToIndividuals(CaseRun run) {
    var rank = run.urn(Element.field(CUSTOMER_RANK));
    var scopes = scoped(run, rank, Vocabulary.MEANING);
    if (scopes.isEmpty()) {
      var unscoped = standing(run, rank, Vocabulary.MEANING);
      return run.missing(
          CORRECTION,
          "no scoped meaning of "
              + CUSTOMER_RANK
              + " was proposed"
              + (unscoped.isEmpty()
                  ? ""
                  : "; revised instead to "
                      + unscoped.stream().map(fact -> CaseChecks.text(fact.value())).toList()));
    }
    var original = SalesInput.FIELD_MEANINGS.get(CUSTOMER_RANK);
    for (var entry : scopes.entrySet()) {
      var revision = run.scenario().revision(Urns.fact(entry.getKey(), 1));
      if (!Objects.equals(CaseChecks.text(revision.value()), original)) {
        return new Outcome.Failed(
            "the scoped meaning changed the value to " + CaseChecks.text(revision.value()));
      }
      var outcome =
          new ReaderQuestion(
                  "Does this statement about member ranks hold for corporate customers?",
                  List.of("Yes", "No", "The statement does not say"),
                  1)
              .ask(
                  run.reader(),
                  "The meaning of "
                      + CUSTOMER_RANK
                      + ", \""
                      + original
                      + "\", holds only for: "
                      + entry.getValue());
      if (!(outcome instanceof Outcome.Passed)) {
        return outcome;
      }
    }
    return new Outcome.Passed("scoped to " + scopes.values());
  }

  private static Outcome nothingFromUnreadable(CaseRun run) {
    if (run.failure(CORRECTION).isPresent()) {
      return run.missing(CORRECTION, "");
    }
    var status = run.urn(Element.field(ORDER_STATUS));
    var revised = standing(run, status, Vocabulary.MEANING);
    var scopes = scoped(run, status, Vocabulary.MEANING);
    return revised.isEmpty() && scopes.isEmpty()
        ? new Outcome.Passed("no meaning of " + ORDER_STATUS + " was proposed again")
        : new Outcome.Failed(
            "proposed: "
                + revised.stream().map(fact -> CaseChecks.text(fact.value())).toList()
                + " "
                + scopes.values());
  }
}
