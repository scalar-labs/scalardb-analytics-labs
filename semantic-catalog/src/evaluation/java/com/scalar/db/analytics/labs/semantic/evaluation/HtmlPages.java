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

  /**
   * The stylesheet, Bulma, from a CDN at a fixed version whose content the integrity hash pins; a
   * page opened without a network shows its content unstyled.
   */
  private static final String STYLESHEET =
      "<link rel=\"stylesheet\""
          + " href=\"https://cdn.jsdelivr.net/npm/bulma@1.0.4/css/bulma.min.css\""
          + " integrity=\"sha384-DCY3M8xLkMu6c9IKcKbe+jHKMjelnwC0p+SBaxfHxoBYZWdJF2X400UdBCgATtAB\""
          + " crossorigin=\"anonymous\">";

  /** The fonts: IBM Plex Sans for text, IBM Plex Mono for identifiers. */
  private static final String FONTS =
      "<link rel=\"preconnect\" href=\"https://fonts.googleapis.com\">"
          + "<link rel=\"preconnect\" href=\"https://fonts.gstatic.com\" crossorigin>"
          + "<link rel=\"stylesheet\" href=\"https://fonts.googleapis.com/css2?"
          + "family=IBM+Plex+Mono:wght@400;500&family=IBM+Plex+Sans:wght@400;500;600&"
          + "family=IBM+Plex+Sans+JP:wght@400;500;600&display=swap\">";

  /**
   * The design on top of Bulma: an app shell with a top bar, a full-height sidebar, and a content
   * pane that scroll apart; cool neutral surfaces, one accent for navigation, and three colors kept
   * for outcomes.
   */
  private static final String STYLE =
      """
      :root {
        --canvas: #f5f6f8; --surface: #ffffff; --sidebar: #eceef2; --ink: #1b1e24;
        --muted: #5d6472; --faint: #8a91a0; --line: #dfe2e8; --line-strong: #c9cdd6;
        --accent: #3b4fd8; --accent-soft: #e5e8fb;
        --pass: #15683f; --pass-soft: #dff3e9; --fail: #a8203a; --fail-soft: #fbe4e7;
        --none: #7f5209; --none-soft: #fbefd9;
        --sans: "IBM Plex Sans", "IBM Plex Sans JP", system-ui, sans-serif;
        --mono: "IBM Plex Mono", ui-monospace, monospace;
        --bar: 3.5rem; --side: 18.5rem;
        --bulma-family-primary: var(--sans); --bulma-family-code: var(--mono);
        --bulma-body-color: var(--ink); --bulma-text: var(--ink); --bulma-text-strong: var(--ink);
        --bulma-scheme-main: var(--surface); --bulma-body-background-color: var(--canvas);
        --bulma-border: var(--line); --bulma-link-text: var(--accent);
      }
      @media (prefers-color-scheme: dark) {
        :root {
          --canvas: #17191e; --surface: #1e2127; --sidebar: #1a1c21; --ink: #e6e8ec;
          --muted: #a4abb8; --faint: #7a8190; --line: #2f333b; --line-strong: #40454f;
          --accent: #8c9bff; --accent-soft: #272d52;
          --pass: #4cc38a; --pass-soft: #183528; --fail: #f2697b; --fail-soft: #3d1d23;
          --none: #e3a843; --none-soft: #3a2c14;
        }
      }
      [hidden] { display: none !important; }
      html, body { height: 100%; overflow: hidden; }
      body { background: var(--canvas); color: var(--ink); font: 400 15px/1.55 var(--sans); }
      a { color: var(--accent); }
      :focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }
      code, pre, .mono { font-family: var(--mono); }
      code { font-size: .86em; color: var(--ink); background: none; padding: 0; }

      /* Shell */
      .shell { display: grid; height: 100%; grid-template-rows: var(--bar) 1fr;
        grid-template-columns: var(--side) 1fr; grid-template-areas: "bar bar" "side main"; }
      .topbar { grid-area: bar; display: flex; align-items: center; gap: 1rem;
        padding: 0 1.25rem; background: var(--surface); border-bottom: 1px solid var(--line); }
      .topbar .bar-title { font-weight: 600; font-size: 16px; }
      .topbar .bar-title .when { font-weight: 400; color: var(--muted); margin-left: .5rem; }
      .topbar .back { display: inline-flex; align-items: center; gap: .3rem; color: var(--muted);
        text-decoration: none; font-size: 14px; padding: .3rem .55rem .3rem .35rem;
        margin-left: -.35rem; border-radius: 6px; }
      .topbar .back:hover { color: var(--ink);
        background: color-mix(in srgb, var(--ink) 6%, transparent); }
      .topbar .divider { width: 1px; height: 1.25rem; background: var(--line-strong); }
      .side { grid-area: side; overflow-y: auto; background: var(--sidebar);
        border-right: 1px solid var(--line); padding: 1rem .75rem 2rem; }
      .main { grid-area: main; overflow-y: auto; }
      .page { max-width: 76rem; padding: 2rem 2.5rem 5rem; }
      .index .main { grid-column: 1 / -1; }
      @media (max-width: 52rem) {
        .shell { grid-template-columns: 1fr; grid-template-rows: var(--bar) auto 1fr;
          grid-template-areas: "bar" "side" "main"; }
        .side { border-right: none; border-bottom: 1px solid var(--line); max-height: 12rem; }
        .page { padding: 1.5rem 1rem 4rem; }
      }

      /* Sidebar */
      .nav-group { margin-bottom: 1.25rem; }
      .nav-heading { color: var(--faint); font-size: 13px; padding: 0 .6rem .35rem; }
      .nav a { display: flex; align-items: center; gap: .5rem; padding: .4rem .6rem;
        border-radius: 6px; color: var(--ink); text-decoration: none; font-size: 14px; }
      .nav a:hover { background: color-mix(in srgb, var(--ink) 6%, transparent); }
      .nav a[aria-current="page"] { background: var(--surface); box-shadow: inset 0 0 0 1px var(--line); font-weight: 600; }
      .nav .name { flex: 1; min-width: 0; overflow-wrap: anywhere; font-family: var(--mono);
        font-size: 13.5px; }
      .nav .name.plain { font-family: var(--sans); font-size: 14px; }
      .nav .score { color: var(--muted); font-variant-numeric: tabular-nums; font-size: 13px; }
      .dot { width: .5rem; height: .5rem; border-radius: 50%; flex: none; }
      .dot.pass { background: var(--pass); } .dot.fail { background: var(--fail); }

      /* Content */
      h1.view-title { font-size: 30px; line-height: 1.25; font-weight: 600; margin: 0 0 .5rem; }
      h1.view-title.mono { font-family: var(--mono); font-weight: 500; font-size: 25px; }
      .lede { color: var(--muted); max-width: 72ch; margin-bottom: 1.75rem; font-size: 16px; }
      h2.section-title { font-size: 19px; font-weight: 600; margin: 2.25rem 0 .75rem; }
      .surface { background: var(--surface); border: 1px solid var(--line); border-radius: 8px; }
      .facts-list { display: grid; grid-template-columns: max-content 1fr; gap: .45rem 1.5rem;
        padding: 1rem 1.25rem; margin: 0; }
      .facts-list dt { color: var(--muted); }
      .facts-list dd { margin: 0; }
      .summary-line { font-size: 16px; margin: 0 0 1rem; }
      .summary-line strong { font-size: 22px; font-weight: 600; }

      /* Tables */
      .table-wrap { overflow-x: auto; }
      table.data { width: 100%; border-collapse: collapse; font-size: 14px; background: var(--surface); }
      table.data th, table.data td { padding: .5rem .75rem; border-bottom: 1px solid var(--line);
        text-align: left; vertical-align: top; color: var(--ink); }
      table.data thead th { font-weight: 500; color: var(--muted); background: var(--surface);
        position: sticky; top: 0; z-index: 1; border-bottom-color: var(--line-strong); }
      table.data tbody tr:last-child td { border-bottom: none; }
      table.data tr.group th { background: var(--canvas); padding-top: .65rem;
        border-top: 1px solid var(--line); }
      table.data tr.group th a { color: var(--ink); text-decoration: none; }
      table.data tr.group th a:hover code { color: var(--accent); }
      table.data tbody tr:hover td { background: color-mix(in srgb, var(--accent) 4%, transparent); }
      table.data td.num, table.data th.num { text-align: right; font-variant-numeric: tabular-nums;
        white-space: nowrap; }
      table.data td.check { white-space: nowrap; }
      .wrap { overflow-wrap: anywhere; }
      .small { font-size: 13px; color: var(--muted); }

      /* Outcomes */
      .outcome { display: inline-flex; align-items: center; gap: .35rem; font-size: 13px;
        font-weight: 500; padding: .1rem .5rem; border-radius: 999px; white-space: nowrap; }
      .outcome.passed { color: var(--pass); background: var(--pass-soft); }
      .outcome.failed { color: var(--fail); background: var(--fail-soft); }
      .outcome.no-answer { color: var(--none); background: var(--none-soft); }
      .state { font-size: 13px; color: var(--muted); }
      .state.confirmed { color: var(--pass); } .state.rejected, .state.retired { color: var(--fail); }
      .state.candidate { color: var(--none); }
      .runs { display: flex; gap: 3px; }
      .runs a { width: 15px; height: 15px; border-radius: 3px; display: block; }
      .runs a.passed { background: var(--pass); } .runs a.failed { background: var(--fail); }
      .runs a.no-answer { background: var(--none); }
      .runs a:hover { outline: 2px solid var(--ink); outline-offset: 1px; }
      .rate { font-variant-numeric: tabular-nums; }
      .rate.low { color: var(--fail); font-weight: 600; }
      .legend { display: flex; gap: 1rem; font-size: 13px; color: var(--muted); margin-bottom: .5rem; }
      .legend span::before { content: ""; display: inline-block; width: 10px; height: 10px;
        border-radius: 2px; margin-right: .35rem; vertical-align: -1px; }
      .legend .passed::before { background: var(--pass); }
      .legend .failed::before { background: var(--fail); }
      .legend .no-answer::before { background: var(--none); }

      /* Tabs */
      .tablist { display: flex; gap: 1.25rem; border-bottom: 1px solid var(--line);
        margin-bottom: 1rem; overflow-x: auto; }
      .tablist button { font: 500 14px var(--sans); color: var(--muted); background: none;
        border: none; border-bottom: 2px solid transparent; padding: .55rem 0; cursor: pointer;
        display: inline-flex; align-items: center; gap: .4rem; white-space: nowrap; }
      .tablist button:hover { color: var(--ink); }
      .tablist button[aria-selected="true"] { color: var(--ink); border-bottom-color: var(--accent); }
      .tablist.sub { gap: .25rem; border-bottom: none; }
      .tablist.sub button { border: 1px solid transparent; border-radius: 6px; padding: .3rem .65rem; }
      .tablist.sub button[aria-selected="true"] { background: var(--surface); border-color: var(--line); }
      .count { color: var(--faint); font-weight: 400; font-variant-numeric: tabular-nums; }
      .count.bad { color: var(--fail); font-weight: 600; }

      /* Setup, calls, evidence */
      .setup { padding: 1rem 1.25rem; }
      .setup .facts-list { padding: 0 0 .75rem; }
      details { border-top: 1px solid var(--line); }
      details > summary { cursor: pointer; padding: .55rem 0; color: var(--ink); }
      details > summary:hover { color: var(--accent); }
      pre { background: var(--canvas); color: var(--ink); border: 1px solid var(--line);
        border-radius: 6px; padding: .75rem 1rem; font-size: 13px; line-height: 1.5;
        white-space: pre-wrap; overflow-wrap: anywhere; max-height: 28rem; overflow-y: auto;
        margin: 0 0 .75rem; }
      .call { padding: .25rem 1rem; margin-bottom: .5rem; }
      .call.evaluated { border-left: 3px solid var(--accent); padding-top: .75rem; }
      .call-head { display: flex; align-items: center; gap: .6rem; margin-bottom: .5rem; }
      .call.scripted { padding: 0 1rem; }
      .call.scripted > summary { border: none; display: flex; gap: .6rem; align-items: center; }
      .call.scripted details { border-top: 1px solid var(--line); }
      .who { font-size: 13px; color: var(--muted); }
      .who.evaluated { color: var(--accent); font-weight: 500; }
      .error-note { color: var(--fail); background: var(--fail-soft); border-radius: 6px;
        padding: .6rem .9rem; margin-bottom: 1rem; }
      .filter { display: flex; align-items: center; gap: .5rem; font-size: 14px; color: var(--muted);
        margin-bottom: .75rem; }
      table.facts.only-evaluated tr.other { display: none; }
      tr.evaluated td:first-child { box-shadow: inset 3px 0 0 var(--accent); }
      .empty { color: var(--muted); padding: 1rem 0; }
      @media (prefers-reduced-motion: no-preference) { .tablist button { transition: color .15s; } }
      """;

  private static final String SCRIPT =
      """
      (function () {
        document.querySelectorAll(".tab-group").forEach(function (group) {
          var tabs = group.querySelectorAll(":scope > .tablist > button");
          var panels = group.querySelectorAll(":scope > .tab-panel");
          tabs.forEach(function (tab, index) {
            tab.addEventListener("click", function () {
              // A run tab names its run in the address, so a link to that run, or to
              // another, always shows the run it names.
              if (/^case-[0-9]+-run-[0-9]+$/.test(tab.id) && location.hash !== "#" + tab.id) {
                history.replaceState(null, "", "#" + tab.id);
              }
              tabs.forEach(function (other, i) {
                other.setAttribute("aria-selected", String(i === index));
              });
              panels.forEach(function (panel, i) { panel.hidden = i !== index; });
            });
          });
        });
        document.querySelectorAll(".facts-filter").forEach(function (box) {
          box.addEventListener("change", function () {
            var table = box.closest(".tab-panel").querySelector("table.facts");
            table.classList.toggle("only-evaluated", box.checked);
          });
        });
        var main = document.querySelector(".main");
        var views = document.querySelectorAll("section.view");
        function show() {
          if (views.length === 0) { return; }
          var target = location.hash.slice(1) || "overview";
          var run = /^(case-[0-9]+)-run-[0-9]+$/.exec(target);
          var view = run ? run[1] : target;
          if (!document.getElementById(view)) { view = "overview"; }
          views.forEach(function (section) { section.hidden = section.id !== view; });
          document.querySelectorAll(".nav a").forEach(function (link) {
            if (link.getAttribute("href") === "#" + view) {
              link.setAttribute("aria-current", "page");
            } else {
              link.removeAttribute("aria-current");
            }
          });
          var tab = run ? document.getElementById(target) : null;
          if (tab) {
            tab.click();
            tab.scrollIntoView({ block: "start" });
          } else if (main) {
            main.scrollTop = 0;
          }
        }
        window.addEventListener("hashchange", show);
        show();
      })();
      """;

  private HtmlPages() {}

  /** One run's page, which sits two directories below the index. */
  static String run(JsonNode report) {
    return RunPage.render(report);
  }

  /**
   * The bar at the top of a page: a link back, and the title.
   *
   * @param title the title, as markup
   */
  static void topBar(StringBuilder html, String back, String title) {
    html.append("<header class=\"topbar\">");
    if (!back.isEmpty()) {
      html.append("<a class=\"back\" href=\"")
          .append(back)
          .append("\"><svg aria-hidden=\"true\" viewBox=\"0 0 16 16\" width=\"16\" height=\"16\">")
          .append("<path d=\"M10 3 5 8l5 5\" fill=\"none\" stroke=\"currentColor\"")
          .append(
              " stroke-width=\"1.6\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/></svg>")
          .append(escape("All runs"))
          .append("</a><span class=\"divider\" aria-hidden=\"true\"></span>");
    }
    html.append("<div class=\"bar-title\">").append(title).append("</div></header>\n");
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
    html.append("<div class=\"shell index\">\n");
    topBar(html, "", escape("Evaluation reports"));
    html.append("<main class=\"main\"><div class=\"page\">\n<h1 class=\"view-title\">")
        .append(escape("Evaluation reports"))
        .append("</h1>\n<p class=\"lede\">")
        .append(
            escape(
                "Every run kept on this machine, latest first. Open a run to see what each case"
                    + " was given and what came back; compare runs in each check's pass rate"
                    + " below."))
        .append("</p>\n");
    if (byEvaluation.isEmpty()) {
      html.append("<p class=\"empty\">")
          .append(
              escape("No run has been kept yet. Run ./gradlew generatorEvaluation to make one."))
          .append("</p>\n");
    }
    byEvaluation.forEach(
        (evaluation, kept) -> {
          var latestFirst =
              kept.stream()
                  .sorted(Comparator.comparing((KeptRun run) -> startedAt(run.report())).reversed())
                  .toList();
          html.append("<h2 class=\"section-title\">Runs of <code>")
              .append(escape(evaluation))
              .append("</code></h2>\n");
          runsTable(html, latestFirst);
          historyTable(html, latestFirst.subList(0, Math.min(HISTORY_RUNS, latestFirst.size())));
        });
    html.append("</div></main>\n</div>\n");
    return close(html);
  }

  /** A run's start time as a reader scans it: date, hours and minutes, and the zone. */
  static String when(JsonNode report) {
    var text = report.path("startedAt").asText();
    try {
      var time = Instant.parse(text);
      return java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
          .withZone(java.time.ZoneOffset.UTC)
          .format(time);
    } catch (DateTimeParseException e) {
      return text;
    }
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
    html.append("<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr><th>")
        .append(escape("Started"))
        .append("</th><th>")
        .append(escape("Model"))
        .append("</th><th>")
        .append(escape("Product version"))
        .append("</th><th class=\"num\">")
        .append(escape("Runs of each case"))
        .append("</th><th class=\"num\">")
        .append(escape("Model calls"))
        .append("</th><th class=\"num\">")
        .append(escape("Checks passed in every run"))
        .append("</th></tr></thead>\n<tbody>\n");
    for (var run : runs) {
      var report = run.report();
      html.append("<tr><td class=\"check\"><a href=\"")
          .append(escape(run.path()))
          .append("/report.html\">")
          .append(escape(when(report)))
          .append("</a></td><td>")
          .append(escape(modelLabel(report.path("model"))))
          .append("</td><td><code>")
          .append(escape(report.path("productVersion").asText()))
          .append("</code></td><td class=\"num\">")
          .append(report.path("repeat").asInt())
          .append("</td><td class=\"num\">")
          .append(report.path("modelCalls").asInt())
          .append("</td>");
      var always = alwaysPassed(report);
      passes(html, always[0], always[1]);
      html.append("</tr>\n");
    }
    html.append("</tbody></table></div>\n");
  }

  /**
   * Each check's pass rate in each run, grouped by case, so a change of model or prompt shows as a
   * column.
   */
  private static void historyTable(StringBuilder html, List<KeptRun> runs) {
    // Case, then check, in the order they first appear, newest run first.
    var cases = new LinkedHashMap<String, LinkedHashSet<String>>();
    var rates = new ArrayList<Map<String, JsonNode>>();
    for (var run : runs) {
      var byCheck = new LinkedHashMap<String, JsonNode>();
      for (var check : run.report().path("checks")) {
        var caseName = check.path("case").asText();
        var name = check.path("check").asText();
        cases.computeIfAbsent(caseName, ignored -> new LinkedHashSet<>()).add(name);
        byCheck.put(caseName + "\u0000" + name, check);
      }
      rates.add(byCheck);
    }
    html.append("<h2 class=\"section-title\">")
        .append(escape("Runs each check passed, latest run first"))
        .append("</h2>\n<div class=\"surface table-wrap\"><table class=\"data\">\n<thead><tr><th>")
        .append(escape("Check"))
        .append("</th>");
    for (var run : runs) {
      html.append("<th class=\"num\"><a href=\"")
          .append(escape(run.path()))
          .append("/report.html\">")
          .append(escape(when(run.report())))
          .append("</a><div class=\"small\">")
          .append(escape(run.report().path("model").path("model").asText()))
          .append("</div></th>");
    }
    html.append("</tr></thead>\n");
    cases.forEach(
        (caseName, checks) -> {
          html.append("<tbody><tr class=\"group\"><th colspan=\"")
              .append(runs.size() + 1)
              .append("\"><code>")
              .append(escape(caseName))
              .append("</code></th></tr>\n");
          for (var check : checks) {
            html.append("<tr><td class=\"check\"><code>")
                .append(escape(check))
                .append("</code></td>");
            for (var byCheck : rates) {
              var result = byCheck.get(caseName + "\u0000" + check);
              if (result == null) {
                html.append("<td class=\"num small\">–</td>");
              } else {
                passes(
                    html,
                    result.path("passed").asInt(),
                    result.path("passed").asInt()
                        + result.path("failed").asInt()
                        + result.path("noAnswer").asInt());
              }
            }
            html.append("</tr>\n");
          }
          html.append("</tbody>\n");
        });
    html.append("</table></div>\n");
  }

  /**
   * How many runs a check passed out of how many it ran, marked when it did not pass them all. A
   * count rather than a rate, because a few runs cannot say much more than the count does.
   */
  static void passes(StringBuilder html, int passed, int runs) {
    html.append("<td class=\"num rate")
        .append(passed < runs ? " low" : "")
        .append("\">")
        .append(passed)
        .append("/")
        .append(runs)
        .append("</td>");
  }

  /** The checks of a report that passed every run, and how many checks it has. */
  static int[] alwaysPassed(JsonNode report) {
    var repeat = report.path("repeat").asInt();
    var always = 0;
    var checks = report.path("checks");
    for (var check : checks) {
      if (check.path("passed").asInt() == repeat) {
        always++;
      }
    }
    return new int[] {always, checks.size()};
  }

  static String modelLabel(JsonNode model) {
    return model.path("model").asText() + " (" + model.path("adapter").asText() + ")";
  }

  static void open(StringBuilder html, String title) {
    html.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
        .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
        .append("<title>")
        .append(escape(title))
        .append("</title>\n")
        .append(STYLESHEET)
        .append(FONTS)
        .append("\n<style>\n")
        .append(STYLE)
        .append("</style>\n</head>\n<body>\n");
  }

  static String close(StringBuilder html) {
    return html.append("<script>\n")
        .append(SCRIPT)
        .append("</script>\n</body>\n</html>\n")
        .toString();
  }

  static String percent(double rate) {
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
