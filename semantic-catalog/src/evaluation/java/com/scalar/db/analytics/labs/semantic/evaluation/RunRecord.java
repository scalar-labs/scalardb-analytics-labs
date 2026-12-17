/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

/**
 * What one run of a case gave: the outcome of every check, and a trace of what happened, which the
 * report shows as recorded.
 *
 * @param trace what happened in the run, as the case records it: the model calls, the build tasks,
 *     and the Facts proposed; an empty object when the case records nothing
 */
public record RunRecord(Map<String, Outcome> outcomes, JsonNode trace) {
  public RunRecord {
    outcomes = Map.copyOf(outcomes);
  }
}
