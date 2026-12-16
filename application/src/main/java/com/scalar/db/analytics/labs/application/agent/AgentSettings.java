/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import java.nio.file.Path;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Which agent host the Web UI talks with. Like the language model of construction, no credential is
 * part of them: each adapter runs a program that is already signed in.
 */
public sealed interface AgentSettings {
  /**
   * A locally installed, signed-in Claude Code run as {@code claude -p} per turn, with the
   * distribution's plugin, and with its tools limited to the plugin's CLI wrapper and skills.
   *
   * @param executable the {@code claude} program
   * @param model the model to pass to {@code --model}, or the host's default when absent
   * @param plugin the distribution's {@code plugins/scalardb-analytics} directory
   */
  record ClaudeCode(String executable, @Nullable String model, Path plugin)
      implements AgentSettings {
    public ClaudeCode {
      if (Objects.requireNonNull(executable, "executable").isBlank()) {
        throw new IllegalArgumentException("The claude adapter needs a program to run");
      }
      if (model != null && model.isBlank()) {
        throw new IllegalArgumentException("The claude adapter's model is blank");
      }
      Objects.requireNonNull(plugin, "plugin");
    }
  }

  /**
   * A configured shell command, run once per turn, to connect another agent host. It reads the
   * message on standard input and writes the turn's {@code text}, {@code operation}, and {@code
   * operation-result} agent events as JSON lines on standard output; see {@link CommandAgent}.
   *
   * @param command the command, run with {@code sh -c}
   */
  record Command(String command) implements AgentSettings {
    public Command {
      if (Objects.requireNonNull(command, "command").isBlank()) {
        throw new IllegalArgumentException("The command adapter needs a command");
      }
    }
  }
}
