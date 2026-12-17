/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.agent;

import org.jspecify.annotations.Nullable;

/**
 * Stops one turn, whenever the stop arrives: before the turn's process starts, while it starts, or
 * while it runs. Each turn has its own, so a stop never carries over to the next turn.
 */
public final class TurnCancellation {
  private boolean cancelled;
  private @Nullable Process process;

  /** Stops the turn's process and everything it started, now or as soon as it starts. */
  public void cancel() {
    Process running;
    synchronized (this) {
      cancelled = true;
      running = process;
    }
    if (running != null) {
      destroy(running);
    }
  }

  /** Whether the turn was stopped. */
  synchronized boolean cancelled() {
    return cancelled;
  }

  /**
   * Records the turn's process. Returns false, after stopping the process, when the turn was
   * stopped before the process started.
   */
  boolean attach(Process started) {
    synchronized (this) {
      if (!cancelled) {
        process = started;
        return true;
      }
    }
    destroy(started);
    return false;
  }

  /** Forgets the turn's process once it has exited. */
  synchronized void detach() {
    process = null;
  }

  private static void destroy(Process process) {
    process.descendants().forEach(ProcessHandle::destroy);
    process.destroy();
  }
}
