/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import java.util.List;

/**
 * What a case evaluates and what it gives the model, so that a reader of its report knows what the
 * checks are about without reading the case's code.
 *
 * @param intent what the case evaluates and why
 * @param evaluated the Generators whose calls reach the evaluated model
 * @param premises the Generators whose output the case takes as given, and how
 * @param inputs what the case registers or gives the model, such as tables, data, and documents
 */
public record CaseDescription(
    String intent, List<String> evaluated, List<Premise> premises, List<Input> inputs) {
  public CaseDescription {
    evaluated = List.copyOf(evaluated);
    premises = List.copyOf(premises);
    inputs = List.copyOf(inputs);
  }

  /**
   * A Generator whose output the case takes as given.
   *
   * @param treatment how its output is given, such as scripted answers that are adopted
   */
  public record Premise(String generator, String treatment) {}

  /**
   * One input, shown as preformatted text.
   *
   * @param title what it is, such as a table's name or a document's name
   */
  public record Input(String title, String text) {}
}
