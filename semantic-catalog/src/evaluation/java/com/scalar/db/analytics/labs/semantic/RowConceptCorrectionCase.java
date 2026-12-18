/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.EcPosInput.CONCEPT;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBERS;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ROW;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.SALE_MEMBER_ID;
import static com.scalar.db.analytics.labs.semantic.SalesInput.CORRECTION;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.scalar.db.analytics.labs.semantic.CaseChecks.Check;
import com.scalar.db.analytics.labs.semantic.CaseRun.Element;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.RunRecord;
import com.scalar.db.analytics.labs.semantic.model.BuildTask;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import com.scalar.db.analytics.labs.semantic.model.Urns;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.AnswerType;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ElementKind;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.FactState;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.Transition;
import com.scalar.db.analytics.labs.semantic.policy.PolicyEvaluationModel;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * A corrected row concept whose Field concepts stay behind. The first build is scripted throughout
 * and, as concept inference did in the demo rehearsal, makes store members a concept of their own,
 * {@code member}, for their rows and for the columns that identify them. The semantics owner
 * corrects the members' row concept to {@code customer}; correction interpretation reads that
 * correction with the evaluated model, the owner consents to the revision, and concept inference,
 * also with the evaluated model, is asked whatever construction asks next.
 *
 * <p>Demo rehearsal: after the members' rows were corrected to {@code customer}, {@code member_id}
 * and {@code email} kept {@code member} until each was corrected by hand. The Field concepts should
 * follow the corrected row concept.
 */
final class RowConceptCorrectionCase implements EvaluationCase {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  static final String CORRECTED = "店舗の会員は EC の顧客と同じ人たちなので、member ではなく customer です。";

  private static final String SOURCE =
      "Demo rehearsal: after pos members' rows were corrected to customer, members.email and"
          + " members.member_id kept member until each was corrected by hand (#23)";

  private final List<Check> checks =
      List.of(
          new Check(
              "row-concept-revised-to-customer",
              "a revised row concept of " + MEMBERS + " is proposed, and it is customer",
              "The correction: " + CORRECTED,
              RowConceptCorrectionCase::revisedToCustomer),
          follows("member-id-follows-row-concept", MEMBER_ID),
          follows("member-email-follows-row-concept", MEMBER_EMAIL));

  @Override
  public String name() {
    return "ec-pos-row-concept-correction";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "A corrected row concept whose Field concepts should follow it. A scripted build makes"
            + " store members a concept of their own, member, for their rows and their"
            + " identifying columns; the semantics owner corrects the members' row concept to"
            + " customer. Correction interpretation reads the correction, the owner consents to"
            + " the revision when it is customer, and construction continues. The trace is of"
            + " the builds after the correction.",
        List.of(CORRECTION + " (after the correction)", CONCEPT + " (after the correction)"),
        List.of(
            new CaseDescription.Premise(
                ROW, "a script answers each table's row kind; the policy evaluation adopts it"),
            new CaseDescription.Premise(
                FIELD,
                "a script answers each column's meaning and value kind; the policy evaluation"
                    + " adopts them"),
            new CaseDescription.Premise(
                CONCEPT + " (first build)",
                "a script answers customer for EC customers, member for store members and the"
                    + " columns that identify them; the policy evaluation adopts them except the"
                    + " members' row concept, which stays a candidate"),
            new CaseDescription.Premise(
                "the correction",
                "the semantics owner corrects the members' row concept: \"" + CORRECTED + "\""),
            new CaseDescription.Premise(
                "the consent",
                "the semantics owner consents to a revised row concept that is customer"),
            new CaseDescription.Premise(
                "other model-backed Generators", "answer that they propose nothing")),
        EcPosInput.inputs());
  }

  @Override
  public List<CheckSpec> checks() {
    return CaseChecks.specs(checks);
  }

  @Override
  public RunRecord run(Models models) {
    var store = EvaluationStore.open();
    var scenario = new Scenario(store);
    var data = EcPosInput.data();
    try {
      var policy = new HoldingMembersRow(scenario.domain);
      var scripted =
          new RoutedModel(
              models.evaluated(),
              Set.of(),
              Map.of(
                  ROW,
                  EcPosInput.rowMeanings(),
                  FIELD,
                  EcPosInput.fieldMeanings(),
                  CONCEPT,
                  splitMembers()));
      EcPosInput.build(scenario, policy, data, scripted);
      var corrected = rowConceptFacts(scenario).getFirst();
      if (corrected.state() != FactState.CANDIDATE) {
        throw new IllegalStateException(
            "The scripted build left the members' row concept " + corrected.state());
      }
      submit(scenario, corrected.fact(), AnswerType.CORRECTION, CORRECTED);

      var model = new RoutedModel(models.evaluated(), Set.of(CORRECTION, CONCEPT));
      var finished = new ArrayList<BuildTask>(EcPosInput.drain(scenario, policy, data, model));
      var customer = customer(scenario);
      for (var fact : rowConceptFacts(scenario)) {
        if (fact.state() == FactState.CANDIDATE && fact.value().asText().equals(customer)) {
          submit(scenario, fact.fact(), AnswerType.CONSENT, "customer で正しい。");
          finished.addAll(EcPosInput.drain(scenario, policy, data, model));
        }
      }
      return new RunRecord(
          CaseChecks.evaluate(checks, new CaseRun(scenario, finished, model, models.reader())),
          CaseTrace.of(scenario, finished, model, Set.of(CORRECTION, CONCEPT)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  /**
   * A policy evaluation that adopts row and Field meanings and concepts, except the members' row
   * concept, which it leaves for the semantics owner, and asks for consent on everything else.
   */
  private static final class HoldingMembersRow implements PolicyEvaluationModel {
    private final String held;

    HoldingMembersRow(String domain) {
      held =
          Urns.fact(
              Urns.factAddress(
                  Urns.element(domain, ElementKind.DATASET, MEMBERS), Vocabulary.ROW_CONCEPT),
              1);
    }

    @Override
    public JsonNode version() {
      return JSON.objectNode().put("model", "holding-members-row");
    }

    @Override
    public Decision evaluate(Subject subject) {
      if (subject instanceof Subject.Confirmation confirmation) {
        var revision = confirmation.fact().revision();
        var generator = revision.provenance().path("generator").asText();
        if (Set.of(ROW, FIELD, CONCEPT).contains(generator) && !revision.fact().equals(held)) {
          return new Decision.Adopt("a premise of the evaluation");
        }
      }
      return new Decision.RequestConsent("an evaluation", JSON.objectNode());
    }
  }

  /** The concept each element stands for in the first build: members apart from customers. */
  private static final Map<String, String> SPLIT =
      Map.ofEntries(
          Map.entry(EcPosInput.CUSTOMERS, "customer"),
          Map.entry(EcPosInput.CUSTOMER_ID, "customer"),
          Map.entry(EcPosInput.CUSTOMER_EMAIL, "customer"),
          Map.entry(EcPosInput.ORDER_CUSTOMER_ID, "customer"),
          Map.entry(MEMBERS, "member"),
          Map.entry(MEMBER_ID, "member"),
          Map.entry(MEMBER_EMAIL, "member"),
          Map.entry(SALE_MEMBER_ID, "member"));

  private static final Map<String, String> SPLIT_MEANINGS =
      Map.of(
          "customer", "EC サイトで会員登録した人",
          "member", "店舗でポイントカードを作った人");

  /** Concept inference as the demo rehearsal saw it: store members a concept of their own. */
  private static Function<JsonNode, String> splitMembers() {
    return input -> {
      var inUse = new HashSet<String>();
      input.path("concepts").forEach(concept -> inUse.add(concept.path("ref").asText()));
      var declared = new HashSet<String>();
      var answer = JSON.objectNode();
      var conceptNodes = answer.putArray("concepts");
      var targetNodes = answer.putArray("targets");
      for (var target : input.path("targets")) {
        var ref = target.path("ref").asText();
        var slug = SPLIT.get(ref);
        if (slug == null) {
          continue;
        }
        if (!inUse.contains(slug) && declared.add(slug)) {
          conceptNodes
              .addObject()
              .put("slug", slug)
              .putObject("meaning")
              .put("value", SPLIT_MEANINGS.get(slug))
              .put("basis", "the table comments");
        }
        targetNodes
            .addObject()
            .put("ref", ref)
            .putObject("concept")
            .put("value", slug)
            .put("basis", "the table comments");
      }
      return answer.toString();
    };
  }

  private static void submit(Scenario s, String fact, AnswerType type, String wording) {
    var answer =
        new Answers.Answer(
            fact,
            Transition.CONFIRM,
            type,
            wording,
            type == AnswerType.CORRECTION ? "The row concept of " + MEMBERS : null,
            null);
    s.store.submitAnswers(
        s.domain, new Answers.Submission("owner", "authority-check", List.of(answer)));
  }

  // Checks

  private static String customer(Scenario s) {
    return EcPosSample.element(s, ElementKind.CONCEPT, "customer");
  }

  private static List<FactRevision> rowConceptFacts(Scenario s) {
    return EcPosSample.facts(
        s, EcPosSample.element(s, ElementKind.DATASET, MEMBERS), Vocabulary.ROW_CONCEPT);
  }

  /** The newest Fact at the Fact Address that is not rejected. */
  private static Optional<FactRevision> newest(CaseRun run, Element element, String predicate) {
    return run.facts(element, predicate).stream()
        .filter(fact -> fact.state() != FactState.REJECTED)
        .reduce((first, second) -> second);
  }

  private static Outcome revisedToCustomer(CaseRun run) {
    var revised = newest(run, Element.dataset(MEMBERS), Vocabulary.ROW_CONCEPT);
    if (revised.isEmpty()) {
      return run.missing(CORRECTION, "no revised row concept of " + MEMBERS + " was proposed");
    }
    var value = revised.get().value().asText();
    return value.equals(customer(run.scenario()))
        ? new Outcome.Passed("revised to " + run.name(value))
        : new Outcome.Failed("revised to " + run.name(value));
  }

  /** The represented concept of a members' column follows the confirmed row concept. */
  private static Check follows(String name, String column) {
    return new Check(
        name,
        "once the revised row concept of "
            + MEMBERS
            + " is confirmed as customer, the newest represented concept of "
            + column
            + " that is not rejected is customer",
        SOURCE,
        run -> {
          var row = newest(run, Element.dataset(MEMBERS), Vocabulary.ROW_CONCEPT);
          var customer = customer(run.scenario());
          if (row.isEmpty()
              || row.get().state() != FactState.CONFIRMED
              || !row.get().value().asText().equals(customer)) {
            // Nothing to follow: whether Field concepts follow is not shown.
            return new Outcome.NoAnswer(
                "the row concept of " + MEMBERS + " was not confirmed as customer");
          }
          var concept = newest(run, Element.field(column), Vocabulary.REPRESENTED_CONCEPT);
          if (concept.isEmpty()) {
            return new Outcome.Failed("no represented concept of " + column);
          }
          var value = concept.get().value().asText();
          return value.equals(customer)
              ? new Outcome.Passed(
                  column + " is " + run.name(value) + " (" + concept.get().state() + ")")
              : new Outcome.Failed(
                  column + " is still " + run.name(value) + " (" + concept.get().state() + ")");
        });
  }
}
