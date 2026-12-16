/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What an agent turn produced, in the product's own form, so a screen never reads an agent host's
 * output format. An adapter emits {@link Text}, {@link Operation}, and {@link OperationResult}; the
 * session adds the user's message, review presentations, and the end of each turn.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({
  @JsonSubTypes.Type(value = AgentEvent.UserMessage.class, name = "user-message"),
  @JsonSubTypes.Type(value = AgentEvent.Text.class, name = "text"),
  @JsonSubTypes.Type(value = AgentEvent.Operation.class, name = "operation"),
  @JsonSubTypes.Type(value = AgentEvent.OperationResult.class, name = "operation-result"),
  @JsonSubTypes.Type(value = AgentEvent.Presentation.class, name = "presentation"),
  @JsonSubTypes.Type(value = AgentEvent.TurnEnd.class, name = "turn-end")
})
public sealed interface AgentEvent {
  /** The message the person sent, which starts a turn. */
  record UserMessage(String text) implements AgentEvent {
    public UserMessage {
      Objects.requireNonNull(text, "text");
    }
  }

  /** Text the agent wrote to the person. */
  record Text(String text) implements AgentEvent {
    public Text {
      Objects.requireNonNull(text, "text");
    }
  }

  /**
   * A tool call the agent made, such as a CLI command.
   *
   * @param id the identifier that the matching {@link OperationResult} carries
   * @param tool the host's tool name
   * @param command the command line for a shell tool, or the tool's input as JSON text otherwise
   */
  record Operation(String id, String tool, String command) implements AgentEvent {
    public Operation {
      Objects.requireNonNull(id, "id");
      Objects.requireNonNull(tool, "tool");
      Objects.requireNonNull(command, "command");
    }
  }

  /** What a tool call returned. */
  record OperationResult(String id, String output, boolean failed) implements AgentEvent {
    public OperationResult {
      Objects.requireNonNull(id, "id");
      Objects.requireNonNull(output, "output");
    }
  }

  /**
   * A review presentation the agent registered through the CLI, so the screen can let the person
   * answer it as themselves.
   */
  record Presentation(long presentation) implements AgentEvent {}

  /** The end of a turn. */
  record TurnEnd(Outcome outcome, @Nullable String message) implements AgentEvent {
    public TurnEnd {
      Objects.requireNonNull(outcome, "outcome");
    }
  }

  /** How a turn ended. */
  enum Outcome {
    COMPLETED,
    FAILED,
    CANCELLED;

    @com.fasterxml.jackson.annotation.JsonValue
    String json() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }
  }
}
