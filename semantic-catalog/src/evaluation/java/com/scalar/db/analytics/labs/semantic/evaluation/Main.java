/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.scalar.db.analytics.labs.semantic.GeneratorCases;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModelSettings;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.Spec;

/**
 * Runs one evaluation and writes its report. A low score is a result, not a failure; the exit code
 * is non-zero only when the evaluation could not measure anything.
 */
@Command(
    name = "evaluation",
    mixinStandardHelpOptions = true,
    sortOptions = false,
    showDefaultValues = true,
    description = "Runs an evaluation against a real language model and reports its scores.")
public final class Main implements Callable<Integer> {
  private static final String DEFAULT_CLAUDE_MODEL = "claude-sonnet-5-5";
  private static final String EVALUATION = "generator";
  private static final DateTimeFormatter DIRECTORY_TIME =
      DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss.SSS'Z'").withZone(ZoneOffset.UTC);

  /** The adapters of {@link LanguageModelSettings}, as the command line names them. */
  enum Adapter {
    claude,
    codex,
    command
  }

  @Spec private @Nullable CommandSpec spec;

  @Option(
      names = "--adapter",
      defaultValue = "claude",
      description = "How the model is reached: ${COMPLETION-CANDIDATES}.")
  private Adapter adapter = Adapter.claude;

  @Option(
      names = "--model",
      description =
          "The concrete model. The claude adapter defaults to "
              + DEFAULT_CLAUDE_MODEL
              + "; the others need one.")
  private @Nullable String model;

  @Option(names = "--command", description = "The shell command the command adapter runs.")
  private @Nullable String command;

  @Option(
      names = "--timeout-seconds",
      defaultValue = "300",
      description = "How long one answer may take.")
  private long timeoutSeconds;

  @Option(names = "--repeat", defaultValue = "5", description = "How many times each case runs.")
  private int repeat;

  @Option(
      names = "--reader-model",
      defaultValue = DEFAULT_CLAUDE_MODEL,
      description =
          "The claude model that reads free-text values. Keep it fixed when comparing models.")
  private String readerModel = DEFAULT_CLAUDE_MODEL;

  @Option(names = "--product-version", required = true, hidden = true)
  private String productVersion = "";

  @Option(names = "--report-directory", required = true, hidden = true)
  private Path reportDirectory = Path.of("");

  /** The cases to run, opened only once the arguments are known to be valid. */
  private final Supplier<List<EvaluationCase>> cases;

  Main(Supplier<List<EvaluationCase>> cases) {
    this.cases = cases;
  }

  public static void main(String[] args) {
    System.exit(execute(new Main(GeneratorCases::all), args));
  }

  static int execute(Main main, String... args) {
    return new CommandLine(main).setCaseInsensitiveEnumValuesAllowed(true).execute(args);
  }

  @Override
  public Integer call() throws IOException {
    if (repeat < 1) {
      throw invalid("--repeat must be at least 1");
    }
    var languageModel = LanguageModel.open(settings());
    var startedAt = Instant.now();
    var started = System.nanoTime();
    var reader = LanguageModel.open(readerSettings());
    var result =
        Evaluation.run(cases.get(), new Models(languageModel, reader), repeat, System.out::println);
    var elapsed = Duration.ofNanos(System.nanoTime() - started);

    // A directory per run, so that the reports of different models and prompts stay side by side.
    var directory = newRunDirectory(startedAt);
    new Report(
            EVALUATION,
            productVersion,
            languageModel.identity(),
            reader.identity(),
            repeat,
            startedAt,
            elapsed,
            result)
        .write(directory);
    var index = new ReportDirectory(reportDirectory, System.err).writeIndex();
    System.out.println("Report: " + directory.resolve(Report.HTML_FILE));
    System.out.println("All runs: " + index);
    if (!result.answered()) {
      System.err.println("The model gave no usable answer in any run; see the summary.");
      return CommandLine.ExitCode.SOFTWARE;
    }
    return CommandLine.ExitCode.OK;
  }

  private Path newRunDirectory(Instant startedAt) throws IOException {
    var parent = reportDirectory.resolve(EVALUATION);
    Files.createDirectories(parent);
    var name = DIRECTORY_TIME.format(startedAt);
    for (var attempt = 1; ; attempt++) {
      try {
        return Files.createDirectory(parent.resolve(attempt == 1 ? name : name + "-" + attempt));
      } catch (FileAlreadyExistsException e) {
        // Another run started in the same millisecond; take the next name.
      }
    }
  }

  private LanguageModelSettings settings() {
    var timeout = timeout();
    if (command != null && adapter != Adapter.command) {
      throw invalid("--command applies only to --adapter=command");
    }
    try {
      return switch (adapter) {
        case claude ->
            new LanguageModelSettings.Claude(model == null ? DEFAULT_CLAUDE_MODEL : model, timeout);
        case codex -> new LanguageModelSettings.Codex(model == null ? "" : model, timeout);
        case command ->
            new LanguageModelSettings.Command(
                command == null ? "" : command, model == null ? "" : model, timeout);
      };
    } catch (IllegalArgumentException e) {
      throw invalid(String.valueOf(e.getMessage()));
    }
  }

  private LanguageModelSettings readerSettings() {
    try {
      return new LanguageModelSettings.Claude(readerModel, timeout());
    } catch (IllegalArgumentException e) {
      throw invalid("--reader-model: " + e.getMessage());
    }
  }

  private Duration timeout() {
    return Duration.ofSeconds(timeoutSeconds);
  }

  private ParameterException invalid(String message) {
    if (spec == null) {
      throw new IllegalStateException(message);
    }
    return new ParameterException(spec.commandLine(), message);
  }
}
