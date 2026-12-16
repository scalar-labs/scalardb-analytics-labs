/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Builds the JSON Schema of a model's answer in the form every adapter that enforces one accepts
 * (see {@code docs/semantic-catalog/generators.md}, "Reaching a language model"): each object lists
 * all its properties as required and allows no others, and a value the model may leave out is
 * required but may be null. Readers treat a null as left out.
 */
public final class AnswerSchemas {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  private AnswerSchemas() {}

  /** One property of an object: its name and its schema. */
  public record Property(String name, JsonNode schema) {}

  public static Property property(String name, JsonNode schema) {
    return new Property(name, schema);
  }

  /** An object with exactly these properties, all required. */
  public static ObjectNode object(Property... properties) {
    return object(List.of(properties));
  }

  /** An object with exactly these properties, all required. */
  public static ObjectNode object(List<Property> properties) {
    var schema = JSON.objectNode().put("type", "object");
    var declared = schema.putObject("properties");
    var required = schema.putArray("required");
    for (var property : properties) {
      declared.set(property.name(), property.schema());
      required.add(property.name());
    }
    schema.put("additionalProperties", false);
    return schema;
  }

  public static ObjectNode string() {
    return JSON.objectNode().put("type", "string");
  }

  /** A text that is one of the choices. */
  public static ObjectNode choice(List<String> choices) {
    var schema = string();
    var values = schema.putArray("enum");
    choices.forEach(values::add);
    return schema;
  }

  public static ObjectNode array(JsonNode items) {
    var schema = JSON.objectNode().put("type", "array");
    schema.set("items", items);
    return schema;
  }

  /** A value of any of the schemas. */
  public static ObjectNode anyOf(List<? extends JsonNode> schemas) {
    var schema = JSON.objectNode();
    var options = schema.putArray("anyOf");
    schemas.forEach(options::add);
    return schema;
  }

  /** A value of the schema, or null where the model gives none. */
  public static ObjectNode nullable(JsonNode schema) {
    return anyOf(List.of(schema, JSON.objectNode().put("type", "null")));
  }

  /**
   * The schema named and hashed, for the version of whatever calls the model with it, so that a
   * change to the schema makes a new version as a change to the instructions does.
   */
  public static ObjectNode version(String name, String instructions, JsonNode answerSchema) {
    return JSON.objectNode()
        .put("name", name)
        .put("sha256", sha256(instructions))
        .put("answerSchemaSha256", sha256(answerSchema.toString()));
  }

  private static String sha256(String text) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable", e);
    }
  }
}
