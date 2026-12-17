/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scalar.db.analytics.labs.application.cli.WorkspaceOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Talks with Claude Code: each turn runs {@code claude -p} with {@code stream-json} output,
 * resuming the conversation's Claude Code session after the first turn, and translates that output
 * into agent events.
 */
final class ClaudeCodeAgent implements AgentAdapter {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  /**
   * What the agent is told about where it runs. The Agent Skill stays the whole guide to the CLI;
   * this only states what the Web UI changes about the session.
   */
  static final String SESSION_CONTEXT =
      """
      You are talking with a person through the ScalarDB Analytics Web UI. Follow the \
      scalardb-analytics-query-agent skill; load it before your first CLI call.

      - Run the CLI as `%1$s`. The workspace is already set through \
      SCALARDB_ANALYTICS_WORKSPACE, so omit --workspace.
      - The Web UI runs the watching build itself. Do not start `semantic build`; read the review \
      list and build tasks instead.
      - When the semantics owner should judge Facts, register the presentation with `semantic \
      present` as the skill says and show the material. The person can answer in this \
      conversation or on the Web UI's review screen, where they answer as themselves. Never \
      answer for them.
      - Write in the person's language.
      """;

  private final AgentSettings.ClaudeCode settings;

  ClaudeCodeAgent(AgentSettings.ClaudeCode settings) {
    this.settings = settings;
  }

  @Override
  public Map<String, Object> identity() {
    var identity = new LinkedHashMap<String, Object>();
    identity.put("adapter", "claude");
    if (settings.model() != null) {
      identity.put("model", settings.model());
    }
    return identity;
  }

  @Override
  public Conversation start(Path workspace) {
    return new ClaudeConversation(workspace);
  }

  private Path cli() {
    return settings.plugin().resolve("bin").resolve("scalardb-analytics");
  }

  private final class ClaudeConversation implements Conversation {
    private final Path workspace;
    private volatile @Nullable String hostSession;

    ClaudeConversation(Path workspace) {
      this.workspace = workspace;
    }

    @Override
    public synchronized AgentEvent.TurnEnd send(
        String message, Consumer<AgentEvent> events, TurnCancellation cancellation) {
      var result = new String[1];
      var end =
          ProcessTurn.run(
              command(),
              workspace,
              Map.of(WorkspaceOption.ENVIRONMENT_VARIABLE, workspace.toString()),
              message,
              cancellation,
              line -> {
                var translated = translate(line, events);
                if (translated.session() != null) {
                  hostSession = translated.session();
                }
                if (translated.failure() != null) {
                  result[0] = translated.failure();
                }
              },
              (exitCode, standardError) -> {
                if (result[0] != null) {
                  return result[0];
                }
                if (exitCode != 0) {
                  return standardError.isEmpty()
                      ? "Claude Code exited with code " + exitCode
                      : standardError;
                }
                return null;
              });
      return end;
    }

    private List<String> command() {
      var cli = cli().toString();
      var command = new ArrayList<String>();
      command.add(settings.executable());
      command.add("-p");
      command.add("--output-format");
      command.add("stream-json");
      command.add("--verbose");
      if (settings.model() != null) {
        command.add("--model");
        command.add(settings.model());
      }
      command.add("--plugin-dir");
      command.add(settings.plugin().toString());
      // --allowedTools only pre-approves calls; the tools that exist at all are limited here, and
      // no settings file or MCP configuration may add tools or approvals back.
      command.add("--tools");
      command.add("Bash,Skill");
      command.add("--setting-sources");
      command.add("");
      command.add("--strict-mcp-config");
      command.add("--allowedTools");
      command.add("Bash(" + cli + ":*),Bash(" + cli + " *),Skill");
      command.add("--append-system-prompt");
      command.add(SESSION_CONTEXT.formatted(cli));
      var session = hostSession;
      if (session != null) {
        command.add("--resume");
        command.add(session);
      }
      return command;
    }
  }

  /** What one output line said about the host session and the turn's failure. */
  record Translated(@Nullable String session, @Nullable String failure) {
    static final Translated NOTHING = new Translated(null, null);
  }

  /**
   * Translates one line of {@code claude -p --output-format stream-json --verbose} into agent
   * events. A line that is not one of its JSON messages, such as a warning, says nothing.
   */
  static Translated translate(String line, Consumer<AgentEvent> events) {
    JsonNode message;
    try {
      message = OBJECT_MAPPER.readTree(line);
    } catch (JsonProcessingException e) {
      return Translated.NOTHING;
    }
    if (message == null || !message.isObject()) {
      return Translated.NOTHING;
    }
    var session = textOrNull(message.get("session_id"));
    switch (message.path("type").asText()) {
      case "assistant" -> {
        for (var content : message.path("message").path("content")) {
          switch (content.path("type").asText()) {
            case "text" -> {
              var text = content.path("text").asText();
              if (!text.isBlank()) {
                events.accept(new AgentEvent.Text(text));
              }
            }
            case "tool_use" -> {
              var tool = content.path("name").asText();
              var input = content.path("input");
              var command =
                  tool.equals("Bash") && input.path("command").isTextual()
                      ? input.path("command").textValue()
                      : input.toString();
              events.accept(new AgentEvent.Operation(content.path("id").asText(), tool, command));
            }
            default -> {}
          }
        }
        return new Translated(session, null);
      }
      case "user" -> {
        for (var content : message.path("message").path("content")) {
          if (content.path("type").asText().equals("tool_result")) {
            events.accept(
                new AgentEvent.OperationResult(
                    content.path("tool_use_id").asText(),
                    resultText(content.path("content")),
                    content.path("is_error").asBoolean(false)));
          }
        }
        return new Translated(session, null);
      }
      case "result" -> {
        var failed =
            message.path("is_error").asBoolean(false)
                || !message.path("subtype").asText().equals("success");
        return new Translated(
            session,
            failed
                ? "Claude Code ended the turn with "
                    + message.path("subtype").asText("an error")
                    + resultSuffix(message.get("result"))
                : null);
      }
      default -> {
        return new Translated(session, null);
      }
    }
  }

  private static String resultSuffix(@Nullable JsonNode result) {
    return result != null && result.isTextual() && !result.textValue().isBlank()
        ? ": " + result.textValue()
        : "";
  }

  private static String resultText(JsonNode content) {
    if (content.isTextual()) {
      return content.textValue();
    }
    var text = new StringBuilder();
    for (var part : content) {
      if (part.path("type").asText().equals("text")) {
        if (!text.isEmpty()) {
          text.append('\n');
        }
        text.append(part.path("text").asText());
      }
    }
    return text.toString();
  }

  private static @Nullable String textOrNull(@Nullable JsonNode node) {
    return node != null && node.isTextual() ? node.textValue() : null;
  }
}
