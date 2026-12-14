/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.semantic.evaluation.Evaluation.CheckResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * An evaluation's result with what produced it, written as JSON for programs, and as Markdown and
 * HTML, rendered from the JSON, for people.
 *
 * @param productVersion the build evaluated, which names the commit the prompts came from
 * @param model the adapter and the concrete model that answered
 * @param reader the adapter and the concrete model that read free-text values
 */
record Report(
    String evaluation,
    String productVersion,
    JsonNode model,
    JsonNode reader,
    int repeat,
    Instant startedAt,
    Duration elapsed,
    Evaluation.Result result) {
  static final String JSON_FILE = "report.json";
  static final String MARKDOWN_FILE = "summary.md";
  static final String HTML_FILE = "report.html";

  private static final String SCHEMA = "scalardb-analytics/evaluation-report";
  private static final String SCHEMA_VERSION = "1";
  private static final JsonMapper MAPPER =
      JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  /** The standard normal quantile of a two-sided 95% interval. */
  private static final double Z = 1.96;

  void write(Path directory) throws IOException {
    var json = json();
    Files.writeString(directory.resolve(JSON_FILE), MAPPER.writeValueAsString(json) + "\n");
    Files.writeString(directory.resolve(MARKDOWN_FILE), markdown());
    Files.writeString(directory.resolve(HTML_FILE), HtmlPages.run(json));
  }

  /** Whether a JSON report is in the format this version writes, so its pages can be rendered. */
  static boolean isReadable(JsonNode report) {
    return SCHEMA.equals(report.path("schema").asText())
        && SCHEMA_VERSION.equals(report.path("schemaVersion").asText());
  }

  /** A range of rates, each from 0 to 1. */
  private record Range(double low, double high) {}

  /**
   * The Wilson score interval: the pass rates that the runs are consistent with. Unlike the
   * standard deviation, it does not shrink to nothing when a few runs all agree.
   */
  private static Range interval(int passes, int runs) {
    var rate = (double) passes / runs;
    var denominator = 1 + Z * Z / runs;
    var center = (rate + Z * Z / (2 * runs)) / denominator;
    var margin =
        Z * Math.sqrt(rate * (1 - rate) / runs + Z * Z / (4.0 * runs * runs)) / denominator;
    return new Range(Math.max(0, center - margin), Math.min(1, center + margin));
  }

  /** The share of all checks that passed in each repeat, in run order. */
  private List<Double> ratesByRun() {
    var checks = result.checks();
    return IntStream.range(0, repeat)
        .mapToObj(
            run ->
                (double)
                        checks.stream()
                            .filter(check -> check.outcomes().get(run) instanceof Outcome.Passed)
                            .count()
                    / checks.size())
        .toList();
  }

  private static double mean(List<Double> rates) {
    return rates.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
  }

  private static Range range(List<Double> rates) {
    var statistics = rates.stream().mapToDouble(Double::doubleValue).summaryStatistics();
    return new Range(statistics.getMin(), statistics.getMax());
  }

  private ObjectNode json() {
    var root = MAPPER.createObjectNode();
    root.put("schema", SCHEMA);
    root.put("schemaVersion", SCHEMA_VERSION);
    root.put("evaluation", evaluation);
    root.put("productVersion", productVersion);
    root.set("model", model);
    root.set("reader", reader);
    root.put("repeat", repeat);
    root.put("startedAt", startedAt.toString());
    root.put("elapsedMillis", elapsed.toMillis());
    root.put("modelCalls", result.modelCalls());
    var rates = ratesByRun();
    var overall = root.putObject("overall");
    overall.put("passRate", mean(rates));
    overall.put("lowestRun", range(rates).low());
    overall.put("highestRun", range(rates).high());
    var byRun = overall.putArray("passRateByRun");
    rates.forEach(byRun::add);
    var checks = root.putArray("checks");
    for (var check : result.checks()) {
      var node = checks.addObject();
      node.put("case", check.caseName());
      node.put("check", check.check());
      node.put("passed", check.passes());
      node.put("failed", check.failures());
      node.put("noAnswer", check.noAnswers());
      node.put("passRate", (double) check.passes() / repeat);
      var interval = interval(check.passes(), repeat);
      node.putObject("passRateInterval95").put("low", interval.low()).put("high", interval.high());
      var runs = node.putArray("runs");
      for (var outcome : check.outcomes()) {
        switch (outcome) {
          case Outcome.Passed() -> runs.addObject().put("outcome", "passed");
          case Outcome.Failed(var reason) ->
              runs.addObject().put("outcome", "failed").put("reason", reason);
          case Outcome.NoAnswer(var reason) ->
              runs.addObject().put("outcome", "no-answer").put("reason", reason);
        }
      }
    }
    return root;
  }

  private String markdown() {
    var rates = ratesByRun();
    var text = new StringBuilder();
    text.append("# Evaluation: ").append(evaluation).append("\n\n");
    text.append("- Model: `")
        .append(model.path("model").asText())
        .append("` through the `")
        .append(model.path("adapter").asText())
        .append("` adapter\n");
    text.append("- Reader: `")
        .append(reader.path("model").asText())
        .append("` through the `")
        .append(reader.path("adapter").asText())
        .append("` adapter\n");
    text.append("- Product version: `").append(productVersion).append("`\n");
    text.append("- Started: ").append(startedAt).append("\n");
    text.append("- Runs of each case: ").append(repeat).append("\n");
    text.append("- Model calls: ")
        .append(result.modelCalls())
        .append(" in ")
        .append(elapsed.toSeconds())
        .append(" s\n");
    text.append("- Checks passed: ")
        .append(percent(mean(rates)))
        .append(" on average, ")
        .append(percents(range(rates)))
        .append(" across runs\n\n");
    text.append("| Case | Check | Pass rate | 95% interval | Passed | Failed | No answer |\n");
    text.append("| --- | --- | ---: | ---: | ---: | ---: | ---: |\n");
    for (var check : result.checks()) {
      text.append("| ")
          .append(
              String.join(
                  " | ",
                  check.caseName(),
                  check.check(),
                  percent((double) check.passes() / repeat),
                  percents(interval(check.passes(), repeat)),
                  Integer.toString(check.passes()),
                  Integer.toString(check.failures()),
                  Integer.toString(check.noAnswers())))
          .append(" |\n");
    }
    var missed = result.checks().stream().filter(check -> check.passes() < repeat).toList();
    if (!missed.isEmpty()) {
      text.append("\n## Runs that did not pass\n\n");
      missed.forEach(check -> appendMissed(text, check));
    }
    return text.toString();
  }

  private static void appendMissed(StringBuilder text, CheckResult check) {
    for (var run = 0; run < check.outcomes().size(); run++) {
      var explanation =
          switch (check.outcomes().get(run)) {
            case Outcome.Passed() -> "";
            case Outcome.Failed(var reason) -> "failed: " + reason;
            case Outcome.NoAnswer(var reason) -> "no answer: " + reason;
          };
      if (!explanation.isEmpty()) {
        text.append("- ")
            .append(check.caseName())
            .append(" / ")
            .append(check.check())
            .append(", run ")
            .append(run + 1)
            .append(", ")
            .append(explanation.replaceAll("\\s+", " "))
            .append("\n");
      }
    }
  }

  private static String percent(double rate) {
    return String.format(Locale.ROOT, "%.0f%%", rate * 100);
  }

  private static String percents(Range range) {
    return percent(range.low()) + " to " + percent(range.high());
  }
}
