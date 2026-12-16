/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.web;

import java.io.InputStream;
import java.io.PrintStream;

/** One invocation of the CLI command tree inside the serving process. */
public interface InProcessCli extends AutoCloseable {
  /** Runs one command and returns its exit code. */
  int execute(String... arguments);

  /** Delivers an interrupt, as {@code SIGINT} does to the standalone CLI. */
  boolean cancel();

  @Override
  void close();

  /** Opens an invocation with its own standard streams. */
  @FunctionalInterface
  interface Factory {
    InProcessCli open(InputStream standardInput, PrintStream standardOutput, PrintStream error);
  }
}
