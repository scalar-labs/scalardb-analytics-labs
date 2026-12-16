/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.physical;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A registered logical data source as resolved through the Physical Catalog.
 *
 * <p>The descriptor names the source's Connector and its connection options, but never carries a
 * secret option.
 *
 * @param options the connection options whose values are not secret
 */
public record DataSourceDescriptor(
    String catalogName,
    String name,
    String connector,
    Map<String, DataSourceRegistration.Value> options) {
  public DataSourceDescriptor {
    options = Collections.unmodifiableMap(new LinkedHashMap<>(options));
  }
}
