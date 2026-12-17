/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import static com.scalar.db.analytics.labs.semantic.evaluation.HtmlPages.escape;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;

/**
 * One run's page: a sidebar of the cases, an overview with every check's outcome in every run, and
 * a view per case with what it gave the model, what each check expects, and one tab per repetition
 * with what happened in it. Everything on the page is copied from the JSON report.
 */
final class RunPage {
  private static final JsonMapper PRETTY =
      JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  private final JsonNode report;
  private final StringBuilder html = new StringBuilder();

  private RunPage(JsonNode report) {
    this.report = report;
  }

  static String render(JsonNode report) {
    return new RunPage(report).page();
  }

  private String page() {
    var evaluation = report.path("evaluation").asText();
    var startedAt = report.path("startedAt").asText();
    HtmlPages.open(html, "Evaluation: " + evaluation + ", " + startedAt);
    html.append("<div class=\"shell\">\n");
    HtmlPages.topBar(
        html,
        "../../index.html",
        escape("Generator evaluation")
            + "<span class=\"when\">"
            + escape(HtmlPages.when(report))
            + "</span>");
    sidebar();
    html.append("<main class=\"main\"><div class=\"page\">\n");
    overview();
    var cases = report.path("cases");
    for (var index = 0; index < cases.size(); index++) {
      caseView(index, cases.get(index));
    }
    html.append("</div></main>\n</div>\n");
    return HtmlPages.close(html);
  }

  // Sidebar

  private void sidebar() {
    html.append("<nav class=\"side nav\" aria-label=\"")
        .append("Cases")
        .append("\">\n<div class=\"nav-group\"><a href=\"#overview\"><span class=\"name plain\">")
        .append(escape("Overview"))
        .append("</span></a></div>\n<div class=\"nav-group\"><div class=\"nav-heading\">")
        .append(escape("Cases"))
        .append("</div>\n");
    var cases = report.path("cases");
    for (var index = 0; index < cases.size(); index++) {
      var item = cases.get(index);
      var passed = 0;
      var total = 0;
      for (var run : item.path("runs")) {
        for (var outcome : run.path("outcomes")) {
          total++;
          if (outcome.path("outcome").asText().equals("passed")) {
            passed++;
          }
        }
      }
      html.append("<a href=\"#case-")
          .append(index)
          .append("\"><span class=\"dot ")
          .append(passed == total ? "pass" : "fail")
          .append("\"></span><span class=\"name\">")
          .append(escape(item.path("name").asText()))
          .append("</span><span class=\"score\">")
          .append(passed)
          .append("/")
          .append(total)
          .append("</span></a>\n");
    }
    html.append("</div>\n</nav>\n");
  }

  // Overview

  private void overview() {
    var repeat = report.path("repeat").asInt();
    var always = HtmlPages.alwaysPassed(report);
    html.append("<section id=\"overview\" class=\"view\">\n<h1 class=\"view-title\">")
        .append(escape("Overview"))
        .append("</h1>\n<p class=\"lede\">")
        .append(
            escape(
                "Each case ran "
                    + repeat
                    + " times against the model below. A check passes a run"
                    + " when what the model proposed meets it; open a case to see what it was"
                    + " given and what came back."))
        .append("</p>\n<p class=\"summary-line\"><strong>")
        .append(always[0])
        .append(escape(" of "))
        .append(always[1])
        .append("</strong> ")
        .append(escape("checks passed in every run."))
        .append(" <span class=\"small\">")
        .append(
            escape(
                "With "
                    + repeat
                    + (repeat == 1 ? " run" : " runs")
                    + " of each case, a count says little about how often a check would pass;"
                    + " raise --repeat to tell checks apart."))
        .append("</span></p>\n");

    html.append("<div class=\"surface\"><dl class=\"facts-list\">\n");
    term(escape("Model"), escape(HtmlPages.modelLabel(report.path("model"))));
    term(escape("Reader"), escape(HtmlPages.modelLabel(report.path("reader"))));
    term(
        escape("Product version"),
        "<code>" + escape(report.path("productVersion").asText()) + "</code>");
    term(
        escape("Model calls"),
        report.path("modelCalls").asInt()
            + escape(" calls in ")
            + report.path("elapsedMillis").asLong() / 1000
            + escape(" s"));
    html.append("</dl></div>\n");

    html.append("<h2 class=\"section-title\">").append(escape("Checks by run")).append("</h2>\n");
    legend();
    html.append("<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr><th>")
        .append(escape("Check"))
        .append("</th><th>")
        .append(escape("Runs"))
        .append("</th><th class=\"num\">")
        .append(escape("Passed"))
        .append("</th></tr></thead>\n");
    var cases = report.path("cases");
    for (var index = 0; index < cases.size(); index++) {
      var item = cases.get(index);
      html.append("<tbody><tr class=\"group\"><th colspan=\"3\"><a href=\"#case-")
          .append(index)
          .append("\"><code>")
          .append(escape(item.path("name").asText()))
          .append("</code></a></th></tr>\n");
      for (var check : item.path("checks")) {
        var name = check.path("name").asText();
        html.append("<tr><td class=\"check\"><code>")
            .append(escape(name))
            .append("</code></td><td>");
        runStrip(index, item, name);
        html.append("</td>");
        passes(item, name);
        html.append("</tr>\n");
      }
      html.append("</tbody>\n");
    }
    html.append("</table></div>\n");

    html.append("<h2 class=\"section-title\">")
        .append(escape("What did not pass"))
        .append("</h2>\n");
    var missed = new StringBuilder();
    for (var index = 0; index < cases.size(); index++) {
      var item = cases.get(index);
      var runs = item.path("runs");
      for (var run = 0; run < runs.size(); run++) {
        for (var check : item.path("checks")) {
          var outcome = runs.get(run).path("outcomes").path(check.path("name").asText());
          if (outcome.path("outcome").asText().equals("passed")) {
            continue;
          }
          missed
              .append("<tr><td class=\"check\"><a href=\"#case-")
              .append(index)
              .append("-run-")
              .append(run + 1)
              .append("\"><code>")
              .append(escape(check.path("name").asText()))
              .append("</code></a><div class=\"small\">")
              .append(escape(item.path("name").asText()))
              .append(escape(", run "))
              .append(run + 1)
              .append("</div></td><td>")
              .append(outcomeMark(outcome.path("outcome").asText()))
              .append("</td><td class=\"wrap\">")
              .append(escape(outcome.path("observed").asText()))
              .append("</td></tr>\n");
        }
      }
    }
    if (missed.isEmpty()) {
      empty(escape("Every check passed in every run."));
    } else {
      html.append("<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr><th>")
          .append(escape("Check"))
          .append("</th><th>")
          .append(escape("Outcome"))
          .append("</th><th>")
          .append(escape("What the check found"))
          .append("</th></tr></thead>\n<tbody>\n")
          .append(missed)
          .append("</tbody></table></div>\n");
    }
    html.append("</section>\n");
  }

  /** How many runs of the case the check passed, out of all of them. */
  private void passes(JsonNode item, String check) {
    var runs = item.path("runs");
    var passed = 0;
    for (var run : runs) {
      if (run.path("outcomes").path(check).path("outcome").asText().equals("passed")) {
        passed++;
      }
    }
    HtmlPages.passes(html, passed, runs.size());
  }

  /** One square per run, colored by the check's outcome there, each a link to that run. */
  private void runStrip(int caseIndex, JsonNode item, String check) {
    html.append("<div class=\"runs\">");
    var runs = item.path("runs");
    for (var run = 0; run < runs.size(); run++) {
      var outcome = runs.get(run).path("outcomes").path(check).path("outcome").asText();
      html.append("<a class=\"")
          .append(escape(outcome))
          .append("\" href=\"#case-")
          .append(caseIndex)
          .append("-run-")
          .append(run + 1)
          .append("\" title=\"")
          .append("run ")
          .append(run + 1)
          .append(": ")
          .append(escape(outcome))
          .append("\" aria-label=\"run ")
          .append(run + 1)
          .append(": ")
          .append(escape(outcome))
          .append("\"></a>");
    }
    html.append("</div>");
  }

  private void legend() {
    html.append("<div class=\"legend\"><span class=\"passed\">")
        .append(escape("passed"))
        .append("</span><span class=\"failed\">")
        .append(escape("failed"))
        .append("</span><span class=\"no-answer\">")
        .append(escape("no answer"))
        .append("</span></div>\n");
  }

  // A case

  private void caseView(int index, JsonNode item) {
    var description = item.path("description");
    html.append("<section id=\"case-")
        .append(index)
        .append("\" class=\"view\" hidden>\n<h1 class=\"view-title mono\">")
        .append(escape(item.path("name").asText()))
        .append("</h1>\n<p class=\"lede\">")
        .append(escape(description.path("intent").asText()))
        .append("</p>\n");

    html.append("<div class=\"surface setup\"><dl class=\"facts-list\">\n");
    var evaluated = new StringBuilder();
    for (var generator : description.path("evaluated")) {
      if (!evaluated.isEmpty()) {
        evaluated.append(", ");
      }
      evaluated.append("<code>").append(escape(generator.asText())).append("</code>");
    }
    term(escape("Evaluated"), evaluated.toString());
    for (var premise : description.path("premises")) {
      term(
          "<code>" + escape(premise.path("generator").asText()) + "</code>",
          escape(premise.path("treatment").asText()));
    }
    html.append("</dl>\n");
    for (var input : description.path("inputs")) {
      html.append("<details><summary>")
          .append(escape(input.path("title").asText()))
          .append("</summary><pre>")
          .append(escape(input.path("text").asText()))
          .append("</pre></details>\n");
    }
    html.append("</div>\n");

    checksTable(index, item);
    repetitions(index, item);
    html.append("</section>\n");
  }

  private void checksTable(int index, JsonNode item) {
    html.append("<h2 class=\"section-title\">").append(escape("Checks")).append("</h2>\n");
    html.append("<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr><th>")
        .append(escape("Check"))
        .append("</th><th>")
        .append(escape("Expected"))
        .append("</th><th>")
        .append(escape("Where the intent comes from"))
        .append("</th><th>")
        .append(escape("Runs"))
        .append("</th><th class=\"num\">")
        .append(escape("Passed"))
        .append("</th></tr></thead>\n<tbody>\n");
    for (var check : item.path("checks")) {
      var name = check.path("name").asText();
      html.append("<tr><td class=\"check\"><code>")
          .append(escape(name))
          .append("</code></td><td class=\"wrap\">")
          .append(escape(check.path("expected").asText()))
          .append("</td><td class=\"wrap small\">")
          .append(escape(check.path("source").asText()))
          .append("</td><td>");
      runStrip(index, item, name);
      html.append("</td>");
      passes(item, name);
      html.append("</tr>\n");
    }
    html.append("</tbody></table></div>\n");
  }

  private void repetitions(int caseIndex, JsonNode item) {
    var runs = item.path("runs");
    html.append("<h2 class=\"section-title\">")
        .append(escape("Runs"))
        .append("</h2>\n<div class=\"tab-group\">\n<div class=\"tablist\" role=\"tablist\">");
    for (var run = 0; run < runs.size(); run++) {
      var failing = 0;
      for (var outcome : runs.get(run).path("outcomes")) {
        if (!outcome.path("outcome").asText().equals("passed")) {
          failing++;
        }
      }
      html.append("<button type=\"button\" role=\"tab\" id=\"case-")
          .append(caseIndex)
          .append("-run-")
          .append(run + 1)
          .append("\" aria-selected=\"")
          .append(run == 0)
          .append("\"><span class=\"dot ")
          .append(failing == 0 ? "pass" : "fail")
          .append("\"></span>")
          .append(escape("Run "))
          .append(run + 1)
          .append(
              failing == 0
                  ? ""
                  : " <span class=\"count bad\">" + failing + escape(" not passed") + "</span>")
          .append("</button>");
    }
    html.append("</div>\n");
    for (var run = 0; run < runs.size(); run++) {
      html.append("<div class=\"tab-panel\" role=\"tabpanel\"")
          .append(run == 0 ? "" : " hidden")
          .append(">\n");
      repetition(item, runs.get(run));
      html.append("</div>\n");
    }
    html.append("</div>\n");
  }

  private void repetition(JsonNode item, JsonNode run) {
    if (run.has("error")) {
      html.append("<div class=\"error-note\">")
          .append(escape("The run ended without an answer: "))
          .append(escape(run.path("error").asText()))
          .append("</div>\n");
    }
    var trace = run.path("trace");
    var calls = trace.path("modelCalls");
    var readerCalls = run.path("readerCalls");
    var facts = trace.path("facts");
    var tasks = trace.path("buildTasks");
    html.append("<div class=\"tab-group\">\n<div class=\"tablist sub\" role=\"tablist\">");
    subTab(true, escape("Checks"), -1);
    subTab(false, escape("Model calls"), calls.size());
    subTab(false, escape("Reader"), readerCalls.size());
    subTab(false, escape("Facts"), facts.size());
    subTab(false, escape("Build tasks"), tasks.size());
    html.append("</div>\n<div class=\"tab-panel\" role=\"tabpanel\">\n");
    outcomes(item, run);
    html.append("</div>\n<div class=\"tab-panel\" role=\"tabpanel\" hidden>\n");
    modelCalls(calls);
    html.append("</div>\n<div class=\"tab-panel\" role=\"tabpanel\" hidden>\n");
    readerCalls(readerCalls);
    html.append("</div>\n<div class=\"tab-panel\" role=\"tabpanel\" hidden>\n");
    facts(facts);
    html.append("</div>\n<div class=\"tab-panel\" role=\"tabpanel\" hidden>\n");
    buildTasks(tasks);
    html.append("</div>\n</div>\n");
  }

  private void subTab(boolean active, String title, int count) {
    html.append("<button type=\"button\" role=\"tab\" aria-selected=\"")
        .append(active)
        .append("\">")
        .append(title)
        .append(count < 0 ? "" : " <span class=\"count\">" + count + "</span>")
        .append("</button>");
  }

  private void outcomes(JsonNode item, JsonNode run) {
    html.append("<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr><th>")
        .append(escape("Check"))
        .append("</th><th>")
        .append(escape("Outcome"))
        .append("</th><th>")
        .append(escape("Expected"))
        .append("</th><th>")
        .append(escape("What the check found"))
        .append("</th></tr></thead>\n<tbody>\n");
    for (var check : item.path("checks")) {
      var outcome = run.path("outcomes").path(check.path("name").asText());
      html.append("<tr><td class=\"check\"><code>")
          .append(escape(check.path("name").asText()))
          .append("</code></td><td>")
          .append(outcomeMark(outcome.path("outcome").asText()))
          .append("</td><td class=\"wrap small\">")
          .append(escape(check.path("expected").asText()))
          .append("</td><td class=\"wrap\">")
          .append(escape(outcome.path("observed").asText()))
          .append("</td></tr>\n");
    }
    html.append("</tbody></table></div>\n");
  }

  private void modelCalls(JsonNode calls) {
    if (calls.isEmpty()) {
      empty(escape("No model was called."));
      return;
    }
    var number = 0;
    for (var call : calls) {
      number++;
      var head =
          "<span class=\"small\">#"
              + number
              + "</span> <code>"
              + escape(call.path("generator").asText())
              + "</code> ";
      if (call.path("route").asText().equals("evaluated")) {
        html.append("<div class=\"surface call evaluated\"><div class=\"call-head\">")
            .append(head)
            .append("<span class=\"who evaluated\">")
            .append(escape("answered by the evaluated model"))
            .append("</span></div>\n");
        exchange(call, true);
        html.append("</div>\n");
      } else {
        // A scripted answer is a premise, not what is evaluated: one line until opened.
        html.append("<details class=\"surface call scripted\"><summary>")
            .append(head)
            .append("<span class=\"who\">")
            .append(escape("scripted answer"))
            .append("</span></summary>\n");
        exchange(call, false);
        html.append("</details>\n");
      }
    }
  }

  private void exchange(JsonNode call, boolean answerOpen) {
    request(call);
    html.append("<details><summary>")
        .append(escape("Input"))
        .append("</summary><pre>")
        .append(escape(pretty(call.path("input").asText())))
        .append("</pre></details>\n");
    if (call.has("answer")) {
      html.append("<details")
          .append(answerOpen ? " open" : "")
          .append("><summary>")
          .append(escape("Answer"))
          .append("</summary><pre>")
          .append(escape(pretty(call.path("answer").asText())))
          .append("</pre></details>\n");
    }
    if (call.has("error")) {
      html.append("<div class=\"error-note\">")
          .append(escape(call.path("error").asText()))
          .append("</div>");
    }
  }

  /** The parts of a request besides its input: the instructions and the answer schema. */
  private void request(JsonNode call) {
    if (call.has("instructions")) {
      html.append("<details><summary>")
          .append(escape("Instructions"))
          .append("</summary><pre>")
          .append(escape(call.path("instructions").asText()))
          .append("</pre></details>\n");
    }
    if (call.has("answerSchema")) {
      html.append("<details><summary>")
          .append(escape("Answer schema"))
          .append("</summary><pre>")
          .append(escape(pretty(call.path("answerSchema").toString())))
          .append("</pre></details>\n");
    }
  }

  private void readerCalls(JsonNode calls) {
    if (calls.isEmpty()) {
      empty(escape("No check asked the reader."));
      return;
    }
    for (var call : calls) {
      html.append("<div class=\"surface call\">");
      request(call);
      html.append("<pre style=\"margin-top: .75rem\">")
          .append(escape(call.path("input").asText()))
          .append("</pre>");
      if (call.has("answer")) {
        html.append("<p style=\"margin-bottom: .75rem\">")
            .append(escape("Reply: "))
            .append("<code>")
            .append(escape(call.path("answer").asText()))
            .append("</code></p>");
      }
      if (call.has("error")) {
        html.append("<div class=\"error-note\">")
            .append(escape(call.path("error").asText()))
            .append("</div>");
      }
      html.append("</div>\n");
    }
  }

  private void facts(JsonNode facts) {
    if (facts.isEmpty()) {
      empty(escape("No Fact was recorded."));
      return;
    }
    var evaluatedCount = 0;
    for (var fact : facts) {
      if (fact.path("evaluated").asBoolean()) {
        evaluatedCount++;
      }
    }
    html.append("<label class=\"filter\"><input type=\"checkbox\" class=\"facts-filter\" checked> ")
        .append(escape("Show only the evaluated Generators' Facts"))
        .append(" (")
        .append(evaluatedCount)
        .append(escape(" of "))
        .append(facts.size())
        .append(")</label>\n");
    html.append("<div class=\"surface table-wrap\"><table class=\"data facts only-evaluated\">\n")
        .append("<thead><tr><th>")
        .append(escape("Element"))
        .append("</th><th>")
        .append(escape("Predicate"))
        .append("</th><th>")
        .append(escape("Value"))
        .append("</th><th>")
        .append(escape("State"))
        .append("</th><th>")
        .append(escape("Proposed by"))
        .append("</th><th>")
        .append(escape("Support"))
        .append("</th><th>")
        .append(escape("Decisions"))
        .append("</th></tr></thead>\n<tbody>\n");
    for (var fact : facts) {
      var evaluated = fact.path("evaluated").asBoolean();
      var state = fact.path("state").asText();
      html.append("<tr class=\"")
          .append(evaluated ? "evaluated" : "other")
          .append("\"><td class=\"wrap\"><code>")
          .append(escape(fact.path("element").asText()))
          .append("</code></td><td><code>")
          .append(escape(fact.path("predicate").asText()))
          .append("</code></td><td class=\"wrap\">")
          .append(escape(text(fact.path("value"))))
          .append("</td><td><span class=\"state ")
          .append(escape(state))
          .append("\">")
          .append(escape(state))
          .append("</span></td><td><code>")
          .append(escape(fact.path("proposedBy").asText()))
          .append("</code></td><td class=\"wrap small\">");
      lines(fact.path("checks"));
      html.append("</td><td class=\"wrap small\">");
      lines(fact.path("decisions"));
      html.append("</td></tr>\n");
    }
    html.append("</tbody></table></div>\n");
  }

  private void buildTasks(JsonNode tasks) {
    if (tasks.isEmpty()) {
      empty(escape("No build task ran."));
      return;
    }
    html.append("<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr>")
        .append("<th class=\"num\">#</th><th>")
        .append(escape("Generator"))
        .append("</th><th>")
        .append(escape("Status"))
        .append("</th><th>")
        .append(escape("Missing input or failure"))
        .append("</th></tr></thead>\n<tbody>\n");
    for (var task : tasks) {
      var failed = task.path("status").asText().equals("failed");
      html.append("<tr><td class=\"num small\">")
          .append(task.path("number").asLong())
          .append("</td><td><code>")
          .append(escape(task.path("work").asText()))
          .append("</code></td><td><span class=\"state")
          .append(failed ? " rejected" : "")
          .append("\">")
          .append(escape(task.path("status").asText()))
          .append("</span></td><td class=\"wrap small\">");
      lines(task.path("notes"));
      html.append("</td></tr>\n");
    }
    html.append("</tbody></table></div>\n");
  }

  // Pieces

  private void term(String term, String description) {
    html.append("<dt>").append(term).append("</dt><dd>").append(description).append("</dd>\n");
  }

  private void lines(JsonNode items) {
    var first = true;
    for (var item : items) {
      if (!first) {
        html.append("<br>");
      }
      html.append(escape(item.asText()));
      first = false;
    }
  }

  private void empty(String message) {
    html.append("<p class=\"empty\">").append(message).append("</p>\n");
  }

  private static String outcomeMark(String outcome) {
    return "<span class=\"outcome "
        + escape(outcome)
        + "\">"
        + switch (outcome) {
          case "passed" -> escape("passed");
          case "failed" -> escape("failed");
          default -> escape("no answer");
        }
        + "</span>";
  }

  private static String text(JsonNode value) {
    return value.isTextual() ? value.asText() : value.toString();
  }

  /** JSON as indented text, so a model's input and answer can be read; anything else as it is. */
  private static String pretty(String text) {
    try {
      var json = PRETTY.readTree(text);
      return json == null || json.isMissingNode() ? text : PRETTY.writeValueAsString(json);
    } catch (JsonProcessingException e) {
      return text;
    }
  }
}
