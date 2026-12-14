/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Renders reports as self-contained HTML pages: one per run, and an index of every run kept, with
 * each check's pass rate across runs. Both read the JSON report, so a page can be rendered again
 * from what an earlier run wrote.
 */
final class HtmlPages {
  /** How many of the latest runs of an evaluation the history of each check shows. */
  static final int HISTORY_RUNS = 20;

  private static final String STYLE =
      """
      :root { color-scheme: light dark; --muted: #6b7280; --line: #d1d5db; }
      body { font: 14px/1.5 system-ui, sans-serif; margin: 2rem; max-width: 80rem; }
      h1 { font-size: 1.5rem; } h2 { font-size: 1.2rem; margin-top: 2rem; }
      table { border-collapse: collapse; margin: .5rem 0 1rem; }
      th, td { border: 1px solid var(--line); padding: .25rem .5rem; text-align: left; }
      td.num, th.num { text-align: right; font-variant-numeric: tabular-nums; }
      td.rate { text-align: right; font-variant-numeric: tabular-nums; }
      .muted { color: var(--muted); }
      dl { display: grid; grid-template-columns: max-content auto; gap: .2rem 1rem; }
      dt { color: var(--muted); } dd { margin: 0; }
      code { font-size: .95em; }
      """;

  private HtmlPages() {}

  /** One run's page, which sits two directories below the index. */
  static String run(JsonNode report) {
    var html = new StringBuilder();
    var evaluation = report.path("evaluation").asText();
    open(html, "Evaluation: " + evaluation + ", " + report.path("startedAt").asText());
    html.append("<p><a href=\"../../index.html\">All runs</a></p>\n");
    html.append("<h1>Evaluation: ").append(escape(evaluation)).append("</h1>\n<dl>\n");
    definition(html, "Model", modelLabel(report.path("model")));
    definition(html, "Reader", modelLabel(report.path("reader")));
    definition(html, "Product version", report.path("productVersion").asText());
    definition(html, "Started", report.path("startedAt").asText());
    definition(html, "Runs of each case", report.path("repeat").asText());
    definition(
        html,
        "Model calls",
        report.path("modelCalls").asText()
            + " in "
            + report.path("elapsedMillis").asLong() / 1000
            + " s");
    var overall = report.path("overall");
    definition(
        html,
        "Checks passed",
        percent(overall.path("passRate").asDouble())
            + " on average, "
            + percent(overall.path("lowestRun").asDouble())
            + " to "
            + percent(overall.path("highestRun").asDouble())
            + " across runs");
    html.append("</dl>\n<table>\n<tr><th>Case</th><th>Check</th><th class=\"num\">Pass rate</th>")
        .append("<th class=\"num\">95% interval</th><th class=\"num\">Passed</th>")
        .append("<th class=\"num\">Failed</th><th class=\"num\">No answer</th></tr>\n");
    for (var check : report.path("checks")) {
      var interval = check.path("passRateInterval95");
      html.append("<tr><td>")
          .append(escape(check.path("case").asText()))
          .append("</td><td>")
          .append(escape(check.path("check").asText()))
          .append("</td>");
      rate(html, check.path("passRate").asDouble());
      html.append("<td class=\"num\">")
          .append(percent(interval.path("low").asDouble()))
          .append(" to ")
          .append(percent(interval.path("high").asDouble()))
          .append("</td>");
      for (var count : List.of("passed", "failed", "noAnswer")) {
        html.append("<td class=\"num\">").append(check.path(count).asInt()).append("</td>");
      }
      html.append("</tr>\n");
    }
    html.append("</table>\n");

    var missed = new StringBuilder();
    for (var check : report.path("checks")) {
      var runs = check.path("runs");
      for (var run = 0; run < runs.size(); run++) {
        var outcome = runs.get(run).path("outcome").asText();
        if (!outcome.equals("passed")) {
          missed
              .append("<tr><td>")
              .append(escape(check.path("case").asText()))
              .append("</td><td>")
              .append(escape(check.path("check").asText()))
              .append("</td><td class=\"num\">")
              .append(run + 1)
              .append("</td><td>")
              .append(escape(outcome))
              .append("</td><td>")
              .append(escape(runs.get(run).path("reason").asText()))
              .append("</td></tr>\n");
        }
      }
    }
    if (!missed.isEmpty()) {
      html.append("<h2>Runs that did not pass</h2>\n<table>\n")
          .append("<tr><th>Case</th><th>Check</th><th class=\"num\">Run</th>")
          .append("<th>Outcome</th><th>Reason</th></tr>\n")
          .append(missed)
          .append("</table>\n");
    }
    return close(html);
  }

  /**
   * A run kept in the report directory.
   *
   * @param path where its directory is, relative to the index, with forward slashes
   */
  record KeptRun(String path, JsonNode report) {}

  /** The index of every kept run, grouped by evaluation, latest first. */
  static String index(List<KeptRun> runs) {
    var byEvaluation = new TreeMap<String, List<KeptRun>>();
    for (var run : runs) {
      byEvaluation
          .computeIfAbsent(run.report().path("evaluation").asText(), ignored -> new ArrayList<>())
          .add(run);
    }
    var html = new StringBuilder();
    open(html, "Evaluation reports");
    html.append("<h1>Evaluation reports</h1>\n");
    if (byEvaluation.isEmpty()) {
      html.append("<p>No run has been kept yet.</p>\n");
    }
    byEvaluation.forEach(
        (evaluation, kept) -> {
          var latestFirst =
              kept.stream()
                  .sorted(Comparator.comparing((KeptRun run) -> startedAt(run.report())).reversed())
                  .toList();
          html.append("<h2>").append(escape(evaluation)).append("</h2>\n");
          runsTable(html, latestFirst);
          historyTable(html, latestFirst.subList(0, Math.min(HISTORY_RUNS, latestFirst.size())));
        });
    return close(html);
  }

  /**
   * When a run started. The text is not compared as is, because its fraction of a second varies in
   * length; one that cannot be read sorts as the oldest.
   */
  private static Instant startedAt(JsonNode report) {
    try {
      return Instant.parse(report.path("startedAt").asText());
    } catch (DateTimeParseException e) {
      return Instant.EPOCH;
    }
  }

  private static void runsTable(StringBuilder html, List<KeptRun> runs) {
    html.append("<table>\n<tr><th>Started</th><th>Model</th><th>Product version</th>")
        .append("<th class=\"num\">Runs</th><th class=\"num\">Model calls</th>")
        .append("<th class=\"num\">Checks passed</th><th class=\"num\">Lowest to highest run</th>")
        .append("</tr>\n");
    for (var run : runs) {
      var report = run.report();
      var overall = report.path("overall");
      html.append("<tr><td><a href=\"")
          .append(escape(run.path()))
          .append("/report.html\">")
          .append(escape(report.path("startedAt").asText()))
          .append("</a></td><td>")
          .append(escape(modelLabel(report.path("model"))))
          .append("</td><td><code>")
          .append(escape(report.path("productVersion").asText()))
          .append("</code></td><td class=\"num\">")
          .append(report.path("repeat").asInt())
          .append("</td><td class=\"num\">")
          .append(report.path("modelCalls").asInt())
          .append("</td>");
      rate(html, overall.path("passRate").asDouble());
      html.append("<td class=\"num\">")
          .append(percent(overall.path("lowestRun").asDouble()))
          .append(" to ")
          .append(percent(overall.path("highestRun").asDouble()))
          .append("</td></tr>\n");
    }
    html.append("</table>\n");
  }

  /** Each check's pass rate in each run, so a change of model or prompt shows as a column. */
  private static void historyTable(StringBuilder html, List<KeptRun> runs) {
    var checks = new LinkedHashSet<String>();
    var rates = new ArrayList<Map<String, JsonNode>>();
    for (var run : runs) {
      var byCheck = new LinkedHashMap<String, JsonNode>();
      for (var check : run.report().path("checks")) {
        var key = check.path("case").asText() + " / " + check.path("check").asText();
        checks.add(key);
        byCheck.put(key, check);
      }
      rates.add(byCheck);
    }
    html.append("<h3>Pass rate of each check, latest run first</h3>\n<table>\n<tr><th>Check</th>");
    for (var run : runs) {
      html.append("<th class=\"num\"><a href=\"")
          .append(escape(run.path()))
          .append("/report.html\">")
          .append(escape(run.report().path("startedAt").asText().replaceFirst("T.*", "")))
          .append("</a><br><span class=\"muted\">")
          .append(escape(run.report().path("model").path("model").asText()))
          .append("</span></th>");
    }
    html.append("</tr>\n");
    for (var check : checks) {
      html.append("<tr><td>").append(escape(check)).append("</td>");
      for (var byCheck : rates) {
        var result = byCheck.get(check);
        if (result == null) {
          html.append("<td class=\"num muted\">–</td>");
        } else {
          rate(html, result.path("passRate").asDouble());
        }
      }
      html.append("</tr>\n");
    }
    html.append("</table>\n");
  }

  /** A pass rate, shaded from red at 0% to green at 100% so a column of them reads at a glance. */
  private static void rate(StringBuilder html, double rate) {
    html.append(
            String.format(
                Locale.ROOT,
                "<td class=\"rate\" style=\"background: hsl(%.0f 70%% 50%% / 0.3)\">",
                rate * 120))
        .append(percent(rate))
        .append("</td>");
  }

  private static String modelLabel(JsonNode model) {
    return model.path("model").asText() + " (" + model.path("adapter").asText() + ")";
  }

  private static void definition(StringBuilder html, String term, String description) {
    html.append("<dt>")
        .append(escape(term))
        .append("</dt><dd>")
        .append(escape(description))
        .append("</dd>\n");
  }

  private static void open(StringBuilder html, String title) {
    html.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        .append("<title>")
        .append(escape(title))
        .append("</title>\n<style>\n")
        .append(STYLE)
        .append("</style>\n</head>\n<body>\n");
  }

  private static String close(StringBuilder html) {
    return html.append("</body>\n</html>\n").toString();
  }

  private static String percent(double rate) {
    return String.format(Locale.ROOT, "%.0f%%", rate * 100);
  }

  static String escape(String text) {
    var escaped = new StringBuilder(text.length());
    for (var character : text.toCharArray()) {
      switch (character) {
        case '&' -> escaped.append("&amp;");
        case '<' -> escaped.append("&lt;");
        case '>' -> escaped.append("&gt;");
        case '"' -> escaped.append("&quot;");
        case '\'' -> escaped.append("&#39;");
        default -> escaped.append(character);
      }
    }
    return escaped.toString();
  }
}
