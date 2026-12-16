/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.scalar.db.analytics.labs.semantic.generator.Generators;
import com.scalar.db.analytics.labs.semantic.generator.ModelGenerator;
import com.scalar.db.analytics.labs.semantic.policy.LanguageModelPolicyEvaluation;
import com.scalar.db.analytics.labs.semantic.translation.Translator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Every caller of a language model gives an answer schema that every adapter enforcing one accepts.
 * The strictest, codex's, refuses a schema in which an object allows other properties or leaves one
 * of its properties optional, and then the call fails.
 */
class AnswerSchemasTest {
  @Test
  void everyAnswerSchemaRequiresEveryPropertyAndAllowsNoOther() {
    var schemas = new LinkedHashMap<String, JsonNode>();
    for (var generator : Generators.all()) {
      if (generator instanceof ModelGenerator asking) {
        schemas.put(asking.name(), asking.answerSchema());
      }
    }
    schemas.put("policy evaluation", LanguageModelPolicyEvaluation.ANSWER_SCHEMA);
    schemas.put("translation", Translator.ANSWER_SCHEMA);
    assertThat(schemas).hasSize(8);

    schemas.forEach(
        (caller, schema) -> {
          assertThat(schema.path("type").asText()).as(caller).isEqualTo("object");
          assertThat(violations(schema, caller)).as(caller).isEmpty();
        });
  }

  /** Where an object allows other properties or does not require all of its own. */
  private static List<String> violations(JsonNode schema, String where) {
    var found = new ArrayList<String>();
    if (!schema.isObject()) {
      return found;
    }
    if (schema.path("type").asText().equals("object")) {
      var properties = new HashSet<String>();
      schema.path("properties").fieldNames().forEachRemaining(properties::add);
      var required = new HashSet<String>();
      schema.path("required").forEach(name -> required.add(name.asText()));
      if (!schema.path("additionalProperties").isBoolean()
          || schema.path("additionalProperties").asBoolean()) {
        found.add(where + " allows other properties");
      }
      if (!required.equals(properties)) {
        found.add(where + " does not require all of " + properties);
      }
      for (Map.Entry<String, JsonNode> property : schema.path("properties").properties()) {
        found.addAll(violations(property.getValue(), where + "." + property.getKey()));
      }
    }
    found.addAll(violations(schema.path("items"), where + "[]"));
    for (var option : schema.path("anyOf")) {
      found.addAll(violations(option, where + "|"));
    }
    return found;
  }
}
