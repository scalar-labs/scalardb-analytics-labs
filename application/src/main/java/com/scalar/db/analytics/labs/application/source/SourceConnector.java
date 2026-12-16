/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.source;

import com.scalar.db.analytics.labs.application.ApplicationFailure;
import com.scalar.db.analytics.labs.connector.ConnectorException;
import com.scalar.db.analytics.labs.connector.ConnectorLibrary;
import com.scalar.db.analytics.labs.connector.DataSource;
import com.scalar.db.analytics.labs.connector.ListedNamespace;
import com.scalar.db.analytics.labs.connector.ListedTable;
import com.scalar.db.analytics.labs.connector.TableMetadataResult;
import com.scalar.db.analytics.labs.connector.TableRecord;
import com.scalar.db.analytics.labs.physical.DataSourceRegistration;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads a registered data source's catalog through its Connector.
 *
 * <p>A registration records no tables of its own, so the tables of a data source are the ones its
 * Connector lists. Every request runs on a data source opened with the registration's options and
 * closed when the request ends.
 */
public final class SourceConnector implements AutoCloseable {
  static final Duration CONNECTION_TIMEOUT = Duration.ofSeconds(30);
  static final Duration LIST_TIMEOUT = Duration.ofSeconds(60);
  static final Duration METADATA_TIMEOUT = Duration.ofSeconds(60);
  // Table metadata is requested in batches, each with its own timeout, so that a source with many
  // tables, such as a Salesforce org, is not read within one request's limit.
  static final int METADATA_BATCH_SIZE = 50;

  private final DataSource dataSource;

  private SourceConnector(DataSource dataSource) {
    this.dataSource = dataSource;
  }

  /**
   * Opens a data source with a registration's Connector and options.
   *
   * @throws ApplicationFailure classified by the connector error, such as {@code
   *     DATA_SOURCE_UNREACHABLE}
   */
  public static SourceConnector open(
      ConnectorLibrary library, DataSourceRegistration registration) {
    try {
      return new SourceConnector(
          library.openDataSource(
              registration.connector(), registration.connectorOptions(), CONNECTION_TIMEOUT));
    } catch (ConnectorException e) {
      throw failure(e);
    }
  }

  /** Lists the namespaces the Connector can read. */
  public Listing<List<String>> namespaces() {
    try {
      var names = new ArrayList<List<String>>();
      var unreadable = new ArrayList<Unreadable>();
      for (var entry : dataSource.namespaces(LIST_TIMEOUT)) {
        switch (entry) {
          case ListedNamespace.Namespace namespace -> names.add(namespace.names());
          case ListedNamespace.Unreadable range ->
              unreadable.add(new Unreadable(range.scope(), range.reason()));
        }
      }
      return new Listing<>(names, unreadable);
    } catch (ConnectorException e) {
      throw failure(e);
    }
  }

  /** Lists the tables the Connector can read, each as its name path. */
  public Listing<List<String>> tables() {
    try {
      var tables = new ArrayList<List<String>>();
      var unreadable = new ArrayList<Unreadable>();
      for (var entry : dataSource.tables(null, LIST_TIMEOUT)) {
        switch (entry) {
          case ListedTable.Table table -> tables.add(table.names());
          case ListedTable.Unreadable range ->
              unreadable.add(new Unreadable(range.scope(), range.reason()));
        }
      }
      return new Listing<>(tables, unreadable);
    } catch (ConnectorException e) {
      throw failure(e);
    }
  }

  /**
   * Reads one record per table, in request order.
   *
   * @throws ConnectorException if a batch fails, so the caller can classify the failure
   */
  public TableMetadataResult tableMetadata(List<List<String>> tables) throws ConnectorException {
    if (tables.isEmpty()) {
      return dataSource.tableMetadata(tables, METADATA_TIMEOUT);
    }
    var records = new ArrayList<TableRecord>();
    TableMetadataResult last = null;
    for (int start = 0; start < tables.size(); start += METADATA_BATCH_SIZE) {
      var batch = tables.subList(start, Math.min(tables.size(), start + METADATA_BATCH_SIZE));
      last = dataSource.tableMetadata(batch, METADATA_TIMEOUT);
      records.addAll(last.records());
    }
    // Every batch is read by the same Connector and library, so the retrieval is the same.
    return new TableMetadataResult(records, java.util.Objects.requireNonNull(last).retrieval());
  }

  @Override
  public void close() {
    dataSource.close();
  }

  /** What a list request returned: the entries, and the ranges whose list could not be read. */
  public record Listing<T>(List<T> entries, List<Unreadable> unreadable) {
    public Listing {
      entries = List.copyOf(entries);
      unreadable = List.copyOf(unreadable);
    }
  }

  /** A range whose list could not be read; it is not known to be empty. */
  public record Unreadable(List<String> scope, String reason) {
    public Unreadable {
      scope = List.copyOf(scope);
    }
  }

  /** Classifies a connector failure. The message never quotes the Connector's own text. */
  public static ApplicationFailure failure(ConnectorException exception) {
    var kind = exception.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    return switch (exception.kind()) {
      case INVALID_SETTINGS ->
          new ApplicationFailure(
              "INVALID_REQUEST", "The connector rejected the connection options (" + kind + ").");
      case CONNECTION, AUTHENTICATION, TIMEOUT ->
          new ApplicationFailure(
              "DATA_SOURCE_UNREACHABLE",
              "The data source could not be reached with the given connection options ("
                  + kind
                  + ").");
      default ->
          new ApplicationFailure(
              "DATA_SOURCE_READ_FAILED",
              "The data source could not be read through its connector (" + kind + ").");
    };
  }
}
