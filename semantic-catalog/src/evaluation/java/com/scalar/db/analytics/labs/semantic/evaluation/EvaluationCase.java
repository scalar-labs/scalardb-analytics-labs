/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import java.util.List;

/** Fixed input for the model and the checks, assertions or questions, made on what comes back. */
public interface EvaluationCase {
  /** Identifies the case within its evaluation, the same from one report to the next. */
  String name();

  /** What the case evaluates and what it gives the model. */
  CaseDescription description();

  /** The checks, in report order. */
  List<CheckSpec> checks();

  /**
   * Runs the case once. Runs are independent: nothing carries over from one to the next.
   *
   * @return the outcome of every check, by name, and what happened
   * @throws com.scalar.db.analytics.labs.semantic.llm.LanguageModelException when the model gives
   *     no usable answer, which leaves every check of this run without one
   */
  RunRecord run(Models models);
}
