/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

/** What one check gave in one run of its case. */
public sealed interface Outcome {
  /** The check held. */
  record Passed() implements Outcome {}

  /** The model answered, and the check did not hold. */
  record Failed(String reason) implements Outcome {}

  /**
   * There was nothing to check, because the model was not reached or its answer was unusable. It
   * counts against the pass rate, and is reported apart from a wrong answer.
   */
  record NoAnswer(String reason) implements Outcome {}
}
