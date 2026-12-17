/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.EcPosInput.CONCEPT;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CORRESPONDENCE;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMERS;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBERS;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ROW;

import com.scalar.db.analytics.labs.semantic.CaseChecks.Check;
import com.scalar.db.analytics.labs.semantic.CaseRun.Element;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.RunRecord;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Concept inference and identifier correspondence inference together on the EC and POS sources,
 * with every candidate adopted, as no person judges anything. Row and Field meaning are scripted.
 *
 * <p>Demo rehearsal: without judgement, store members became a concept apart from EC customers, so
 * the two e-mail Fields never reached one correspondence call and the correspondence the glossary
 * of {@link EcPosInput} states was not proposed. Whether the two concepts are one or are linked as
 * the same object, the correspondence should come out.
 */
final class CorrespondenceWithoutJudgementCase implements EvaluationCase {
  private final List<Check> checks =
      List.of(
          new Check(
              "email-correspondence-without-judgement",
              "with every candidate adopted, a correspondence between "
                  + CUSTOMER_EMAIL
                  + " and "
                  + MEMBER_EMAIL
                  + " is proposed",
              "Demo rehearsal: without judgement, members became a concept apart from customers"
                  + " and the e-mail correspondence was not proposed (#15). The glossary: "
                  + EcPosInput.SAME_PERSON,
              CorrespondenceWithoutJudgementCase::emailCorrespondence));

  @Override
  public String name() {
    return "ec-pos-correspondence-without-judgement";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Concept inference and identifier correspondence inference together on the EC and POS"
            + " sources, with every candidate adopted, as no person judges anything. Whether"
            + " customers and members end up as one concept or as two linked as the same object,"
            + " the e-mail correspondence the glossary states should come out.",
        List.of(CONCEPT, CORRESPONDENCE),
        EcPosInput.premises(Set.of(ROW, FIELD)),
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
      var model =
          new RoutedModel(
              models.evaluated(),
              Set.of(CONCEPT, CORRESPONDENCE),
              Map.of(ROW, EcPosInput.rowMeanings(), FIELD, EcPosInput.fieldMeanings()));
      var finished = EcPosInput.build(scenario, CaseInput.Premises.adoptingAll(), data, model);
      return new RunRecord(
          CaseChecks.evaluate(checks, new CaseRun(scenario, finished, model, models.reader())),
          CaseTrace.of(scenario, finished, model, Set.of(CONCEPT, CORRESPONDENCE)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  private static Outcome emailCorrespondence(CaseRun run) {
    var conceptFailure = run.failure(CONCEPT);
    if (conceptFailure.isPresent()) {
      return run.failed(CONCEPT, conceptFailure.get());
    }
    var found = CorrespondenceInferenceCase.emailExistence(run);
    if (found.isPresent()) {
      return new Outcome.Passed(
          "proposed as " + run.name(found.get().edge()) + "; concepts: " + concepts(run));
    }
    if (run.ran(CORRESPONDENCE)) {
      var failure = run.failure(CORRESPONDENCE);
      if (failure.isPresent()) {
        return run.failed(CORRESPONDENCE, failure.get());
      }
    }
    // Not proposed: say what concept inference left the two sides with, which decides whether they
    // were ever compared.
    return new Outcome.Failed(
        "no correspondence between "
            + CUSTOMER_EMAIL
            + " and "
            + MEMBER_EMAIL
            + " was proposed; concepts: "
            + concepts(run));
  }

  private static String concepts(CaseRun run) {
    return CUSTOMERS
        + " rows "
        + conceptOf(run, Element.dataset(CUSTOMERS), Vocabulary.ROW_CONCEPT)
        + ", "
        + MEMBERS
        + " rows "
        + conceptOf(run, Element.dataset(MEMBERS), Vocabulary.ROW_CONCEPT)
        + ", "
        + CUSTOMER_EMAIL
        + " "
        + conceptOf(run, Element.field(CUSTOMER_EMAIL), Vocabulary.REPRESENTED_CONCEPT)
        + ", "
        + MEMBER_EMAIL
        + " "
        + conceptOf(run, Element.field(MEMBER_EMAIL), Vocabulary.REPRESENTED_CONCEPT);
  }

  private static List<String> conceptOf(CaseRun run, Element element, String predicate) {
    return run.facts(element, predicate).stream()
        .map(fact -> run.name(fact.value().asText()) + " (" + fact.state() + ")")
        .toList();
  }
}
