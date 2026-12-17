/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.semantic.generator.Generators;
import com.scalar.db.analytics.labs.semantic.generator.ModelGenerator;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Sends the evaluated Generators' calls to the model under evaluation, answers the Generators whose
 * output a case takes as given by a script, and answers every other model-backed Generator with no
 * targets, so that a case measures only the Generators it evaluates. A call is told apart by its
 * instructions, as {@link ScriptedModel} tells it apart.
 */
final class RoutedModel implements LanguageModel {
  private static final String NO_TARGETS = "{\"targets\": []}";

  /** How much of an answer a failure reason quotes. */
  private static final int QUOTED = 600;

  private final LanguageModel evaluated;
  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private final Map<String, String> routed = new HashMap<>();
  private final Map<String, Function<JsonNode, String>> scripted = new HashMap<>();
  private final Map<String, String> scriptedNames = new HashMap<>();
  private final ArrayNode calls = JsonNodeFactory.instance.arrayNode();
  private final Map<String, String> lastAnswers = new ConcurrentHashMap<>();
  private final Set<String> others = new HashSet<>();

  RoutedModel(LanguageModel evaluated, Set<String> generators) {
    this(evaluated, generators, Map.of());
  }

  /**
   * @param generators the Generators whose calls reach the evaluated model
   * @param scripts the answers, by Generator, to the calls of the Generators whose output the case
   *     takes as given, each a script over the call's input
   */
  RoutedModel(
      LanguageModel evaluated,
      Set<String> generators,
      Map<String, Function<JsonNode, String>> scripts) {
    this.evaluated = evaluated;
    var scriptsByInstructions = new HashMap<String, Function<JsonNode, String>>();
    for (var generator : Generators.all()) {
      if (generator instanceof ModelGenerator asking) {
        if (generators.contains(asking.name())) {
          routed.put(asking.instructions(), asking.name());
        } else if (scripts.containsKey(asking.name())) {
          scriptsByInstructions.put(asking.instructions(), scripts.get(asking.name()));
          scriptedNames.put(asking.instructions(), asking.name());
        } else {
          others.add(asking.instructions());
        }
      }
    }
    if (routed.size() != generators.size()) {
      throw new IllegalArgumentException("Not every one of " + generators + " asks a model");
    }
    if (scriptsByInstructions.size() != scripts.size()) {
      throw new IllegalArgumentException(
          "Not every one of " + scripts.keySet() + " asks a model, or one is also evaluated");
    }
    scripted.putAll(scriptsByInstructions);
  }

  /**
   * The start of the last answer that was not blank the evaluated model gave a Generator, so that a
   * failure caused by an answer can be read in the report; empty when the model never gave one.
   */
  Optional<String> lastAnswer(String generator) {
    return Optional.ofNullable(lastAnswers.get(generator))
        .map(answer -> answer.length() <= QUOTED ? answer : answer.substring(0, QUOTED) + "...");
  }

  /**
   * Every call to the evaluated model and to a script, in the order they were made, with the
   * Generator, the whole request (instructions, input, and answer schema), and the answer or the
   * error.
   */
  ArrayNode calls() {
    synchronized (calls) {
      return calls.deepCopy();
    }
  }

  private ObjectNode record(
      String generator, String route, String instructions, String input, JsonNode answerSchema) {
    synchronized (calls) {
      var call =
          calls
              .addObject()
              .put("generator", generator)
              .put("route", route)
              .put("instructions", instructions)
              .put("input", input);
      call.set("answerSchema", answerSchema);
      return call;
    }
  }

  @Override
  public JsonNode identity() {
    return evaluated.identity();
  }

  @Override
  public String complete(String instructions, String input, JsonNode answerSchema) {
    var generator = routed.get(instructions);
    if (generator != null) {
      var call = record(generator, "evaluated", instructions, input, answerSchema);
      String answer;
      try {
        answer = evaluated.complete(instructions, input, answerSchema);
      } catch (RuntimeException e) {
        synchronized (calls) {
          call.put("error", String.valueOf(e.getMessage()));
        }
        throw e;
      }
      synchronized (calls) {
        call.put("answer", answer);
      }
      // A blank answer is no answer: it neither shows what broke nor that the model was reached.
      if (!answer.isBlank()) {
        lastAnswers.put(generator, answer);
      }
      return answer;
    }
    var script = scripted.get(instructions);
    if (script != null) {
      String answer;
      try {
        answer = script.apply(MAPPER.readTree(input));
      } catch (JsonProcessingException e) {
        throw new IllegalStateException("A Generator's input is not JSON", e);
      }
      var call =
          record(
              Objects.requireNonNull(scriptedNames.get(instructions)),
              "scripted",
              instructions,
              input,
              answerSchema);
      synchronized (calls) {
        call.put("answer", answer);
      }
      return answer;
    }
    if (others.contains(instructions)) {
      return NO_TARGETS;
    }
    throw new IllegalStateException("A caller other than a model-backed Generator asked the model");
  }
}
