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
import com.scalar.db.analytics.labs.physical.DataSourceConnection;
import com.scalar.db.analytics.labs.physical.Secret;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * A source definition, as a source file holds it: the Connector that reads a data source and the
 * connection options to open it with, as a user gives them to {@code source register}.
 *
 * <pre>{@code
 * {
 *   "connector": "salesforce",
 *   "options": {
 *     "login_url": "https://login.salesforce.com",
 *     "client_secret": {"env": "SALESFORCE_CLIENT_SECRET"},
 *     "refresh_token": {"stdin": true}
 *   }
 * }
 * }</pre>
 *
 * <p>An option the Connector marks as secret never takes its value in the source file: it names an
 * environment variable, or standard input when the source file itself is not read from there. Other
 * options take a JSON string, integer, or boolean, as the option's value type requires.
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
   * Checks the options against what the Connector's static information states and resolves the
   * secret ones.
   *
   * @param description the static information of {@link #connector()}
   * @param environment where an {@code env} reference reads its variable
   * @param standardInput reads standard input for a {@code stdin} reference, or {@code null} when
   *     standard input is not available because the source file was read from it
   */
  public DataSourceConnection connection(
      ConnectorDescription description,
      Map<String, String> environment,
      @Nullable Supplier<String> standardInput) {
    var resolved = new LinkedHashMap<String, DataSourceConnection.OptionValue>();
    var readStandardInput = false;
    for (var entry : options.entrySet()) {
      var key = entry.getKey();
      var value = entry.getValue();
      var option =
          description
              .option(key)
              .orElseThrow(
                  () ->
                      invalid("The connector " + connector + " has no option named " + key + "."));
      if (option.secret()) {
        if (!(value instanceof ObjectNode reference) || reference.size() != 1) {
          throw invalid(
              "The option "
                  + key
                  + " holds a secret, so it takes {\"env\": NAME} or {\"stdin\": true}, not a"
                  + " value.");
        }
        final String secret;
        if (reference.path("env").isTextual()) {
          secret = environment.get(reference.path("env").asText());
          if (secret == null) {
            throw new ApplicationFailure(
                "MISSING_CREDENTIAL",
                "The environment variable for the option " + key + " is not set.");
          }
        } else if (reference.path("stdin").asBoolean(false)) {
          if (standardInput == null) {
            throw invalid(
                "The option "
                    + key
                    + " cannot be read from standard input, which supplies the source file.");
          }
          if (readStandardInput) {
            throw invalid("Only one option can be read from standard input.");
          }
          readStandardInput = true;
          secret = standardInput.get();
        } else {
          throw invalid(
              "The option " + key + " takes {\"env\": NAME} or {\"stdin\": true} for its secret.");
        }
        if (secret.isEmpty()) {
          throw invalid("The secret of the option " + key + " must not be empty.");
        }
        resolved.put(key, new DataSourceConnection.OptionValue.Hidden(Secret.of(secret)));
      } else {
        resolved.put(key, new DataSourceConnection.OptionValue.Plain(text(key, option, value)));
      }
    }
    for (var option : description.options().values()) {
      if (option.required() && !resolved.containsKey(option.key())) {
        throw invalid("The connector " + connector + " requires the option " + option.key() + ".");
      }
    }
    return new DataSourceConnection(connector, resolved);
  }

  /** The text the Connector parses for a value that is not secret. */
  private static String text(String key, ConnectorDescription.Option option, JsonNode value) {
    return switch (option.valueType()) {
      case STRING -> {
        if (!value.isTextual()) {
          throw invalid("The option " + key + " takes a string.");
        }
        yield value.asText();
      }
      case INTEGER -> {
        if (!value.canConvertToExactIntegral() || !value.canConvertToLong()) {
          throw invalid("The option " + key + " takes an integer.");
        }
        yield Long.toString(value.asLong());
      }
      case BOOLEAN -> {
        if (!value.isBoolean()) {
          throw invalid("The option " + key + " takes true or false.");
        }
        yield Boolean.toString(value.asBoolean());
      }
    };
  }

  private static ApplicationFailure invalid(String message) {
    return new ApplicationFailure("INVALID_REQUEST", message);
  }
}
