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
 * How a registered data source is opened: the Connector that reads it and the connection options
 * the Connector accepts, as given at registration.
 *
 * <p>The Physical Catalog keeps the options without interpreting them. The Connector owns their
 * meaning, and its static information says which of them hold secret values. Each secret value is
 * kept as a {@link Secret}, so printing a connection never shows it.
 *
 * @param connector the Connector name, as the connector API opens a data source with
 * @param options the connection options by key, in the order they were given
 */
public record DataSourceConnection(String connector, Map<String, OptionValue> options) {
  public DataSourceConnection {
    if (connector.isBlank()) {
      throw new IllegalArgumentException("connector must not be blank");
    }
    options.forEach(
        (key, value) -> {
          if (key.isBlank()) {
            throw new IllegalArgumentException("An option key must not be blank");
          }
          Objects.requireNonNull(value, "value");
        });
    options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
  }

  /** The options whose values are not secret, as they may be shown. */
  public Map<String, String> plainOptions() {
    var plain = new LinkedHashMap<String, String>();
    options.forEach(
        (key, value) -> {
          if (value instanceof OptionValue.Plain(var text)) {
            plain.put(key, text);
          }
        });
    return Collections.unmodifiableMap(plain);
  }

  /**
   * Every option with its value revealed, for handing to the Connector. The result holds
   * credentials, so it is passed only to the connector API or another credential channel.
   */
  public Map<String, String> revealedOptions() {
    var revealed = new LinkedHashMap<String, String>();
    options.forEach((key, value) -> revealed.put(key, value.reveal()));
    return Collections.unmodifiableMap(revealed);
  }

  /** The value of one connection option. */
  public sealed interface OptionValue {
    /** Returns the value as the Connector parses it. */
    String reveal();

    /** A value that may be shown. */
    record Plain(String value) implements OptionValue {
      @Override
      public String reveal() {
        return value;
      }
    }

    /** A value the Connector marks as secret, hidden from display and logs. */
    record Hidden(Secret value) implements OptionValue {
      @Override
      public String reveal() {
        return value.reveal();
      }
    }
  }
}
