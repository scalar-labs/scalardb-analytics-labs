/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import java.nio.file.Path;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Starts conversations with an agent host. The host is external: the adapter only starts it, passes
 * messages, and translates its output; the agent's model, planning, and prompts are the host's.
 */
public interface AgentAdapter {
  /** The adapter's name and settings, without anything secret, for showing which agent answers. */
  Map<String, Object> identity();

  /** Starts a conversation in which the agent works on the given workspace. */
  Conversation start(Path workspace);

  /** One conversation; its turns run one at a time. */
  interface Conversation {
    /**
     * Sends one message and blocks until the agent's turn ends, passing each event the turn
     * produces to {@code events} as it arrives.
     *
     * @return how the turn ended and, when it did not complete, why
     */
    AgentEvent.TurnEnd send(String message, Consumer<AgentEvent> events);

    /** Stops the running turn, if any; {@link #send} then returns a cancelled turn. */
    void cancel();
  }

  /** Opens the adapter the settings name. */
  static AgentAdapter open(AgentSettings settings) {
    return switch (settings) {
      case AgentSettings.ClaudeCode claude -> new ClaudeCodeAgent(claude);
      case AgentSettings.Command command -> new CommandAgent(command);
    };
  }
}
