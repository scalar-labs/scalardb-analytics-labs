/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scalar.db.analytics.labs.application.ApplicationFailure;
import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The watching build the Web UI starts and stops: {@code semantic build --watch} run in process,
 * with the latest lines it printed kept for the screen. Only one runs in the process; another
 * process already running the workspace's build tasks makes it end at once with {@code
 * BUILD_RUN_IN_PROGRESS}, which the kept lines show.
 */
final class BuildWatch {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
  private static final int KEPT_LINES = 200;
  private static final long STOP_RETRY_MILLIS = 50;

  private final InProcessCli.Factory cli;
  private final ArrayDeque<JsonNode> lines = new ArrayDeque<>();
  private long sequence;
  private @Nullable InProcessCli running;
  private @Nullable Integer exitCode;
  private boolean stopRequested;

  BuildWatch(InProcessCli.Factory cli) {
    this.cli = cli;
  }

  /** Starts the watching build. */
  synchronized void start() {
    if (running != null) {
      throw new ApplicationFailure(
          "BUILD_RUN_IN_PROGRESS", "The Web UI's watching build is already running.");
    }
    var output = new PrintStream(new LineOutput(this::received), true, StandardCharsets.UTF_8);
    var invocation =
        cli.open(
            new ByteArrayInputStream(new byte[0]),
            output,
            new PrintStream(OutputStream.nullOutputStream()));
    running = invocation;
    exitCode = null;
    stopRequested = false;
    Thread.ofVirtual()
        .name("web-ui-build")
        .start(
            () -> {
              int code;
              try {
                code = invocation.execute("semantic", "build", "--watch");
              } finally {
                invocation.close();
              }
              synchronized (this) {
                running = null;
                exitCode = code;
              }
            });
  }

  /**
   * Asks the watching build to stop after its current task. A build that has not begun watching yet
   * cannot take the stop, so it is delivered once the build can.
   */
  synchronized void stop() {
    var invocation = running;
    if (invocation == null || stopRequested) {
      return;
    }
    stopRequested = true;
    if (!invocation.cancel()) {
      Thread.ofVirtual().name("web-ui-build-stop").start(() -> deliverStop(invocation));
    }
  }

  private void deliverStop(InProcessCli invocation) {
    while (true) {
      synchronized (this) {
        if (running != invocation) {
          return;
        }
      }
      if (invocation.cancel()) {
        return;
      }
      try {
        Thread.sleep(STOP_RETRY_MILLIS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
  }

  /** Whether it runs, how it last ended, and the lines it printed after {@code after}. */
  synchronized Map<String, Object> status(long after) {
    var status = new LinkedHashMap<String, Object>();
    status.put("schema", "scalardb-analytics/web-build-status");
    status.put("schemaVersion", "1");
    status.put("running", running != null);
    status.put("exitCode", exitCode);
    status.put("sequence", sequence);
    status.put(
        "lines", lines.stream().filter(line -> line.path("sequence").asLong() > after).toList());
    return status;
  }

  private synchronized void received(String line) {
    JsonNode parsed;
    try {
      parsed = line.startsWith("{") ? OBJECT_MAPPER.readTree(line) : null;
    } catch (JsonProcessingException e) {
      parsed = null;
    }
    if (parsed == null) {
      return;
    }
    sequence++;
    var kept = OBJECT_MAPPER.createObjectNode();
    kept.put("sequence", sequence);
    kept.set("output", parsed);
    lines.addLast(kept);
    while (lines.size() > KEPT_LINES) {
      lines.removeFirst();
    }
  }
}
