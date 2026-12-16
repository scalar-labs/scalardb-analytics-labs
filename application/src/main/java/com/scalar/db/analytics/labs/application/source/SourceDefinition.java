/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.source;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.application.ApplicationFailure;
import com.scalar.db.analytics.labs.connector.ConnectorDescription;
import com.scalar.db.analytics.labs.physical.DataSourceRegistration;
import com.scalar.db.analytics.labs.physical.Secret;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * A source definition, as a source file holds it: the Connector that reads a data source and the
 * connection options to open it with, as a user gives them to {@code source register}.
 *
 * <pre>{@code
 * {
 *   "connector": "salesforce",
 *   "options": {
 *     "login_url": "https://login.salesforce.com",
 *     "client_secret": "...",
 *     "refresh_token": "..."
 *   }
 * }
 * }</pre>
 *
 * <p>Every option takes its value as written: a JSON string, integer, or boolean, as the option's
 * value type requires. The values of the options the Connector marks as secret are kept as {@link
 * Secret}s and never quoted in a message. The application resolves no references: a caller that
 * keeps a secret elsewhere, such as in an environment variable, builds the JSON with it and passes
 * it on standard input.
 *
 * @param connector the Connector name
 * @param options the options as written, by key
 */
public record SourceDefinition(String connector, Map<String, JsonNode> options) {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> MEMBERS = Set.of("connector", "options");

  public SourceDefinition {
    // Options are checked in the order they were written, so the first problem is the one reported.
    options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
  }

  /**
   * Parses a source file. Failure messages never quote the text, which may hold a secret value
   * written in the wrong place.
   */
  public static SourceDefinition parse(byte[] text) {
    final JsonNode root;
    try {
      root = JSON.readTree(text);
    } catch (IOException e) {
      throw invalid("The source file is not valid JSON.");
    }
    if (!(root instanceof ObjectNode object)) {
      throw invalid("The source file must be a JSON object.");
    }
    for (var member : object.properties()) {
      if (!MEMBERS.contains(member.getKey())) {
        throw invalid("The source file has an unknown member: " + member.getKey() + ".");
      }
    }
    var connector = object.path("connector");
    if (!connector.isTextual() || connector.asText().isBlank()) {
      throw invalid("The source file must name its connector.");
    }
    var options = new LinkedHashMap<String, JsonNode>();
    var given = object.path("options");
    if (!given.isMissingNode()) {
      if (!(given instanceof ObjectNode optionObject)) {
        throw invalid("The options of the source file must be a JSON object.");
      }
      optionObject.properties().forEach(entry -> options.put(entry.getKey(), entry.getValue()));
    }
    return new SourceDefinition(connector.asText(), options);
  }

  /**
   * Checks the options against what the Connector's static information states and gives each value
   * the form the Connector declares for it.
   *
   * @param description the static information of {@link #connector()}
   */
  public DataSourceRegistration registration(ConnectorDescription description) {
    var options = new LinkedHashMap<String, DataSourceRegistration.Option>();
    for (var entry : this.options.entrySet()) {
      var key = entry.getKey();
      var option =
          description
              .option(key)
              .orElseThrow(
                  () ->
                      invalid("The connector " + connector + " has no option named " + key + "."));
      var value = value(key, option, entry.getValue());
      if (!option.secret()) {
        options.put(key, new DataSourceRegistration.Option.Plain(value));
      } else if (value instanceof DataSourceRegistration.Value.StringValue(var text)) {
        options.put(key, new DataSourceRegistration.Option.Hidden(Secret.of(text)));
      } else {
        // Every Connector declares its secret options as text.
        throw invalid("The secret option " + key + " of the connector is not text.");
      }
    }
    for (var option : description.options().values()) {
      if (option.required() && !options.containsKey(option.key())) {
        throw invalid("The connector " + connector + " requires the option " + option.key() + ".");
      }
    }
    return new DataSourceRegistration(connector, options);
  }

  /**
   * A value in the form the Connector declares for its option. Messages name the option but never
   * the value, which may be secret.
   */
  private static DataSourceRegistration.Value value(
      String key, ConnectorDescription.Option option, JsonNode value) {
    return switch (option.valueType()) {
      case STRING -> {
        if (!value.isTextual()) {
          throw invalid("The option " + key + " takes a string.");
        }
        yield new DataSourceRegistration.Value.StringValue(value.asText());
      }
      case INTEGER -> {
        // Only an integer token: a fractional one is parsed as a double and could round to one.
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
          throw invalid("The option " + key + " takes an integer.");
        }
        yield new DataSourceRegistration.Value.IntegerValue(value.asLong());
      }
      case BOOLEAN -> {
        if (!value.isBoolean()) {
          throw invalid("The option " + key + " takes true or false.");
        }
        yield new DataSourceRegistration.Value.BooleanValue(value.asBoolean());
      }
    };
  }

  private static ApplicationFailure invalid(String message) {
    return new ApplicationFailure("INVALID_REQUEST", message);
  }
}
