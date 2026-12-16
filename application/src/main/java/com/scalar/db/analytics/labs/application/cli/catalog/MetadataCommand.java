/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.cli.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.scalar.db.analytics.labs.application.ApplicationFailure;
import com.scalar.db.analytics.labs.application.ApplicationRuntime;
import com.scalar.db.analytics.labs.application.cli.CliOutput;
import com.scalar.db.analytics.labs.application.metadata.TableMetadataRetrieval;
import com.scalar.db.analytics.labs.application.source.SourceConnector;
import com.scalar.db.analytics.labs.connector.Column;
import com.scalar.db.analytics.labs.connector.ConnectorException;
import com.scalar.db.analytics.labs.connector.ConnectorLibrary;
import com.scalar.db.analytics.labs.connector.TableMetadata;
import com.scalar.db.analytics.labs.connector.TableMetadataResult;
import com.scalar.db.analytics.labs.connector.TableRecord;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

@Command(name = "metadata", description = "Reads Physical Catalog metadata.")
public final class MetadataCommand implements Runnable {
  private MetadataCommand() {}

  public static CommandLine create(Map<String, String> environment) {
    var command = new CommandLine(new MetadataCommand());
    command.addSubcommand("list", new MetadataListCommand(environment));
    command.addSubcommand("retrieve", new MetadataRetrieveCommand(environment));
    return command;
  }

  @Override
  public void run() {
    throw new picocli.CommandLine.ParameterException(
        new picocli.CommandLine(this), "A metadata command is required.");
  }
}

@Command(
    name = "list",
    description = "Lists the namespaces, tables, and columns a data source's connector reads.")
final class MetadataListCommand extends WorkspaceCatalogCommand implements Callable<Integer> {
  @Option(names = "--source", required = true, paramLabel = "NAME")
  private @Nullable String sourceName;

  MetadataListCommand(Map<String, String> environment) {
    super(environment);
  }

  @Override
  public Integer call() throws JsonProcessingException {
    try {
      var source = Objects.requireNonNull(sourceName, "sourceName");
      var output =
          CatalogOperations.executeInWorkspace(
              workspaceDirectory(),
              environment,
              (workspace, runtime) -> {
                var registration =
                    runtime
                        .physicalCatalog()
                        .resolveRegistration(workspace.catalogName(), source)
                        .orElseThrow(
                            () ->
                                new ApplicationFailure(
                                    "SOURCE_NOT_FOUND", "The data source was not found."));
                try (var reader = SourceConnector.open(library(runtime), registration)) {
                  return read(source, reader);
                }
              });
      CliOutput.write(commandSpec().commandLine().getOut(), output);
      return CliOutput.SUCCESS;
    } catch (ApplicationFailure e) {
      return failure(e);
    }
  }

  private static MetadataOutput read(String source, SourceConnector reader) {
    var namespaces = reader.namespaces();
    var listed = reader.tables();
    final TableMetadataResult result;
    try {
      result = reader.tableMetadata(listed.entries());
    } catch (ConnectorException e) {
      throw SourceConnector.failure(e);
    }
    var unreadable = new ArrayList<UnreadableOutput>();
    namespaces.unreadable().forEach(range -> unreadable.add(UnreadableOutput.of(range)));
    listed.unreadable().forEach(range -> unreadable.add(UnreadableOutput.of(range)));
    var tables = new ArrayList<TableOutput>();
    for (var record : result.records()) {
      switch (record) {
        case TableRecord.Read read -> tables.add(output(source, read.metadata()));
        case TableRecord.PermissionDenied denied ->
            unreadable.add(new UnreadableOutput(denied.table(), denied.reason()));
        case TableRecord.NotFound notFound ->
            unreadable.add(new UnreadableOutput(notFound.table(), notFound.reason()));
        // A listed table removed before its metadata was read is no longer there to list.
        case TableRecord.DoesNotExist ignored -> {}
      }
    }
    return new MetadataOutput(
        "scalardb-analytics/physical-metadata",
        "2",
        source,
        namespaces.entries(),
        tables,
        unreadable);
  }

  private static ConnectorLibrary library(ApplicationRuntime runtime) {
    try {
      return runtime.connectorLibrary();
    } catch (ConnectorException | IOException e) {
      throw new ApplicationFailure(
          "DATA_SOURCE_READ_FAILED", "The connector API library could not be loaded.");
    }
  }

  private record MetadataOutput(
      String schema,
      String schemaVersion,
      String source,
      List<List<String>> namespaces,
      List<TableOutput> tables,
      List<UnreadableOutput> unreadable) {}

  private static TableOutput output(String source, TableMetadata metadata) {
    var names = metadata.table();
    return new TableOutput(
        source,
        names.subList(0, names.size() - 1),
        names.get(names.size() - 1),
        metadata.columns().stream().map(MetadataListCommand::output).toList());
  }

  private static ColumnOutput output(Column column) {
    var type =
        switch (column.type()) {
          case Column.Type.Mapped mapped -> mapped.dataSourceType();
          case Column.Type.Unsupported unsupported -> unsupported.dataSourceType();
          case Column.Type.Unread ignored -> null;
        };
    return new ColumnOutput(column.name(), type, column.ordinal(), column.nullable());
  }

  private record TableOutput(
      String dataSourceName,
      List<String> namespaceNames,
      String name,
      List<ColumnOutput> columns) {}

  /** The column's Data Source type, or {@code null} when the Connector could not read it. */
  private record ColumnOutput(
      String name, @Nullable String type, int ordinalPosition, boolean nullable) {}

  /** A table, or a range of namespaces or tables, that the Connector could not read. */
  private record UnreadableOutput(List<String> scope, String reason) {
    static UnreadableOutput of(SourceConnector.Unreadable range) {
      return new UnreadableOutput(range.scope(), range.reason());
    }
  }
}

@Command(
    name = "retrieve",
    description =
        "Retrieves the table metadata of a data source's registered tables again and passes it to"
            + " the Semantic Catalog.")
final class MetadataRetrieveCommand extends WorkspaceCatalogCommand implements Callable<Integer> {
  @Option(names = "--source", required = true, paramLabel = "NAME")
  private @Nullable String sourceName;

  MetadataRetrieveCommand(Map<String, String> environment) {
    super(environment);
  }

  @Override
  public Integer call() throws JsonProcessingException {
    try {
      var source = Objects.requireNonNull(sourceName, "sourceName");
      var outcome =
          CatalogOperations.executeInWorkspace(
              workspaceDirectory(),
              environment,
              (workspace, runtime) -> TableMetadataRetrieval.retrieve(workspace, runtime, source));
      CliOutput.write(
          commandSpec().commandLine().getOut(),
          new RetrievalOutput(
              "scalardb-analytics/table-metadata-retrieval",
              "1",
              source,
              TableMetadataOutput.of(outcome)));
      return CliOutput.SUCCESS;
    } catch (ApplicationFailure e) {
      return failure(e);
    }
  }

  private record RetrievalOutput(
      String schema, String schemaVersion, String source, TableMetadataOutput tableMetadata) {}
}
