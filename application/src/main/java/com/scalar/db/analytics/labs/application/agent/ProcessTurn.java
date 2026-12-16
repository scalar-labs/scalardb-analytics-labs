/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/**
 * Runs one agent turn as a subprocess: writes the message to its standard input, passes each line
 * of its standard output to a reader, and reports how the turn ended. Only one turn runs at a time
 * per conversation, which the conversation ensures.
 */
final class ProcessTurn {
  private static final int ERROR_TAIL = 4096;

  private final AtomicBoolean cancelled = new AtomicBoolean();
  private volatile @Nullable Process process;

  /** Stops the running process and everything it started. */
  void cancel() {
    cancelled.set(true);
    var running = process;
    if (running != null) {
      running.descendants().forEach(ProcessHandle::destroy);
      running.destroy();
    }
  }

  /**
   * Runs the command and blocks until it exits.
   *
   * @param lines reads each output line; a line it cannot use it ignores
   * @param completed decides, from the exit code, whether a turn that was not cancelled completed;
   *     returns the failure message, or null when it completed
   */
  AgentEvent.TurnEnd run(
      List<String> command,
      Path directory,
      Map<String, String> environment,
      String message,
      Consumer<String> lines,
      ExitInterpretation completed) {
    cancelled.set(false);
    var builder = new ProcessBuilder(command).directory(directory.toFile());
    builder.environment().putAll(environment);
    Process started;
    try {
      started = builder.start();
    } catch (IOException e) {
      return new AgentEvent.TurnEnd(
          AgentEvent.Outcome.FAILED, "The agent could not be started: " + e.getMessage());
    }
    process = started;
    var errors = new StringBuilder();
    var errorReader = Thread.ofVirtual().start(() -> keepTail(started.getErrorStream(), errors));
    try {
      try (var input = started.getOutputStream()) {
        input.write(message.getBytes(StandardCharsets.UTF_8));
      } catch (IOException e) {
        // The process exited before reading the message; its exit code says why.
      }
      try (var reader =
          new BufferedReader(
              new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = reader.readLine()) != null) {
          lines.accept(line);
        }
      } catch (IOException e) {
        if (!cancelled.get()) {
          throw new UncheckedIOException(e);
        }
      }
      var exitCode = started.waitFor();
      errorReader.join();
      if (cancelled.get()) {
        return new AgentEvent.TurnEnd(AgentEvent.Outcome.CANCELLED, null);
      }
      String error;
      synchronized (errors) {
        error = errors.toString().strip();
      }
      var failure = completed.failure(exitCode, error);
      return failure == null
          ? new AgentEvent.TurnEnd(AgentEvent.Outcome.COMPLETED, null)
          : new AgentEvent.TurnEnd(AgentEvent.Outcome.FAILED, failure);
    } catch (InterruptedException e) {
      cancel();
      Thread.currentThread().interrupt();
      return new AgentEvent.TurnEnd(AgentEvent.Outcome.CANCELLED, null);
    } finally {
      process = null;
    }
  }

  /** Decides how a finished, uncancelled turn ended. */
  @FunctionalInterface
  interface ExitInterpretation {
    /** The failure message, or null when the turn completed. */
    @Nullable String failure(int exitCode, String standardError);
  }

  private static void keepTail(InputStream stream, StringBuilder tail) {
    try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
      var buffer = new char[1024];
      int read;
      while ((read = reader.read(buffer)) != -1) {
        synchronized (tail) {
          tail.append(buffer, 0, read);
          if (tail.length() > ERROR_TAIL) {
            tail.delete(0, tail.length() - ERROR_TAIL);
          }
        }
      }
    } catch (IOException ignored) {
      // The process ended; what was read is enough to explain a failure.
    }
  }
}
