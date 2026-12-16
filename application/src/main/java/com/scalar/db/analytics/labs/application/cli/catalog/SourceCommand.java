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
import com.scalar.db.analytics.labs.application.source.SourceDefinition;
import com.scalar.db.analytics.labs.connector.ConnectorException;
import com.scalar.db.analytics.labs.connector.ConnectorLibrary;
import com.scalar.db.analytics.labs.physical.DataSourceConnection;
import com.scalar.db.analytics.labs.physical.DataSourceDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import org.jspecify.annotations.Nullable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(name = "source", description = "Manages registered data sources.")
public final class SourceCommand implements Runnable {
  private SourceCommand() {}

  public static CommandLine create(InputStream standardInput, Map<String, String> environment) {
    var command = new CommandLine(new SourceCommand());
    command.addSubcommand("register", new SourceRegisterCommand(standardInput, environment));
    command.addSubcommand("list", new SourceListCommand(environment));
    command.addSubcommand("show", new SourceShowCommand(environment));
    return command;
  }

  @Override
  public void run() {
    throw new picocli.CommandLine.ParameterException(
        new picocli.CommandLine(this), "A source command is required.");
  }

  static SourceOutput output(DataSourceDescriptor source) {
    return new SourceOutput(source.name(), source.connector(), source.options());
  }

  /**
   * A registered data source as output: its Connector and the options whose values are not secret.
   */
  record SourceOutput(String name, String connector, Map<String, String> options) {}

  /** The version of the {@code source} and {@code sources} envelopes. */
  static final String SCHEMA_VERSION = "2";
}

@Command(
    name = "register",
    description =
        "Registers a data source by its connector name and connection options, as a JSON source"
            + " file gives them.")
final class SourceRegisterCommand extends WorkspaceCatalogCommand implements Callable<Integer> {
  private final InputStream standardInput;

  @Option(names = "--name", required = true)
  private @Nullable String name;

  @Option(
      names = "--file",
      required = true,
      paramLabel = "FILE",
      description =
          "A JSON object {\"connector\": NAME, \"options\": {...}}; - reads standard input. Secret options"
              + " name an environment variable as {\"env\": NAME} or read standard input as"
              + " {\"stdin\": true}.")
  private @Nullable String filePath;

  SourceRegisterCommand(InputStream standardInput, Map<String, String> environment) {
    super(environment);
    this.standardInput = standardInput;
  }

  @Override
  public Integer call() throws JsonProcessingException {
    try {
      var path = Objects.requireNonNull(filePath, "filePath");
      var fromStandardInput = path.equals("-");
      var definition = SourceDefinition.parse(readSourceFile(path, fromStandardInput));
      var sourceName = Objects.requireNonNull(name, "name");
      var registered =
          CatalogOperations.executeInWorkspace(
              workspaceDirectory(),
              environment,
              (workspace, runtime) -> {
                var connection = checkedConnection(runtime, definition, fromStandardInput);
                var source =
                    runtime
                        .physicalCatalog()
                        .registerDataSource(workspace.catalogName(), sourceName, connection);
                // Registration retrieves the registered tables' metadata for the Semantic Catalog.
                try {
                  return new Registered(
                      source, TableMetadataRetrieval.retrieve(workspace, runtime, sourceName));
                } catch (ApplicationFailure e) {
                  var message = Objects.requireNonNull(e.getMessage());
                  throw new ApplicationFailure(
                      e.code(),
                      "The data source was registered, but "
                          + Character.toLowerCase(message.charAt(0))
                          + message.substring(1));
                }
              });
      CliOutput.write(
          commandSpec().commandLine().getOut(),
          new SourceEnvelope(
              "scalardb-analytics/source",
              SourceCommand.SCHEMA_VERSION,
              SourceCommand.output(registered.source()),
              TableMetadataOutput.of(registered.tableMetadata())));
      return CliOutput.SUCCESS;
    } catch (ApplicationFailure e) {
      return failure(e);
    } catch (IllegalArgumentException e) {
      return failure(new ApplicationFailure("INVALID_REQUEST", "The source settings are invalid."));
    }
  }

  /**
   * Resolves the source definition against the Connector's static information, then opens the data
   * source and lists its namespaces, so that a source that cannot be read is not registered.
   */
  private DataSourceConnection checkedConnection(
      ApplicationRuntime runtime, SourceDefinition definition, boolean fileFromStandardInput) {
    final ConnectorLibrary library;
    try {
      library = runtime.connectorLibrary();
    } catch (ConnectorException | IOException e) {
      throw new ApplicationFailure(
          "INITIALIZATION_FAILED", "The connector API library could not be loaded.");
    }
    var description = library.connectorDescriptions().get(definition.connector());
    if (description == null) {
      throw new ApplicationFailure(
          "INVALID_REQUEST",
          "The connectors package has no connector named " + definition.connector() + ".");
    }
    var connection =
        definition.connection(
            description, environment, fileFromStandardInput ? null : this::readSecret);
    try (var reader = SourceConnector.open(library, connection)) {
      reader.namespaces();
    }
    return connection;
  }

  private byte[] readSourceFile(String path, boolean fromStandardInput) {
    try {
      return fromStandardInput ? standardInput.readAllBytes() : Files.readAllBytes(Path.of(path));
    } catch (IOException | InvalidPathException e) {
      throw new ApplicationFailure("INVALID_REQUEST", "Could not read the definition.");
    }
  }

  private String readSecret() {
    try {
      return stripLineEnding(new String(standardInput.readAllBytes(), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new ApplicationFailure("INVALID_REQUEST", "Could not read the secret option.");
    }
  }

  private static String stripLineEnding(String value) {
    if (value.endsWith("\r\n")) {
      return value.substring(0, value.length() - 2);
    }
    return value.endsWith("\n") ? value.substring(0, value.length() - 1) : value;
  }

  private record Registered(
      DataSourceDescriptor source, TableMetadataRetrieval.Outcome tableMetadata) {}

  private record SourceEnvelope(
      String schema,
      String schemaVersion,
      SourceCommand.SourceOutput source,
      TableMetadataOutput tableMetadata) {}
}

@Command(name = "list", description = "Lists registered data sources.")
final class SourceListCommand extends WorkspaceCatalogCommand implements Callable<Integer> {
  SourceListCommand(Map<String, String> environment) {
    super(environment);
  }

  @Override
  public Integer call() throws JsonProcessingException {
    try {
      List<SourceCommand.SourceOutput> sources =
          CatalogOperations.execute(
                  workspaceDirectory(),
                  environment,
                  (catalog, name) -> catalog.listDataSources(name))
              .stream()
              .map(SourceCommand::output)
              .sorted(Comparator.comparing(SourceCommand.SourceOutput::name))
              .toList();
      CliOutput.write(
          commandSpec().commandLine().getOut(),
          new SourcesOutput("scalardb-analytics/sources", SourceCommand.SCHEMA_VERSION, sources));
      return CliOutput.SUCCESS;
    } catch (ApplicationFailure e) {
      return failure(e);
    }
  }

  private record SourcesOutput(
      String schema, String schemaVersion, List<SourceCommand.SourceOutput> sources) {}
}

@Command(name = "show", description = "Shows one registered data source.")
final class SourceShowCommand extends WorkspaceCatalogCommand implements Callable<Integer> {
  @Parameters(index = "0", paramLabel = "NAME")
  private @Nullable String name;

  SourceShowCommand(Map<String, String> environment) {
    super(environment);
  }

  @Override
  public Integer call() throws JsonProcessingException {
    try {
      var source =
          CatalogOperations.execute(
                  workspaceDirectory(),
                  environment,
                  (catalog, catalogName) ->
                      catalog.findDataSource(catalogName, Objects.requireNonNull(name)))
              .orElseThrow(
                  () ->
                      new ApplicationFailure("SOURCE_NOT_FOUND", "The data source was not found."));
      CliOutput.write(
          commandSpec().commandLine().getOut(),
          new SourceOutputEnvelope(
              "scalardb-analytics/source",
              SourceCommand.SCHEMA_VERSION,
              SourceCommand.output(source)));
      return CliOutput.SUCCESS;
    } catch (ApplicationFailure e) {
      return failure(e);
    }
  }

  private record SourceOutputEnvelope(
      String schema, String schemaVersion, SourceCommand.SourceOutput source) {}
}
