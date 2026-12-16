/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.physical;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * The data sources registered by Connector name and options, kept in a labs table of the catalog
 * store.
 *
 * <p>The upstream catalog records only the provider types it has codecs and schema resolvers for,
 * so registrations are kept here, beside the upstream tables. The table holds the Connector name
 * and the options, each as a JSON value of its form (string, number, or boolean), with the secret
 * options in their own column. Like the upstream catalog, which keeps source passwords in its
 * provider payloads, it stores secret values as they are. Stored options are read back into their
 * forms at once, and a stored value that has no form is reported as unreadable.
 *
 * <p>The store is reached through ScalarDB SQL, the same JDBC data source the upstream catalog
 * uses, so its reads and writes are ScalarDB transactions.
 */
final class ConnectorRegistrations {
  static final String NAMESPACE = "scalardb_analytics_labs";
  static final String TABLE = NAMESPACE + ".connector_data_sources";

  private static final ObjectMapper JSON = new ObjectMapper();

  private final DataSource store;

  private ConnectorRegistrations(DataSource store) {
    this.store = store;
  }

  /** Creates the namespace and the table if they do not exist yet. */
  static ConnectorRegistrations open(DataSource store) throws SQLException {
    try (var connection = store.getConnection();
        var statement = connection.createStatement()) {
      statement.execute("CREATE NAMESPACE IF NOT EXISTS " + NAMESPACE);
      statement.execute(
          "CREATE TABLE IF NOT EXISTS "
              + TABLE
              + " (catalog_name TEXT, name TEXT, connector TEXT, options TEXT, secret_options TEXT,"
              + " PRIMARY KEY (catalog_name, name))");
    }
    return new ConnectorRegistrations(store);
  }

  /**
   * Records a registration.
   *
   * @return {@code false}, recording nothing, if the catalog already has a registration of that
   *     name in this store
   */
  boolean insert(String catalogName, String name, DataSourceRegistration registration)
      throws SQLException {
    var options = JSON.createObjectNode();
    var secretOptions = JSON.createObjectNode();
    registration
        .options()
        .forEach(
            (key, option) -> {
              switch (option) {
                case DataSourceRegistration.Option.Plain(var value) ->
                    options.set(key, json(value));
                case DataSourceRegistration.Option.Hidden(var secret) ->
                    secretOptions.put(key, secret.reveal());
              }
            });
    try (var connection = store.getConnection()) {
      connection.setAutoCommit(false);
      try {
        if (find(connection, catalogName, name).isPresent()) {
          connection.rollback();
          return false;
        }
        try (var statement =
            connection.prepareStatement(
                "INSERT INTO "
                    + TABLE
                    + " (catalog_name, name, connector, options, secret_options)"
                    + " VALUES (?, ?, ?, ?, ?)")) {
          statement.setString(1, catalogName);
          statement.setString(2, name);
          statement.setString(3, registration.connector());
          statement.setString(4, options.toString());
          statement.setString(5, secretOptions.toString());
          statement.executeUpdate();
        }
        connection.commit();
        return true;
      } catch (SQLException | RuntimeException e) {
        rollbackQuietly(connection);
        throw e;
      }
    }
  }

  Optional<DataSourceRegistration> find(String catalogName, String name) throws SQLException {
    try (var connection = store.getConnection()) {
      return find(connection, catalogName, name);
    }
  }

  /** The registrations of one catalog, by name. */
  List<Registration> list(String catalogName) throws SQLException {
    try (var connection = store.getConnection();
        var statement =
            connection.prepareStatement(
                "SELECT name, connector, options, secret_options FROM "
                    + TABLE
                    + " WHERE catalog_name = ?")) {
      statement.setString(1, catalogName);
      var registrations = new ArrayList<Registration>();
      try (var rows = statement.executeQuery()) {
        while (rows.next()) {
          registrations.add(new Registration(rows.getString("name"), registration(rows)));
        }
      }
      return registrations;
    }
  }

  record Registration(String name, DataSourceRegistration registration) {}

  private static Optional<DataSourceRegistration> find(
      Connection connection, String catalogName, String name) throws SQLException {
    try (var statement =
        connection.prepareStatement(
            "SELECT name, connector, options, secret_options FROM "
                + TABLE
                + " WHERE catalog_name = ? AND name = ?")) {
      statement.setString(1, catalogName);
      statement.setString(2, name);
      try (var rows = statement.executeQuery()) {
        return rows.next() ? Optional.of(registration(rows)) : Optional.empty();
      }
    }
  }

  private static DataSourceRegistration registration(ResultSet row) throws SQLException {
    var options = new LinkedHashMap<String, DataSourceRegistration.Option>();
    for (var entry : object(row.getString("options")).properties()) {
      options.put(entry.getKey(), new DataSourceRegistration.Option.Plain(value(entry.getValue())));
    }
    for (var entry : object(row.getString("secret_options")).properties()) {
      if (!entry.getValue().isTextual()) {
        throw unreadable();
      }
      options.put(
          entry.getKey(),
          new DataSourceRegistration.Option.Hidden(Secret.of(entry.getValue().asText())));
    }
    return new DataSourceRegistration(row.getString("connector"), options);
  }

  private static JsonNode json(DataSourceRegistration.Value value) {
    return switch (value) {
      case DataSourceRegistration.Value.StringValue(var text) ->
          JSON.getNodeFactory().textNode(text);
      case DataSourceRegistration.Value.IntegerValue(var number) ->
          JSON.getNodeFactory().numberNode(number);
      case DataSourceRegistration.Value.BooleanValue(var flag) ->
          JSON.getNodeFactory().booleanNode(flag);
    };
  }

  private static DataSourceRegistration.Value value(JsonNode node) throws SQLException {
    if (node.isTextual()) {
      return new DataSourceRegistration.Value.StringValue(node.asText());
    }
    if (node.isIntegralNumber() && node.canConvertToLong()) {
      return new DataSourceRegistration.Value.IntegerValue(node.asLong());
    }
    if (node.isBoolean()) {
      return new DataSourceRegistration.Value.BooleanValue(node.asBoolean());
    }
    throw unreadable();
  }

  private static SQLException unreadable() {
    // The stored text can hold secret values, so it is never quoted.
    return new SQLException("A stored registration has unreadable options.");
  }

  private static ObjectNode object(String json) throws SQLException {
    try {
      if (JSON.readTree(json) instanceof ObjectNode object) {
        return object;
      }
    } catch (JsonProcessingException e) {
      // Reported below without the stored text, which can hold secret values.
    }
    throw unreadable();
  }

  private static void rollbackQuietly(Connection connection) {
    try {
      connection.rollback();
    } catch (SQLException ignored) {
      // The original failure is the one reported.
    }
  }
}
