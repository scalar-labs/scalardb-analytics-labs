/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModelException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Runs cases and gathers the outcome of every check of every run. */
final class Evaluation {
  private Evaluation() {}

  /**
   * Runs every case the given number of times, one case at a time.
   *
   * @param progress told of each finished run
   */
  static Result run(
      List<EvaluationCase> cases, Models models, int repeat, Consumer<String> progress) {
    var counting = new CountingModel(models.evaluated());
    var counted = new Models(counting, models.reader());
    var results = new ArrayList<CheckResult>();
    for (var evaluationCase : cases) {
      var outcomes = new LinkedHashMap<String, List<Outcome>>();
      evaluationCase.checks().forEach(check -> outcomes.put(check, new ArrayList<>()));
      for (var run = 1; run <= repeat; run++) {
        var ran = runOnce(evaluationCase, counted);
        outcomes.forEach(
            (check, all) ->
                all.add(
                    Objects.requireNonNull(
                        ran.get(check), () -> "No outcome for the check " + check)));
        var passed = ran.values().stream().filter(Outcome.Passed.class::isInstance).count();
        progress.accept(
            "%s: run %d/%d, %d of %d checks passed"
                .formatted(evaluationCase.name(), run, repeat, passed, outcomes.size()));
      }
      outcomes.forEach(
          (check, all) -> results.add(new CheckResult(evaluationCase.name(), check, all)));
    }
    return new Result(results, counting.calls.get());
  }

  private static Map<String, Outcome> runOnce(EvaluationCase evaluationCase, Models models) {
    try {
      return evaluationCase.run(models);
    } catch (LanguageModelException e) {
      var reason = Objects.requireNonNullElse(e.getMessage(), e.toString());
      return evaluationCase.checks().stream()
          .collect(Collectors.toMap(check -> check, check -> new Outcome.NoAnswer(reason)));
    }
  }

  /**
   * What an evaluation gave.
   *
   * @param checks every check of every case, in case order
   * @param modelCalls the model calls made, including those that failed
   */
  record Result(List<CheckResult> checks, int modelCalls) {
    Result {
      checks = List.copyOf(checks);
    }

    /** Whether the model gave a usable answer at least once. */
    boolean answered() {
      return checks.stream().anyMatch(check -> check.noAnswers() < check.outcomes().size());
    }
  }

  /** One check's outcomes, one per run in run order. */
  record CheckResult(String caseName, String check, List<Outcome> outcomes) {
    CheckResult {
      outcomes = List.copyOf(outcomes);
    }

    int passes() {
      return count(Outcome.Passed.class);
    }

    int failures() {
      return count(Outcome.Failed.class);
    }

    int noAnswers() {
      return count(Outcome.NoAnswer.class);
    }

    private int count(Class<? extends Outcome> kind) {
      return (int) outcomes.stream().filter(kind::isInstance).count();
    }
  }

  /** Counts the calls to the evaluated model; a case may call it from several threads. */
  private static final class CountingModel implements LanguageModel {
    private final LanguageModel model;
    private final AtomicInteger calls = new AtomicInteger();

    CountingModel(LanguageModel model) {
      this.model = model;
    }

    @Override
    public JsonNode identity() {
      return model.identity();
    }

    @Override
    public String complete(String instructions, String input, JsonNode answerSchema) {
      calls.incrementAndGet();
      return model.complete(instructions, input, answerSchema);
    }
  }
}
