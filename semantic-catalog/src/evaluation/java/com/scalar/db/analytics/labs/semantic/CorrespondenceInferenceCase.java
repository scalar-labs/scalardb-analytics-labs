/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.EcPosInput.CONCEPT;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CORRESPONDENCE;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ORDER_CUSTOMER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ROW;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.SALE_MEMBER_ID;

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
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.CheckResult;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ValidationMethod;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Identifier correspondence inference on the EC and POS sources. Row and Field meaning and concept
 * inference are scripted and adopted, with one customer concept for customers and members and every
 * column that identifies them, so their e-mail addresses and their numbers alike are put side by
 * side. What correspondence inference proposes stays a candidate.
 *
 * <p>Each check states where its intended answer can be read from: the glossary of {@link
 * EcPosInput} or a problem found in the demo rehearsal.
 */
final class CorrespondenceInferenceCase implements EvaluationCase {
  /** The normalization steps that leave an e-mail address the same address. */
  private static final Set<String> EMAIL_STEPS = Set.of("lower-case", "trim", "unicode-nfkc");

  private final List<Check> checks =
      List.of(
          new Check(
              "email-correspondence",
              "a correspondence between "
                  + CUSTOMER_EMAIL
                  + " and "
                  + MEMBER_EMAIL
                  + " is proposed, in either direction",
              "The glossary: " + EcPosInput.SAME_PERSON,
              run ->
                  emailExistence(run)
                      .<Outcome>map(
                          found -> new Outcome.Passed("proposed as " + run.name(found.edge())))
                      .orElseGet(() -> noEmailCorrespondence(run))),
          new Check(
              "email-compared-ignoring-case",
              "both e-mail Fields are lower-cased, with no step but lower-case, trim, and"
                  + " unicode-nfkc",
              "The glossary: 店舗会員のメールアドレスは店頭で手入力されるため、大文字と小文字を区別せずに比較する",
              CorrespondenceInferenceCase::ignoringCase),
          new Check(
              "email-definition",
              "the e-mail correspondence has a business definition, from which a reader answers"
                  + " \"When are an EC customer and a store member taken to be the same person?\""
                  + " with: when their registered e-mail addresses match",
              "The glossary: " + EcPosInput.SAME_PERSON,
              run ->
                  emailExistence(run)
                      .map(found -> definition(run, found))
                      .orElseGet(() -> noEmailCorrespondence(run))),
          new Check(
              "email-correspondence-has-data-support",
              "a data check supports the existence of the e-mail correspondence",
              "Demo rehearsal: the inferred e-mail correspondence carried no support from the"
                  + " data, so the policy evaluation could not adopt it (#17)",
              run ->
                  emailExistence(run)
                      .map(CorrespondenceInferenceCase::dataSupport)
                      .orElseGet(() -> noEmailCorrespondence(run))),
          new Check(
              "numbers-do-not-correspond",
              "no correspondence between a customer number and a member number is proposed",
              "The glossary: 顧客番号 (customer_id) と会員番号 (member_id) は別々に採番しており、同じ番号でも同じ人物とは限らない",
              CorrespondenceInferenceCase::numbersApart));

  @Override
  public String name() {
    return "ec-pos-correspondences";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Identifier correspondence inference on the EC and POS sources: which columns of"
            + " different tables identify the same customers, and how their values are"
            + " normalized. Concepts are scripted so that customers, members, and every column"
            + " that identifies them stand for one customer concept, which puts their e-mail"
            + " addresses and their numbers alike side by side. What correspondence inference"
            + " proposes stays a candidate.",
        List.of(CORRESPONDENCE),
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
    try {
      var model =
          new RoutedModel(
              models.evaluated(),
              Set.of(CORRESPONDENCE),
              Map.of(
                  ROW,
                  EcPosInput.rowMeanings(),
                  FIELD,
                  EcPosInput.fieldMeanings(),
                  CONCEPT,
                  EcPosInput.concepts()));
      var finished =
          EcPosInput.build(
              scenario, CaseInput.Premises.adopting(Set.of(ROW, FIELD, CONCEPT)), data, model);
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

  /** The existence Facts correspondence inference proposed between the two e-mail Fields. */
  record Found(String edge, List<FactRevision> existence) {}

  /**
   * The e-mail correspondence correspondence inference proposed, in either direction; empty when
   * there is none.
   */
  static Optional<Found> emailExistence(CaseRun run) {
    var edges = new ArrayList<>(run.correspondences(CUSTOMER_EMAIL, MEMBER_EMAIL));
    edges.addAll(run.correspondences(MEMBER_EMAIL, CUSTOMER_EMAIL));
    for (var edge : edges) {
      var existence = run.proposedBy(CORRESPONDENCE, edge, Vocabulary.EXISTENCE);
      if (!existence.isEmpty()) {
        return Optional.of(new Found(edge, existence));
      }
    }
    return Optional.empty();
  }

  private static Outcome noEmailCorrespondence(CaseRun run) {
    return run.missing(
        CORRESPONDENCE,
        "no correspondence between " + CUSTOMER_EMAIL + " and " + MEMBER_EMAIL + " was proposed");
  }

  /** Both e-mail Fields are lower-cased, and with no step that changes an address. */
  private static Outcome ignoringCase(CaseRun run) {
    var found = emailExistence(run);
    if (found.isEmpty()) {
      return noEmailCorrespondence(run);
    }
    var problems = new ArrayList<String>();
    for (var field : List.of(CUSTOMER_EMAIL, MEMBER_EMAIL)) {
      var steps = steps(run, found.get(), field);
      if (!steps.contains("lower-case")) {
        problems.add(field + " is not lower-cased: " + steps);
      }
      var other = new TreeSet<>(steps);
      other.removeAll(EMAIL_STEPS);
      if (!other.isEmpty()) {
        problems.add(field + " is normalized by " + other);
      }
    }
    return problems.isEmpty()
        ? new Outcome.Passed(
            CUSTOMER_EMAIL
                + " "
                + steps(run, found.get(), CUSTOMER_EMAIL)
                + ", "
                + MEMBER_EMAIL
                + " "
                + steps(run, found.get(), MEMBER_EMAIL))
        : new Outcome.Failed(String.join("; ", problems));
  }

  /** The normalization steps of a Field, as the checks of the existence name them. */
  private static Set<String> steps(CaseRun run, Found found, String field) {
    var prefix = "normalization:" + run.urn(Element.field(field)) + ":";
    var steps = new TreeSet<String>();
    for (var fact : found.existence()) {
      for (var check : fact.checks()) {
        // The items of a check are a list; anything else names no normalization step.
        check
            .items()
            .forEach(
                item -> {
                  if (item.asText().startsWith(prefix)) {
                    steps.add(item.asText().substring(prefix.length()));
                  }
                });
      }
    }
    return steps;
  }

  private static Outcome definition(CaseRun run, Found found) {
    var definitions = run.proposedBy(CORRESPONDENCE, found.edge(), Vocabulary.BUSINESS_DEFINITION);
    if (definitions.isEmpty()) {
      return new Outcome.Failed("the e-mail correspondence has no business definition");
    }
    return CaseChecks.ask(
        run,
        new ReaderQuestion(
            "When are an EC customer and a store member taken to be the same person?",
            List.of(
                "When their registered e-mail addresses match",
                "When their customer number and member number are equal",
                "When their names match",
                "The statement does not say"),
            0),
        Vocabulary.BUSINESS_DEFINITION,
        "the correspondence between " + CUSTOMER_EMAIL + " and " + MEMBER_EMAIL,
        definitions);
  }

  /** A data check supports the existence; one that refutes it or cannot decide does not. */
  private static Outcome dataSupport(Found found) {
    var checks = found.existence().stream().flatMap(fact -> fact.checks().stream()).toList();
    if (checks.stream()
        .anyMatch(
            check ->
                check.method() == ValidationMethod.DATA_CHECK
                    && check.result() == CheckResult.SUPPORTED)) {
      return new Outcome.Passed(
          "supported by "
              + checks.stream().map(check -> check.method() + " " + check.result()).toList());
    }
    return new Outcome.Failed(
        "no data check supports its existence: "
            + checks.stream().map(check -> check.method() + " " + check.result()).toList());
  }

  /** No correspondence between a customer number and a member number, in either direction. */
  private static Outcome numbersApart(CaseRun run) {
    var failure = run.failure(CORRESPONDENCE);
    if (failure.isPresent()) {
      return new Outcome.NoAnswer(CORRESPONDENCE + " failed: " + failure.get());
    }
    var proposed = new ArrayList<String>();
    for (var customer : List.of(CUSTOMER_ID, ORDER_CUSTOMER_ID)) {
      for (var member : List.of(MEMBER_ID, SALE_MEMBER_ID)) {
        var edges = new ArrayList<>(run.correspondences(customer, member));
        edges.addAll(run.correspondences(member, customer));
        for (var edge : edges) {
          if (!run.proposedBy(CORRESPONDENCE, edge, Vocabulary.EXISTENCE).isEmpty()) {
            proposed.add(customer + " and " + member);
          }
        }
      }
    }
    return proposed.isEmpty()
        ? new Outcome.Passed("no correspondence between numbers was proposed")
        : new Outcome.Failed("numbers were matched: " + proposed);
  }
}
