/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.EcPosInput.CONCEPT;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CORRESPONDENCE;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ROW;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.scalar.db.analytics.labs.semantic.CaseChecks.Check;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.RunRecord;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.AnswerType;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.FactState;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.Transition;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * A correspondence a person rejected, asked about again. The first build is scripted throughout and
 * proposes that customer numbers and member numbers correspond, which the semantics owner rejects;
 * a revised glossary then asks identifier correspondence inference again, with the evaluated model.
 *
 * <p>Demo rehearsal: a rejected correspondence between {@code customer_id} and {@code member_id}
 * came back as a candidate after later build tasks. A proposal of the same statement must not
 * reopen a rejection, in the same direction or the reverse.
 */
final class RejectedCorrespondenceCase implements EvaluationCase {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  private static final String REJECTION = "顧客番号と会員番号は別々に採番しており、同じ番号でも同じ人物とは限らない。";

  private final List<Check> checks =
      List.of(
          new Check(
              "rejected-numbers-stay-rejected",
              "every existence Fact of the correspondence between "
                  + CUSTOMER_ID
                  + " and "
                  + MEMBER_ID
                  + ", in either direction, is still rejected after the evaluated model is asked"
                  + " again",
              "Demo rehearsal: a rejected correspondence between customer_id and member_id came"
                  + " back as a candidate after later build tasks (#25)",
              RejectedCorrespondenceCase::stays));

  @Override
  public String name() {
    return "ec-pos-rejected-correspondence";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "A correspondence a person rejected, asked about again. The first build is scripted"
            + " throughout and proposes that customer numbers and member numbers correspond,"
            + " which the semantics owner rejects; a revised glossary then asks identifier"
            + " correspondence inference again, with the evaluated model. The trace is of that"
            + " second build.",
        List.of(CORRESPONDENCE + " (second build only)"),
        EcPosInput.premises(Set.of(ROW, FIELD, CONCEPT)),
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
    var premises = Set.of(ROW, FIELD, CONCEPT);
    var scripts =
        Map.of(
            ROW,
            EcPosInput.rowMeanings(),
            FIELD,
            EcPosInput.fieldMeanings(),
            CONCEPT,
            EcPosInput.concepts());
    try {
      var first = new HashMap<>(scripts);
      first.put(CORRESPONDENCE, numbers());
      var scripted = new RoutedModel(models.evaluated(), Set.of(), first);
      EcPosInput.build(scenario, CaseInput.Premises.adopting(premises), data, scripted);
      reject(scenario);

      var model = new RoutedModel(models.evaluated(), Set.of(CORRESPONDENCE), scripts);
      EcPosSample.registerDocument(
          scenario, "glossary.md", EcPosInput.GLOSSARY + "\n会員は店舗でも EC サイトでもポイントを使える。\n");
      var finished = EcPosInput.drain(scenario, CaseInput.Premises.adopting(premises), data, model);
      return new RunRecord(
          CaseChecks.evaluate(checks, new CaseRun(scenario, finished, model, models.reader())),
          CaseTrace.of(scenario, finished, model, Set.of(CORRESPONDENCE)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  /** Proposes that customer numbers and member numbers correspond, once both are in one call. */
  private static Function<JsonNode, String> numbers() {
    return input -> {
      var refs = new HashSet<String>();
      for (var dataset : input.path("datasets")) {
        dataset.path("fields").forEach(field -> refs.add(field.path("ref").asText()));
      }
      var answer = JSON.objectNode();
      var correspondences = answer.putArray("correspondences");
      if (refs.contains(CUSTOMER_ID) && refs.contains(MEMBER_ID)) {
        var correspondence = correspondences.addObject();
        var pair =
            correspondence
                .putArray("pairs")
                .addObject()
                .put("from", CUSTOMER_ID)
                .put("to", MEMBER_ID);
        pair.putArray("fromNormalization");
        pair.putArray("toNormalization");
        correspondence.putObject("existence").put("basis", "both identify a customer");
        correspondence
            .putObject("definition")
            .put("value", "EC の顧客番号と店舗の会員番号が同じなら同じ顧客である。")
            .put("basis", "both identify a customer");
      }
      return answer.toString();
    };
  }

  /**
   * The semantics owner rejects every candidate that the numbers correspond, in either direction.
   */
  private static void reject(Scenario s) {
    var answers = new ArrayList<Answers.Answer>();
    for (var fact : numberExistence(s)) {
      if (fact.state() == FactState.CANDIDATE) {
        answers.add(
            new Answers.Answer(
                fact.fact(), Transition.CONFIRM, AnswerType.REJECTION, REJECTION, null, null));
      }
    }
    if (answers.isEmpty()) {
      throw new IllegalStateException(
          "The scripted build proposed no correspondence between "
              + CUSTOMER_ID
              + " and "
              + MEMBER_ID);
    }
    s.store.submitAnswers(s.domain, new Answers.Submission("owner", "authority-check", answers));
  }

  private static List<FactRevision> numberExistence(Scenario s) {
    var facts = new ArrayList<FactRevision>();
    var edges = new ArrayList<>(CaseRun.correspondences(s, CUSTOMER_ID, MEMBER_ID));
    edges.addAll(CaseRun.correspondences(s, MEMBER_ID, CUSTOMER_ID));
    for (var edge : edges) {
      facts.addAll(EcPosSample.facts(s, edge, Vocabulary.EXISTENCE));
    }
    return facts;
  }

  /** Every existence Fact of the numbers' correspondence is still rejected. */
  private static Outcome stays(CaseRun run) {
    var failure = run.failure(CORRESPONDENCE);
    if (failure.isPresent()) {
      // Nothing was asked again, so nothing shows whether a rejection holds.
      return new Outcome.NoAnswer(CORRESPONDENCE + " failed: " + failure.get());
    }
    var reopened =
        numberExistence(run.scenario()).stream()
            .filter(fact -> fact.state() != FactState.REJECTED)
            .map(fact -> fact.fact() + " is " + fact.state())
            .toList();
    return reopened.isEmpty()
        ? new Outcome.Passed(
            numberExistence(run.scenario()).size() + " existence Facts, all rejected")
        : new Outcome.Failed("the rejected correspondence came back: " + reopened);
  }
}
