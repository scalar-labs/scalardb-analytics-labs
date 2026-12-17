/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModelException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/** Runs cases and gathers the outcome of every check of every run, with what happened in it. */
final class Evaluation {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  private Evaluation() {}

  /**
   * Runs every case the given number of times, one case at a time.
   *
   * @param progress told of each finished run
   */
  static Result run(
      List<EvaluationCase> cases, Models models, int repeat, Consumer<String> progress) {
    var counting = new CountingModel(models.evaluated());
    var results = new ArrayList<CaseResult>();
    for (var evaluationCase : cases) {
      var checks = evaluationCase.checks();
      var runs = new ArrayList<RunResult>();
      for (var run = 1; run <= repeat; run++) {
        var reader = new RecordingModel(models.reader());
        var evaluated = new RecordingModel(counting);
        var ran = runOnce(evaluationCase, new Models(evaluated, reader), evaluated, reader);
        for (var check : checks) {
          Objects.requireNonNull(
              ran.outcomes().get(check.name()), () -> "No outcome for the check " + check.name());
        }
        runs.add(ran);
        var passed =
            ran.outcomes().values().stream().filter(Outcome.Passed.class::isInstance).count();
        progress.accept(
            "%s: run %d/%d, %d of %d checks passed"
                .formatted(evaluationCase.name(), run, repeat, passed, checks.size()));
      }
      results.add(
          new CaseResult(evaluationCase.name(), evaluationCase.description(), checks, runs));
    }
    return new Result(results, counting.calls.get());
  }

  private static RunResult runOnce(
      EvaluationCase evaluationCase,
      Models models,
      RecordingModel evaluated,
      RecordingModel reader) {
    try {
      var ran = evaluationCase.run(models);
      return new RunResult(ran.outcomes(), ran.trace(), reader.exchanges(), null);
    } catch (LanguageModelException e) {
      var reason = Objects.requireNonNullElse(e.getMessage(), e.toString());
      Map<String, Outcome> outcomes =
          evaluationCase.checks().stream()
              .collect(Collectors.toMap(CheckSpec::name, check -> new Outcome.NoAnswer(reason)));
      // The case's own trace is lost with it; what reached the evaluated model is kept.
      var trace = JSON.objectNode();
      var calls = trace.putArray("modelCalls");
      for (var exchange : evaluated.exchanges()) {
        var call =
            calls
                .addObject()
                .put("generator", "unknown: the case failed before recording it")
                .put("route", "evaluated")
                .put("instructions", exchange.instructions())
                .put("input", exchange.input());
        call.set("answerSchema", exchange.answerSchema());
        if (exchange.answer() != null) {
          call.put("answer", exchange.answer());
        }
        if (exchange.error() != null) {
          call.put("error", exchange.error());
        }
      }
      return new RunResult(outcomes, trace, reader.exchanges(), reason);
    }
  }

  /**
   * What an evaluation gave.
   *
   * @param cases every case, in the order they ran
   * @param modelCalls the model calls made, including those that failed
   */
  record Result(List<CaseResult> cases, int modelCalls) {
    Result {
      cases = List.copyOf(cases);
    }

    /** Every check of every case, in case order. */
    List<CheckResult> checks() {
      var checks = new ArrayList<CheckResult>();
      for (var result : cases) {
        for (var check : result.checks()) {
          checks.add(
              new CheckResult(
                  result.name(),
                  check.name(),
                  result.runs().stream().map(run -> run.outcomes().get(check.name())).toList()));
        }
      }
      return checks;
    }

    /** Whether the model gave a usable answer at least once. */
    boolean answered() {
      return checks().stream().anyMatch(check -> check.noAnswers() < check.outcomes().size());
    }
  }

  /** One case, with every run of it in run order. */
  record CaseResult(
      String name, CaseDescription description, List<CheckSpec> checks, List<RunResult> runs) {
    CaseResult {
      checks = List.copyOf(checks);
      runs = List.copyOf(runs);
    }
  }

  /**
   * One run of a case.
   *
   * @param readerCalls what the reader was asked and answered, in order
   * @param error why the run ended without outcomes from the model; absent when it ran through
   */
  record RunResult(
      Map<String, Outcome> outcomes,
      JsonNode trace,
      List<Exchange> readerCalls,
      @Nullable String error) {
    RunResult {
      outcomes = Map.copyOf(outcomes);
      readerCalls = List.copyOf(readerCalls);
    }
  }

  /**
   * One call to a model: what it was given and what it answered.
   *
   * @param answer the answer; absent when the call failed
   * @param error why the call failed; absent when it answered
   */
  record Exchange(
      String instructions,
      String input,
      JsonNode answerSchema,
      @Nullable String answer,
      @Nullable String error) {}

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

  /** Keeps what a model was asked and answered; a case may call it from several threads. */
  private static final class RecordingModel implements LanguageModel {
    private final LanguageModel model;
    private final List<Exchange> exchanges = new ArrayList<>();

    RecordingModel(LanguageModel model) {
      this.model = model;
    }

    synchronized List<Exchange> exchanges() {
      return List.copyOf(exchanges);
    }

    @Override
    public JsonNode identity() {
      return model.identity();
    }

    @Override
    public String complete(String instructions, String input, JsonNode answerSchema) {
      try {
        var answer = model.complete(instructions, input, answerSchema);
        synchronized (this) {
          exchanges.add(new Exchange(instructions, input, answerSchema, answer, null));
        }
        return answer;
      } catch (RuntimeException e) {
        synchronized (this) {
          exchanges.add(
              new Exchange(
                  instructions, input, answerSchema, null, String.valueOf(e.getMessage())));
        }
        throw e;
      }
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
