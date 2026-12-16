/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The command adapter, against shell commands that write agent events. */
class CommandAgentTest {
  @TempDir Path directory;

  @Test
  void eventsWrittenAsTheWebUisEnvelopesReachTheConversation() {
    var command =
        """
        cat > /dev/null
        echo '{"schema":"scalardb-analytics/agent-event","schemaVersion":"1","sequence":7,"type":"text","text":"Enveloped."}'
        echo '{"type":"operation","id":"o1","tool":"shell","command":"scalardb-analytics semantic read"}'
        echo '{"schema":"scalardb-analytics/agent-event","schemaVersion":"2","type":"text","text":"A later version."}'
        echo '{"schema":"scalardb-analytics/other","type":"text","text":"Another schema."}'
        """;
    var conversation = AgentAdapter.open(new AgentSettings.Command(command)).start(directory);

    var events = new ArrayList<AgentEvent>();
    var end = conversation.send("hi", events::add, new TurnCancellation());

    assertThat(end.outcome()).isEqualTo(AgentEvent.Outcome.COMPLETED);
    assertThat(events)
        .containsExactly(
            new AgentEvent.Text("Enveloped."),
            new AgentEvent.Operation("o1", "shell", "scalardb-analytics semantic read"));
  }
}
