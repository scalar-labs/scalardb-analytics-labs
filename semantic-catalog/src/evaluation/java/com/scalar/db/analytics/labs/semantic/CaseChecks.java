/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.scalar.db.analytics.labs.semantic.CaseRun.Element;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.ReaderQuestion;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** The checks the cases make on what a run recorded. */
final class CaseChecks {
  private CaseChecks() {}

  /**
   * One check on what a run recorded.
   *
   * @param expected what the check requires of what was proposed
   * @param source where the intended answer can be read from
   */
  record Check(String name, String expected, String source, Function<CaseRun, Outcome> evaluate) {
    CheckSpec spec() {
      return new CheckSpec(name, expected, source);
    }
  }

  static List<CheckSpec> specs(List<Check> checks) {
    return checks.stream().map(Check::spec).toList();
  }

  static Map<String, Outcome> evaluate(List<Check> checks, CaseRun run) {
    var outcomes = new LinkedHashMap<String, Outcome>();
    checks.forEach(check -> outcomes.put(check.name(), check.evaluate().apply(run)));
    return outcomes;
  }

  /** Every value proposed at the Fact Address is one of the allowed values. */
  static Check allowed(
      String name,
      String source,
      String generator,
      Element element,
      String predicate,
      String... allowed) {
    var values = Set.of(allowed);
    return new Check(
        name,
        predicate
            + " of "
            + element.identifier()
            + " is proposed, and "
            + (allowed.length == 1 ? "is " + allowed[0] : "is one of " + List.of(allowed)),
        source,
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
                          ? (Outcome)
                              new Outcome.Passed(
                                  predicate
                                      + " of "
                                      + element.identifier()
                                      + " is "
                                      + facts.stream().map(fact -> text(fact.value())).toList())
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
  static Check read(
      String name,
      String source,
      String generator,
      Element element,
      String predicate,
      ReaderQuestion question) {
    return new Check(
        name,
        predicate + " of " + element.identifier() + " is proposed, and " + question.expected(),
        source,
        run ->
            run.proposed(generator, element, predicate)
                .map(facts -> ask(run, question, predicate, element.identifier(), facts))
                .orElseGet(() -> run.missing(generator, element, predicate)));
  }

  /** Asks the reader the question about the values of the Facts given. */
  static Outcome ask(
      CaseRun run,
      ReaderQuestion question,
      String predicate,
      String subject,
      List<FactRevision> facts) {
    return question.ask(
        run.reader(),
        "The "
            + predicate
            + " of "
            + subject
            + " is: "
            + facts.stream().map(fact -> text(fact.value())).collect(Collectors.joining(" / ")));
  }

  /** Nothing is proposed at the Fact Address. */
  static Check absent(
      String name, String source, String generator, Element element, String predicate) {
    return new Check(
        name,
        "no " + predicate + " of " + element.identifier() + " is proposed",
        source,
        run -> {
          if (run.failure(generator).isPresent()) {
            return run.missing(generator, element, predicate);
          }
          var facts = run.facts(element, predicate);
          return facts.isEmpty()
              ? new Outcome.Passed("no " + predicate + " of " + element.identifier())
              : new Outcome.Failed(
                  predicate
                      + " of "
                      + element.identifier()
                      + " was proposed: "
                      + facts.stream().map(fact -> text(fact.value())).toList());
        });
  }

  static String text(JsonNode value) {
    return value.isTextual() ? value.asText() : value.toString();
  }
}
