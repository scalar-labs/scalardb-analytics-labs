/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.connector;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the static information states about one Connector: the connection options it accepts.
 *
 * <p>A connector that handles several Connectors gives each of them the same description.
 *
 * @param name the Connector name, as a data source is opened with
 * @param options the accepted options, by key, in the order the static information lists them
 */
public record ConnectorDescription(String name, Map<String, Option> options) {
  public ConnectorDescription {
    options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
  }

  static ConnectorDescription of(String name, List<Option> options) {
    var byKey = new LinkedHashMap<String, Option>();
    options.forEach(option -> byKey.put(option.key(), option));
    return new ConnectorDescription(name, byKey);
  }

  public Optional<Option> option(String key) {
    return Optional.ofNullable(options.get(key));
  }

  /**
   * One accepted connection option.
   *
   * @param secret whether the value is a credential, hidden from display and logs
   * @param required whether opening a data source without it fails
   * @param valueType the textual form the value takes
   */
  public record Option(String key, boolean secret, boolean required, ValueType valueType) {}

  /** The textual form an option value takes. */
  public enum ValueType {
    /** Any text. */
    STRING,
    /** A decimal signed 64-bit integer. */
    INTEGER,
    /** {@code true} or {@code false}. */
    BOOLEAN
  }
}
