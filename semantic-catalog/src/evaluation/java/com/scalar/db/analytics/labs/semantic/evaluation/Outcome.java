/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

/** What one check gave in one run of its case. */
public sealed interface Outcome {
  /**
   * The check held.
   *
   * @param observed what the check found
   */
  record Passed(String observed) implements Outcome {}

  /**
   * The model answered, and the check did not hold.
   *
   * @param reason what the check found instead of what it expected
   */
  record Failed(String reason) implements Outcome {}

  /**
   * There was nothing to check, because the model was not reached or its answer was unusable. It
   * counts against the pass rate, and is reported apart from a wrong answer.
   */
  record NoAnswer(String reason) implements Outcome {}

  /** What the check found, or why it found nothing. */
  default String observed() {
    return switch (this) {
      case Passed(var observed) -> observed;
      case Failed(var reason) -> reason;
      case NoAnswer(var reason) -> reason;
    };
  }
}
