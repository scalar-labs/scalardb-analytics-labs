/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.cli;

import com.scalar.db.analytics.labs.application.cli.catalog.MetadataCommand;
import com.scalar.db.analytics.labs.application.cli.catalog.SourceCommand;
import com.scalar.db.analytics.labs.application.cli.query.QueryCommand;
import com.scalar.db.analytics.labs.application.cli.semantic.SemanticCommand;
import com.scalar.db.analytics.labs.application.cli.workspace.WorkspaceCommand;
import com.scalar.db.analytics.labs.application.web.InProcessCli;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import picocli.CommandLine;

/** Owns the standalone CLI transport and its process-facing input and output. */
public final class ScalarDbAnalyticsCli implements InProcessCli {
  private final CommandLine commandLine;
  private final QueryCommand queryCommand;
  private final SemanticCommand.SemanticBuildCommand buildCommand;
  private final ServeCommand serveCommand;

  public ScalarDbAnalyticsCli(PrintStream standardOutput, PrintStream standardError) {
    this(System.in, standardOutput, standardError, System.getenv());
  }

  ScalarDbAnalyticsCli(
      InputStream standardInput, PrintStream standardOutput, PrintStream standardError) {
    this(standardInput, standardOutput, standardError, System.getenv());
  }

  ScalarDbAnalyticsCli(
      InputStream standardInput,
      PrintStream standardOutput,
      PrintStream standardError,
      Map<String, String> environment) {
    commandLine = new CommandLine(new ScalarDbAnalyticsCommand());
    commandLine.addSubcommand("version", new VersionCommand());
    queryCommand = new QueryCommand(standardInput, environment);
    commandLine.addSubcommand("query", queryCommand);

    commandLine.addSubcommand("workspace", WorkspaceCommand.create(environment));
    commandLine.addSubcommand("source", SourceCommand.create(standardInput, environment));
    commandLine.addSubcommand("metadata", MetadataCommand.create(environment));
    buildCommand = new SemanticCommand.SemanticBuildCommand(environment);
    commandLine.addSubcommand(
        "semantic", SemanticCommand.create(buildCommand, standardInput, environment));
    // Each request of the Web UI runs its command in a CLI of its own, with the served workspace.
    // Its arguments come from the request, so none of them names a file of arguments to read.
    serveCommand =
        new ServeCommand(
            environment,
            servedEnvironment ->
                (input, output, error) -> {
                  var served = new ScalarDbAnalyticsCli(input, output, error, servedEnvironment);
                  served.commandLine.setExpandAtFiles(false);
                  return served;
                });
    commandLine.addSubcommand("serve", serveCommand);
    commandLine.setOut(new java.io.PrintWriter(standardOutput, true, StandardCharsets.UTF_8));
    commandLine.setErr(new java.io.PrintWriter(standardError, true, StandardCharsets.UTF_8));
  }

  /** The command tree, for checking what the packaged Agent Skill documents against it. */
  CommandLine commandLine() {
    return commandLine;
  }

  @Override
  public int execute(String... arguments) {
    return commandLine.execute(arguments);
  }

  /**
   * Delivers an interrupt: cancels a running query, asks a watching build run to stop after its
   * current task, or stops serving the Web UI. Returns false when nothing took the interrupt, so
   * the process stops at once.
   */
  @Override
  public boolean cancel() {
    return queryCommand.cancel() || buildCommand.requestStop() || serveCommand.requestStop();
  }

  @Override
  public void close() {
    queryCommand.close();
  }
}
