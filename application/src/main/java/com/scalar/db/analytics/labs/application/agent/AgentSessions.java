/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.application.ApplicationFailure;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;

/**
 * The agent sessions of one local workspace process. Each session keeps every event it produced,
 * numbered from 1, so a screen that reconnects reads on from the last event it saw. Sessions live
 * only as long as the process.
 */
public final class AgentSessions {
  /** The schema of an event as the Web UI reads it. */
  public static final String EVENT_SCHEMA = "scalardb-analytics/agent-event";

  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  private final AgentAdapter adapter;
  private final Path workspace;
  private final Map<String, Session> sessions = new ConcurrentHashMap<>();

  public AgentSessions(AgentAdapter adapter, Path workspace) {
    this.adapter = adapter;
    this.workspace = workspace;
  }

  /** The agent that answers, as its adapter describes it. */
  public Map<String, Object> identity() {
    return adapter.identity();
  }

  /** Starts a session and returns its identifier. */
  public String create() {
    var id = UUID.randomUUID().toString();
    sessions.put(id, new Session(adapter.start(workspace)));
    return id;
  }

  /**
   * Starts a turn with the person's message and returns at once; the turn's events follow.
   *
   * @throws ApplicationFailure {@code NOT_FOUND} for an unknown session, {@code
   *     AGENT_TURN_IN_PROGRESS} while another turn of the session runs
   */
  public void send(String session, String message) {
    if (message.isBlank()) {
      throw new ApplicationFailure("INVALID_REQUEST", "The message is empty.");
    }
    session(session).send(message);
  }

  /** Stops the session's running turn, if any. */
  public void cancel(String session) {
    session(session).cancel();
  }

  /**
   * Waits up to the timeout for events after {@code after} and returns them as JSON objects, each
   * with the schema and its sequence number; none when the timeout passes first.
   */
  public List<JsonNode> events(String session, long after, long timeoutMillis)
      throws InterruptedException {
    return session(session).events(after, timeoutMillis);
  }

  /** Whether a turn of the session is running. */
  public boolean running(String session) {
    return session(session).running;
  }

  /** Stops every running turn, when the process stops. */
  public void close() {
    sessions.values().forEach(Session::cancel);
  }

  private Session session(String id) {
    return Optional.ofNullable(sessions.get(id))
        .orElseThrow(() -> new ApplicationFailure("NOT_FOUND", "No agent session " + id + "."));
  }

  /** The review presentations a CLI output registered, as the CLI's envelopes say. */
  static List<Long> presentations(String output) {
    var found = new ArrayList<Long>();
    for (var line : output.split("\n")) {
      var trimmed = line.strip();
      if (!trimmed.startsWith("{") || !trimmed.contains("review-presentation")) {
        continue;
      }
      try {
        var envelope = OBJECT_MAPPER.readTree(trimmed);
        if (envelope.path("schema").asText().equals("scalardb-analytics/review-presentation")
            && envelope.path("presentation").canConvertToLong()) {
          found.add(envelope.path("presentation").longValue());
        }
      } catch (JsonProcessingException ignored) {
        // Not an envelope.
      }
    }
    return found;
  }

  private static final class Session {
    private final AgentAdapter.Conversation conversation;
    private final List<JsonNode> log = new ArrayList<>();
    private volatile boolean running;
    // The running turn's, from when the turn is accepted until its end is recorded.
    private @Nullable TurnCancellation cancellation;

    Session(AgentAdapter.Conversation conversation) {
      this.conversation = conversation;
    }

    synchronized void send(String message) {
      if (running) {
        throw new ApplicationFailure(
            "AGENT_TURN_IN_PROGRESS", "The agent is still answering the previous message.");
      }
      running = true;
      var turn = new TurnCancellation();
      cancellation = turn;
      append(new AgentEvent.UserMessage(message));
      Thread.ofVirtual()
          .name("agent-turn")
          .start(
              () -> {
                AgentEvent.TurnEnd end;
                try {
                  end = conversation.send(message, this::received, turn);
                } catch (RuntimeException e) {
                  end =
                      new AgentEvent.TurnEnd(
                          AgentEvent.Outcome.FAILED,
                          Objects.requireNonNullElse(e.getMessage(), e.getClass().getName()));
                }
                synchronized (this) {
                  running = false;
                  cancellation = null;
                  append(end);
                }
              });
    }

    /** Stops the running turn, even one whose agent has not started yet. */
    void cancel() {
      TurnCancellation turn;
      synchronized (this) {
        turn = cancellation;
      }
      if (turn != null) {
        turn.cancel();
      }
    }

    private void received(AgentEvent event) {
      synchronized (this) {
        append(event);
        if (event instanceof AgentEvent.OperationResult result) {
          presentations(result.output())
              .forEach(number -> append(new AgentEvent.Presentation(number)));
        }
      }
    }

    private void append(AgentEvent event) {
      var node = OBJECT_MAPPER.createObjectNode();
      node.put("schema", EVENT_SCHEMA);
      node.put("schemaVersion", "1");
      node.put("sequence", log.size() + 1);
      node.setAll((ObjectNode) OBJECT_MAPPER.valueToTree(event));
      log.add(node);
      notifyAll();
    }

    synchronized List<JsonNode> events(long after, long timeoutMillis) throws InterruptedException {
      var deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
      while (log.size() <= after) {
        var remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (remaining <= 0) {
          return List.of();
        }
        wait(remaining);
      }
      return List.copyOf(log.subList((int) Math.max(0, after), log.size()));
    }
  }
}
