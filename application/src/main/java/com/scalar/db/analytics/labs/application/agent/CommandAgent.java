/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.application.cli.WorkspaceOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Talks with an agent host through a configured command, run with {@code sh -c} once per turn.
 *
 * <p>The command reads the person's message on standard input. Its environment names the workspace
 * in {@value WorkspaceOption#ENVIRONMENT_VARIABLE} and the conversation in {@value #CONVERSATION},
 * which stays the same across the conversation's turns, so the command can keep its own session. It
 * writes the turn's events as {@code scalardb-analytics/agent-event} JSON lines, each one of {@code
 * {"type": "text", "text": ...}}, {@code {"type": "operation", "id": ..., "tool": ..., "command":
 * ...}}, or {@code {"type": "operation-result", "id": ..., "output": ..., "failed": ...}}. A line
 * may carry the envelope's {@code schema}, {@code schemaVersion}, and {@code sequence}, as the Web
 * UI reads it; the session numbers events itself. Other lines, and events of another schema or
 * version, are ignored. Exit code 0 completes the turn; any other fails it with the end of standard
 * error as the reason.
 */
final class CommandAgent implements AgentAdapter {
  /** The environment variable that names the conversation. */
  static final String CONVERSATION = "SCALARDB_ANALYTICS_AGENT_CONVERSATION";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final AgentSettings.Command settings;

  CommandAgent(AgentSettings.Command settings) {
    this.settings = settings;
  }

  @Override
  public Map<String, Object> identity() {
    return Map.of("adapter", "command");
  }

  @Override
  public Conversation start(Path workspace) {
    var conversation = UUID.randomUUID().toString();
    return new Conversation() {
      @Override
      public synchronized AgentEvent.TurnEnd send(
          String message, Consumer<AgentEvent> events, TurnCancellation cancellation) {
        return ProcessTurn.run(
            List.of("sh", "-c", settings.command()),
            workspace,
            Map.of(
                WorkspaceOption.ENVIRONMENT_VARIABLE,
                workspace.toString(),
                CONVERSATION,
                conversation),
            message,
            cancellation,
            line -> read(line, events),
            (exitCode, standardError) ->
                exitCode == 0
                    ? null
                    : standardError.isEmpty()
                        ? "The agent command exited with code " + exitCode
                        : standardError);
      }
    };
  }

  private static void read(String line, Consumer<AgentEvent> events) {
    if (!line.startsWith("{")) {
      return;
    }
    try {
      if (!(OBJECT_MAPPER.readTree(line) instanceof ObjectNode event)) {
        return;
      }
      var schema = event.remove("schema");
      var version = event.remove("schemaVersion");
      event.remove("sequence");
      if ((schema != null && !schema.asText().equals(AgentSessions.EVENT_SCHEMA))
          || (version != null && !version.asText().equals("1"))) {
        return;
      }
      switch (OBJECT_MAPPER.treeToValue(event, AgentEvent.class)) {
        case AgentEvent.Text text -> events.accept(text);
        case AgentEvent.Operation operation -> events.accept(operation);
        case AgentEvent.OperationResult result -> events.accept(result);
        default -> {}
      }
    } catch (JsonProcessingException | IllegalArgumentException e) {
      // Not an event this adapter passes on.
    }
  }
}
