/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.cli;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.scalar.db.analytics.labs.application.ApplicationFailure;
import com.scalar.db.analytics.labs.application.Main;
import com.scalar.db.analytics.labs.application.agent.AgentAdapter;
import com.scalar.db.analytics.labs.application.agent.AgentSessions;
import com.scalar.db.analytics.labs.application.agent.AgentSettings;
import com.scalar.db.analytics.labs.application.web.InProcessCli;
import com.scalar.db.analytics.labs.application.web.WebServer;
import com.scalar.db.analytics.labs.application.workspace.Workspace;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/**
 * Runs the local workspace profile: one foreground process that keeps serving the Web UI for one
 * workspace on the loopback interface until interrupted.
 */
@Command(
    name = "serve",
    description =
        "Serves the Web UI for a workspace on 127.0.0.1 until interrupted. Not a remote or"
            + " multi-user server.")
final class ServeCommand implements Callable<Integer> {
  static final int DEFAULT_PORT = 7466;

  private final Map<String, String> environment;
  private final Function<Map<String, String>, InProcessCli.Factory> cli;
  private final CountDownLatch stopped = new CountDownLatch(1);
  private volatile boolean serving;

  @Mixin private WorkspaceOption workspaceOption = new WorkspaceOption();

  @Option(
      names = "--port",
      paramLabel = "PORT",
      description = "The port on 127.0.0.1; 0 picks a free one. Default: " + DEFAULT_PORT + ".")
  private int port = DEFAULT_PORT;

  @Option(
      names = "--agent",
      paramLabel = "ADAPTER",
      description = "The agent the Web UI talks with: claude, command, or none. Default: claude.")
  private String agent = "claude";

  @Option(
      names = "--agent-model",
      paramLabel = "MODEL",
      description = "With --agent claude, the model; Claude Code's default when absent.")
  private @Nullable String agentModel;

  @Option(
      names = "--agent-command",
      paramLabel = "COMMAND",
      description = "With --agent command, the shell command run once per turn.")
  private @Nullable String agentCommand;

  @Option(
      names = "--agent-plugin-dir",
      paramLabel = "DIR",
      description =
          "With --agent claude, the Claude Code plugin directory; the distribution's"
              + " plugins/scalardb-analytics when absent.")
  private @Nullable Path agentPluginDirectory;

  @Spec private @Nullable CommandSpec commandSpec;

  ServeCommand(
      Map<String, String> environment, Function<Map<String, String>, InProcessCli.Factory> cli) {
    this.environment = environment;
    this.cli = cli;
  }

  /** Stops a running server. Returns false when none runs, so the process stops at once. */
  boolean requestStop() {
    if (!serving) {
      return false;
    }
    stopped.countDown();
    return true;
  }

  @Override
  public Integer call() throws JsonProcessingException {
    var out = Objects.requireNonNull(commandSpec, "commandSpec").commandLine().getOut();
    try {
      var directory = workspaceOption.directory(environment).toAbsolutePath().normalize();
      Workspace.load(directory, environment);
      var served = new HashMap<>(environment);
      served.put(WorkspaceOption.ENVIRONMENT_VARIABLE, directory.toString());
      var sessions =
          agentSettings()
              .map(settings -> new AgentSessions(AgentAdapter.open(settings), directory));
      WebServer server;
      try {
        server =
            WebServer.start(port, cli.apply(Map.copyOf(served)), sessions.orElse(null), directory);
      } catch (IOException e) {
        throw new ApplicationFailure(
            "SERVE_FAILED",
            "The Web UI cannot listen on 127.0.0.1:" + port + ": " + e.getMessage());
      }
      try (server) {
        serving = true;
        var started = new LinkedHashMap<String, Object>();
        started.put("schema", "scalardb-analytics/serve");
        started.put("schemaVersion", "1");
        started.put("url", server.uri().toString());
        CliOutput.write(out, started);
        stopped.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        serving = false;
      }
      return CliOutput.SUCCESS;
    } catch (ApplicationFailure e) {
      return CliOutput.writeFailure(out, e);
    }
  }

  private Optional<AgentSettings> agentSettings() {
    try {
      return switch (agent) {
        case "none" -> Optional.empty();
        case "claude" ->
            Optional.of(new AgentSettings.ClaudeCode("claude", agentModel, pluginDirectory()));
        case "command" ->
            Optional.of(
                new AgentSettings.Command(
                    Optional.ofNullable(agentCommand)
                        .orElseThrow(
                            () ->
                                new ApplicationFailure(
                                    "INVALID_REQUEST", "--agent command needs --agent-command."))));
        default ->
            throw new ApplicationFailure(
                "INVALID_REQUEST", "Unknown agent adapter: " + agent + ".");
      };
    } catch (IllegalArgumentException e) {
      throw new ApplicationFailure(
          "INVALID_REQUEST", Objects.requireNonNullElse(e.getMessage(), "Invalid agent."));
    }
  }

  private Path pluginDirectory() {
    if (agentPluginDirectory != null) {
      return requirePlugin(agentPluginDirectory.toAbsolutePath().normalize());
    }
    return requirePlugin(distributionHome().resolve("plugins").resolve("scalardb-analytics"));
  }

  private static Path requirePlugin(Path plugin) {
    if (!Files.isExecutable(plugin.resolve("bin").resolve("scalardb-analytics"))) {
      throw new ApplicationFailure(
          "INVALID_REQUEST",
          "No Claude Code plugin at "
              + plugin
              + ". Run serve from the distribution, pass --agent-plugin-dir, or pass --agent none.");
    }
    return plugin;
  }

  /** The distribution's directory: the parent of the {@code lib} directory of this jar. */
  private static Path distributionHome() {
    try {
      var location = Main.class.getProtectionDomain().getCodeSource().getLocation().toURI();
      var jar = Path.of(location);
      var lib = jar.getParent();
      return lib == null || lib.getParent() == null ? jar : lib.getParent();
    } catch (URISyntaxException | SecurityException | NullPointerException e) {
      return Path.of(".");
    }
  }
}
