/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.duckdb.connector;

import com.scalar.db.analytics.labs.duckdb.AttachSession;
import com.scalar.db.analytics.labs.duckdb.SourceAttachException;
import com.scalar.db.analytics.labs.duckdb.SourceAttachment;
import com.scalar.db.analytics.labs.physical.DataSourceRegistration;
import java.util.ArrayList;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Creates {@link SourceAttachment}s that read a registered data source through its Connector, by
 * the DuckDB extension of the connectors distribution.
 *
 * <p>A source is attached read-only. Its Connector name, as a string literal, and its option keys,
 * which the Connector's static information defines, are the only registration values written into
 * SQL text. Every option value, including the secret ones, reaches DuckDB only as a bound variable
 * of the type the Connector declares for the option. The extension reads them through a temporary
 * secret, and the variables are reset right after. The attached catalog reads its namespaces and
 * tables from the Connector, and every scan offers its filters and projection to the Connector's
 * pushdown planning.
 */
public final class ConnectorPath {
  private static final String VARIABLE_PREFIX = "scalardb_analytics_source_option_";
  // Option keys are identifiers in the static information, and Connector names add hyphens, as in
  // sqlserver-odbc. Anything else is refused rather than escaped, so that no registration value
  // can change the statement.
  private static final Pattern WORD = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
  private static final Pattern CONNECTOR_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]*");

  private ConnectorPath() {}

  /**
   * Returns the attachment that reads a data source through its Connector.
   *
   * @param name the data source name, under which SQL addresses the source
   * @param registration the source's Connector and options as resolved from the Physical Catalog
   */
  public static SourceAttachment attachment(String name, DataSourceRegistration registration) {
    return new ConnectorAttachment(name, registration);
  }

  private record ConnectorAttachment(String name, DataSourceRegistration registration)
      implements SourceAttachment {
    @Override
    public void attach(AttachSession session) throws SourceAttachException {
      var secret = "scalardb_analytics_source_" + UUID.randomUUID().toString().replace("-", "");
      var variables = new ArrayList<String>();
      try {
        var parameters = new ArrayList<String>();
        parameters.add(connectorName(registration.connector()));
        for (var option : registration.options().entrySet()) {
          var variable = VARIABLE_PREFIX + variables.size();
          variables.add(variable);
          bind(session, variable, option.getValue());
          parameters.add(word(option.getKey()) + " getvariable('" + variable + "')");
        }
        // The Connector is the secret's provider, and its declared options are the parameters.
        session.execute(
            "CREATE TEMPORARY SECRET "
                + secret
                + " (TYPE scalardb_analytics_connectors, PROVIDER "
                + String.join(", ", parameters)
                + ")");
        // An ATTACH through a secret takes its Connector and options from the secret alone.
        session.execute(
            "ATTACH '' AS "
                + quoteIdentifier(name)
                + " (TYPE scalardb_analytics_connectors, SECRET "
                + secret
                + ", READ_ONLY)");
      } finally {
        for (var variable : variables) {
          session.resetVariable(variable);
        }
      }
    }

    /** Binds an option value as a variable of its form, which the extension requires. */
    private static void bind(
        AttachSession session, String variable, DataSourceRegistration.Option option)
        throws SourceAttachException {
      switch (option) {
        case DataSourceRegistration.Option.Hidden(var secret) ->
            session.setVariable(variable, secret.reveal());
        case DataSourceRegistration.Option.Plain(
                DataSourceRegistration.Value.StringValue(var text)) ->
            session.setVariable(variable, text);
        case DataSourceRegistration.Option.Plain(
                DataSourceRegistration.Value.IntegerValue(var number)) ->
            session.setVariable(variable, number);
        case DataSourceRegistration.Option.Plain(
                DataSourceRegistration.Value.BooleanValue(var flag)) ->
            session.setVariable(variable, flag);
      }
    }

    @Override
    public String toString() {
      // The registration holds the credentials.
      return "ConnectorAttachment[name=" + name + "]";
    }

    /** The Connector name as a string literal, which also carries a hyphenated name. */
    private static String connectorName(String connector) throws SourceAttachException {
      if (!CONNECTOR_NAME.matcher(connector).matches()) {
        throw new SourceAttachException();
      }
      return "'" + connector + "'";
    }

    private static String word(String text) throws SourceAttachException {
      if (!WORD.matcher(text).matches()) {
        throw new SourceAttachException();
      }
      return text;
    }

    private static String quoteIdentifier(String identifier) {
      return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }
  }
}
