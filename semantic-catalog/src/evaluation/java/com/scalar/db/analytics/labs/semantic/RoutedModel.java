/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.scalar.db.analytics.labs.semantic.generator.Generators;
import com.scalar.db.analytics.labs.semantic.generator.ModelGenerator;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sends the evaluated Generators' calls to the model under evaluation and answers every other
 * model-backed Generator with no targets, so that a case measures only the Generators it evaluates.
 * A call is told apart by its instructions, as {@link ScriptedModel} tells it apart.
 */
final class RoutedModel implements LanguageModel {
  private static final String NO_TARGETS = "{\"targets\": []}";

  /** How much of an answer a failure reason quotes. */
  private static final int QUOTED = 600;

  private final LanguageModel evaluated;
  private final Map<String, String> routed = new HashMap<>();
  private final Map<String, String> lastAnswers = new ConcurrentHashMap<>();
  private final Set<String> others = new HashSet<>();

  RoutedModel(LanguageModel evaluated, Set<String> generators) {
    this.evaluated = evaluated;
    for (var generator : Generators.all()) {
      if (generator instanceof ModelGenerator asking) {
        if (generators.contains(asking.name())) {
          routed.put(asking.instructions(), asking.name());
        } else {
          others.add(asking.instructions());
        }
      }
    }
    if (routed.size() != generators.size()) {
      throw new IllegalArgumentException("Not every one of " + generators + " asks a model");
    }
  }

  /**
   * The start of the last answer that was not blank the evaluated model gave a Generator, so that a
   * failure caused by an answer can be read in the report; empty when the model never gave one.
   */
  Optional<String> lastAnswer(String generator) {
    return Optional.ofNullable(lastAnswers.get(generator))
        .map(answer -> answer.length() <= QUOTED ? answer : answer.substring(0, QUOTED) + "...");
  }

  @Override
  public JsonNode identity() {
    return evaluated.identity();
  }

  @Override
  public String complete(String instructions, String input, JsonNode answerSchema) {
    var generator = routed.get(instructions);
    if (generator != null) {
      var answer = evaluated.complete(instructions, input, answerSchema);
      // A blank answer is no answer: it neither shows what broke nor that the model was reached.
      if (!answer.isBlank()) {
        lastAnswers.put(generator, answer);
      }
      return answer;
    }
    if (others.contains(instructions)) {
      return NO_TARGETS;
    }
    throw new IllegalStateException("A caller other than a model-backed Generator asked the model");
  }
}
