/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.physical;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A registered data source: the Connector that reads it and the connection options that Connector
 * accepts, checked against its static information.
 *
 * <p>Each option value has the form the Connector declares for it: text, an integer, or a boolean.
 * The connector API takes every value as text, so values become text only where they are handed to
 * it ({@link #connectorOptions()}). A value the Connector marks as secret is kept as a {@link
 * Secret}, so printing a registration never shows it.
 *
 * @param connector the Connector name, as the connector API opens a data source with
 * @param options the connection options by key, in the order they were given
 */
public record DataSourceRegistration(String connector, Map<String, Option> options) {
  public DataSourceRegistration {
    if (connector.isBlank()) {
      throw new IllegalArgumentException("connector must not be blank");
    }
    options.forEach(
        (key, option) -> {
          if (key.isBlank()) {
            throw new IllegalArgumentException("An option key must not be blank");
          }
          Objects.requireNonNull(option, "option");
        });
    options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
  }

  /** The options whose values are not secret, as they may be shown. */
  public Map<String, Value> plainOptions() {
    var plain = new LinkedHashMap<String, Value>();
    options.forEach(
        (key, option) -> {
          if (option instanceof Option.Plain(var value)) {
            plain.put(key, value);
          }
        });
    return Collections.unmodifiableMap(plain);
  }

  /**
   * Every option as the text the connector API takes, secret values revealed. The result holds
   * credentials, so it is passed only to the connector API.
   */
  public Map<String, String> connectorOptions() {
    var text = new LinkedHashMap<String, String>();
    options.forEach(
        (key, option) ->
            text.put(
                key,
                switch (option) {
                  case Option.Plain(var value) -> value.text();
                  case Option.Hidden(var secret) -> secret.reveal();
                }));
    return Collections.unmodifiableMap(text);
  }

  /** One connection option: a value that may be shown, or a secret one. */
  public sealed interface Option {
    /** A value that may be shown. */
    record Plain(Value value) implements Option {}

    /**
     * A value the Connector marks as secret. Secret options are text: the Connectors declare no
     * other form for them.
     */
    record Hidden(Secret value) implements Option {}
  }

  /** An option value in the form the Connector declares for the option. */
  public sealed interface Value {
    /** The value as the connector API takes it. */
    String text();

    /** Any text. */
    record StringValue(String value) implements Value {
      @Override
      public String text() {
        return value;
      }
    }

    /** A signed 64-bit integer. */
    record IntegerValue(long value) implements Value {
      @Override
      public String text() {
        return Long.toString(value);
      }
    }

    /** {@code true} or {@code false}. */
    record BooleanValue(boolean value) implements Value {
      @Override
      public String text() {
        return Boolean.toString(value);
      }
    }
  }
}
