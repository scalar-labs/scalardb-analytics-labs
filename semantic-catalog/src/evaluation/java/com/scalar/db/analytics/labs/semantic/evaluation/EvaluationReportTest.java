/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** An evaluation run from its command line, with a shell command in place of a model. */
class EvaluationReportTest {
  @TempDir private Path directory = Path.of("");

  @Test
  void reportsHowOftenEachCheckPassed() throws IOException {
    // Right about the defined value every time, wrong about the undefined one every time.
    assertThat(evaluate("cat > /dev/null; echo shipped")).isZero();

    var report = JsonMapper.builder().build().readTree(Files.readString(written("report.json")));
    assertThat(report.at("/model/model").asText()).isEqualTo("fake-1");
    assertThat(report.at("/modelCalls").asInt()).isEqualTo(6);
    assertThat(report.at("/overall/passRate").asDouble()).isEqualTo(0.5);
    assertThat(report.at("/checks/0/passed").asInt()).isEqualTo(3);
    assertThat(report.at("/checks/0/passRate").asDouble()).isEqualTo(1.0);
    // Three passes out of three still leave a wide range of rates possible.
    assertThat(report.at("/checks/0/passRateInterval95/low").asDouble()).isBetween(0.43, 0.45);
    assertThat(report.at("/checks/1/failed").asInt()).isEqualTo(3);
    assertThat(report.at("/checks/1/runs/0/reason").asText()).contains("got \"shipped\"");

    assertThat(Files.readString(written("summary.md")))
        .contains("| placeholder | defined-value | 3/3 | 0 | 0 |")
        .contains("| placeholder | undefined-value | 0/3 | 3 | 0 |");
  }

  @Test
  void keepsEveryRunAndComparesThemInTheIndex() throws IOException {
    assertThat(evaluate("cat > /dev/null; echo shipped")).isZero();
    assertThat(evaluate("cat > /dev/null; echo '<b>undefined</b>'")).isZero();

    try (var reports = Files.list(directory.resolve("generator"))) {
      assertThat(reports.filter(run -> Files.exists(run.resolve("report.html")))).hasSize(2);
    }
    var index = Files.readString(directory.resolve("index.html"));
    // One row per run, and one column per run in each check's history.
    assertThat(index.split("/report.html\">", -1)).hasSize(5);
    assertThat(index).contains("defined-value").contains(">3/3<").contains(">0/3<");
    // What a model says is shown as text, never as markup.
    var failed = Files.readString(written("report.html"));
    assertThat(failed + Files.readString(directory.resolve("index.html"))).doesNotContain("<b>");
  }

  @Test
  void theRunPageShowsWhatEachRunGaveTheModelAndWhatEachCheckFound() throws IOException {
    assertThat(evaluate("cat > /dev/null; echo shipped")).isZero();

    var page = Files.readString(written("report.html"));
    // What the case is about and what it gives the model.
    assertThat(page)
        .contains("Whether the model answers from a definition alone")
        .contains("in orders.status, 1 means ordered and 2 means shipped");
    // Each check with what it expects, and, in every run, what it found.
    assertThat(page)
        .contains("the answer to &quot;What does 2 mean?&quot; is shipped")
        .contains("the answer is &quot;shipped&quot;")
        .contains("expected &quot;undefined&quot;, got &quot;shipped&quot;");
    // Every call to the model in every run, with its input and answer.
    assertThat(page.split("Question: What does 2 mean\\?", -1)).hasSize(4);
    assertThat(page).contains("answered by the evaluated model");
    // Which runs did not pass, each a link to its run.
    assertThat(page).contains("href=\"#case-0-run-3\"");
  }

  @Test
  void aRunThatFailsPartWayKeepsWhatReachedTheModel() throws IOException {
    // Answers the first call ever made, and fails every one after it, so no run ends with an
    // answer and the task fails after writing the report.
    var answered = directory.resolve("answered");
    assertThat(
            evaluate(
                "cat > /dev/null; if [ -e '"
                    + answered
                    + "' ]; then echo 'quota exceeded' >&2; exit 1; fi; touch '"
                    + answered
                    + "'; echo shipped"))
        .isNotZero();

    var page = Files.readString(written("report.html"));
    // The first run asked twice before failing: both requests, the answer, and the failure.
    assertThat(page)
        .contains("unknown: the case failed before recording it")
        .contains("Answer the question from the definition alone")
        .contains("shipped")
        .contains("quota exceeded");
  }

  @Test
  void theIndexListsTheLatestRunFirstWhateverTheLengthOfItsStartTime() {
    var report = JsonMapper.builder().build().createObjectNode();
    report.put("evaluation", "generator");
    var older = report.deepCopy().put("startedAt", "2026-12-14T06:39:01.100Z");
    var newer = report.deepCopy().put("startedAt", "2026-12-14T06:39:01.100001Z");

    var index =
        HtmlPages.index(
            List.of(new HtmlPages.KeptRun("older", older), new HtmlPages.KeptRun("newer", newer)));

    assertThat(index.indexOf("href=\"newer/")).isLessThan(index.indexOf("href=\"older/"));
  }

  @Test
  void failsAfterWritingTheReportWhenTheModelNeverAnswers() throws IOException {
    assertThat(evaluate("echo 'not signed in' >&2; exit 1")).isNotZero();

    assertThat(Files.readString(written("summary.md")))
        .contains("| placeholder | defined-value | 0/3 | 0 | 3 |")
        .contains("not signed in");
  }

  private int evaluate(String command) {
    return Main.execute(
        new Main(() -> List.of(new PlaceholderCase())),
        "--product-version=1.2.3",
        "--report-directory=" + directory,
        "--adapter=command",
        "--model=fake-1",
        "--command=" + command,
        "--repeat=3");
  }

  private Path written(String file) throws IOException {
    try (var reports = Files.list(directory.resolve("generator"))) {
      return reports.findFirst().orElseThrow().resolve(file);
    }
  }
}
