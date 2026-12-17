/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Claude Code adapter, against a stand-in {@code claude} program that prints what Claude Code's
 * {@code stream-json} output holds for one turn and records how it was run.
 */
class ClaudeCodeAgentTest {
  /** One turn: a text, a Bash call to the CLI and its result, and a successful end. */
  private static final String CLAUDE =
      """
      #!/bin/sh
      { echo INVOCATION; printf '%s\\n' "$@"; } >> "$(dirname "$0")/arguments"
      cat > "$(dirname "$0")/message"
      echo '{"type":"system","subtype":"init","session_id":"host-session-1"}'
      echo 'a warning that is not JSON'
      echo '{"type":"assistant","session_id":"host-session-1","message":{"content":[{"type":"text","text":"Looking."},{"type":"tool_use","id":"t1","name":"Bash","input":{"command":"scalardb-analytics semantic read"}}]}}'
      echo '{"type":"user","session_id":"host-session-1","message":{"content":[{"type":"tool_result","tool_use_id":"t1","content":[{"type":"text","text":"{\\"schema\\":\\"scalardb-analytics/semantic-read\\"}"}],"is_error":false}]}}'
      echo '{"type":"result","subtype":"success","is_error":false,"session_id":"host-session-1","result":"Looking."}'
      """;

  @TempDir Path directory;

  @Test
  void aTurnBecomesProductEventsAndTheNextTurnResumesTheHostSession() throws Exception {
    var claude = executable("claude", CLAUDE);
    var plugin = directory.resolve("plugin");
    Files.createDirectories(plugin.resolve("bin"));
    var conversation =
        AgentAdapter.open(new AgentSettings.ClaudeCode(claude.toString(), "claude-test-1", plugin))
            .start(directory);

    var events = new ArrayList<AgentEvent>();
    var end = conversation.send("What is in the catalog?", events::add, new TurnCancellation());

    assertThat(end.outcome()).isEqualTo(AgentEvent.Outcome.COMPLETED);
    assertThat(events)
        .containsExactly(
            new AgentEvent.Text("Looking."),
            new AgentEvent.Operation("t1", "Bash", "scalardb-analytics semantic read"),
            new AgentEvent.OperationResult(
                "t1", "{\"schema\":\"scalardb-analytics/semantic-read\"}", false));
    assertThat(Files.readString(directory.resolve("message"))).isEqualTo("What is in the catalog?");
    var first = invocations().getFirst();
    assertThat(first)
        .startsWith("-p\n--output-format\nstream-json\n--verbose\n--model\nclaude-test-1\n")
        .contains("--plugin-dir\n" + plugin + "\n")
        .contains("--tools\nBash,Skill\n--setting-sources\n\n--strict-mcp-config\n")
        .contains("Bash(" + plugin.resolve("bin/scalardb-analytics") + ":*)")
        .doesNotContain("--resume");

    conversation.send("And then?", ignored -> {}, new TurnCancellation());
    assertThat(invocations().get(1)).endsWith("--resume\nhost-session-1\n");
  }

  @Test
  void aTurnThatClaudeCodeEndsWithAnErrorFailsWithItsReason() throws Exception {
    var claude =
        executable(
            "claude",
            """
            #!/bin/sh
            cat > /dev/null
            echo '{"type":"result","subtype":"error_max_turns","is_error":true,"session_id":"s"}'
            """);
    var conversation =
        AgentAdapter.open(new AgentSettings.ClaudeCode(claude.toString(), null, directory))
            .start(directory);

    var end = conversation.send("hi", ignored -> {}, new TurnCancellation());

    assertThat(end.outcome()).isEqualTo(AgentEvent.Outcome.FAILED);
    assertThat(end.message()).contains("error_max_turns");
  }

  @Test
  void aMissingProgramFailsTheTurn() {
    var conversation =
        AgentAdapter.open(
                new AgentSettings.ClaudeCode(
                    directory.resolve("no-such-claude").toString(), null, directory))
            .start(directory);

    var end = conversation.send("hi", ignored -> {}, new TurnCancellation());

    assertThat(end.outcome()).isEqualTo(AgentEvent.Outcome.FAILED);
    assertThat(end.message()).startsWith("The agent could not be started");
  }

  @Test
  void cancellingStopsTheRunningTurn() throws Exception {
    var claude =
        executable(
            "claude",
            """
            #!/bin/sh
            cat > /dev/null
            echo '{"type":"system","subtype":"init","session_id":"s"}'
            sleep 60
            """);
    var conversation =
        AgentAdapter.open(new AgentSettings.ClaudeCode(claude.toString(), null, directory))
            .start(directory);
    var cancellation = new TurnCancellation();
    var ends = new ArrayList<AgentEvent.TurnEnd>();
    var turn =
        Thread.ofVirtual()
            .start(() -> ends.add(conversation.send("hi", ignored -> {}, cancellation)));
    Thread.sleep(500);

    cancellation.cancel();
    turn.join(10_000);

    assertThat(ends)
        .extracting(AgentEvent.TurnEnd::outcome)
        .containsExactly(AgentEvent.Outcome.CANCELLED);
  }

  @Test
  void aTurnStoppedBeforeItsAgentStartsNeverRunsTheAgent() throws Exception {
    var claude = executable("claude", CLAUDE);
    var conversation =
        AgentAdapter.open(new AgentSettings.ClaudeCode(claude.toString(), null, directory))
            .start(directory);
    var cancellation = new TurnCancellation();
    cancellation.cancel();

    var end = conversation.send("hi", ignored -> {}, cancellation);

    assertThat(end.outcome()).isEqualTo(AgentEvent.Outcome.CANCELLED);
    assertThat(directory.resolve("arguments")).doesNotExist();
  }

  /** The arguments of each run of the stand-in, one per line. */
  private List<String> invocations() throws Exception {
    var recorded = Files.readString(directory.resolve("arguments"));
    return List.of(recorded.substring("INVOCATION\n".length()).split("INVOCATION\n"));
  }

  private Path executable(String name, String script) throws Exception {
    var path = directory.resolve(name);
    Files.writeString(path, script);
    Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
    return path;
  }
}
