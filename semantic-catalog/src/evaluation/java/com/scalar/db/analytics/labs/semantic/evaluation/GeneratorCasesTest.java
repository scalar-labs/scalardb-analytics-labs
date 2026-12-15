/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.scalar.db.analytics.labs.semantic.GeneratorCases;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Generator evaluation's own cases, run with a model that cannot be reached. */
class GeneratorCasesTest {
  @TempDir private Path directory = Path.of("");

  @Test
  void aModelThatNeverAnswersFailsTheEvaluationInsteadOfScoringIt() throws IOException {
    assertThat(evaluate("echo 'not signed in' >&2; exit 1")).contains("not signed in");
  }

  @Test
  void aModelThatOnlyEverAnswersWithNothingFailsTheEvaluationToo() throws IOException {
    evaluate("cat > /dev/null");
  }

  /** Runs the cases once with the model command, which must fail the run; returns its summary. */
  private String evaluate(String command) throws IOException {
    var exitCode =
        Main.execute(
            new Main(GeneratorCases::all),
            "--product-version=1.2.3",
            "--report-directory=" + directory,
            "--adapter=command",
            "--model=fake-1",
            "--command=" + command,
            "--repeat=1");

    assertThat(exitCode).isNotZero();
    try (var runs = Files.list(directory.resolve("generator"))) {
      var summary = Files.readString(runs.findFirst().orElseThrow().resolve("summary.md"));
      assertThat(summary)
          .contains(
              "| ec-orders-meaning | field-meaning-run-completes | 0% | 0% to 79% | 0 | 0 | 1 |");
      return summary;
    }
  }
}
