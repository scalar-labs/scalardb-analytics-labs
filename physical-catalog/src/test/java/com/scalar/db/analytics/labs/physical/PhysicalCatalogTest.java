/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.physical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.rpc.Status;
import com.scalar.db.analytics.api.model.datasource.provider.rdbms.MySql;
import com.scalar.db.analytics.api.model.datasource.provider.rdbms.PostgreSql;
import com.scalar.db.analytics.api.request.RegisterDataSourceRequest;
import com.scalar.db.analytics.grpc.generated.datasource.v1.DataSourceServiceGrpc;
import com.scalar.db.analytics.grpc.generated.datasource.v1.ListDataSourcesRequest;
import com.scalar.db.analytics.grpc.generated.datasource.v1.ListDataSourcesResponse;
import com.scalar.db.analytics.grpc.generated.datasource.v1.RegisterRequest;
import com.scalar.db.analytics.grpc.generated.table.v1.ListTablesRequest;
import com.scalar.db.analytics.grpc.generated.table.v1.ListTablesResponse;
import com.scalar.db.analytics.grpc.generated.table.v1.TableServiceGrpc;
import com.scalar.db.analytics.usecase.DataSourceUseCase;
import io.grpc.health.v1.HealthCheckRequest;
import io.grpc.health.v1.HealthCheckResponse;
import io.grpc.health.v1.HealthGrpc;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class PhysicalCatalogTest {
  private static final String POSTGRES_IMAGE = "postgres:16.4";
  private static final String MYSQL_IMAGE = "mysql:8.4";
  private static final String POSTGRES_SOURCE_PASSWORD = "pg-source-" + UUID.randomUUID();
  private static final String MYSQL_SOURCE_PASSWORD = "mysql-source-" + UUID.randomUUID();
  private static final String MYSQL_DATABASE = "sales";
  private static final String MYSQL_USER = "analyst";
  private static final int MYSQL_PORT = 3306;
  private static final String CONNECTOR_SECRET = "connector-secret-" + UUID.randomUUID();

  @Container
  private static final PostgreSQLContainer<?> STORE = new PostgreSQLContainer<>(POSTGRES_IMAGE);

  @Container
  private static final PostgreSQLContainer<?> POSTGRES_SOURCE =
      new PostgreSQLContainer<>(POSTGRES_IMAGE).withPassword(POSTGRES_SOURCE_PASSWORD);

  @Container
  private static final GenericContainer<?> MYSQL_SOURCE =
      new GenericContainer<>(MYSQL_IMAGE)
          .withEnv("MYSQL_ROOT_PASSWORD", "root-" + UUID.randomUUID())
          .withEnv("MYSQL_DATABASE", MYSQL_DATABASE)
          .withEnv("MYSQL_USER", MYSQL_USER)
          .withEnv("MYSQL_PASSWORD", MYSQL_SOURCE_PASSWORD)
          .withExposedPorts(MYSQL_PORT)
          .waitingFor(Wait.forLogMessage(".*ready for connections.*port: 3306 .*", 1));

  private String catalogName = "";
  private PhysicalCatalog catalog;

  @BeforeAll
  static void createSourceTables() throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                POSTGRES_SOURCE.getJdbcUrl(),
                POSTGRES_SOURCE.getUsername(),
                POSTGRES_SOURCE_PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute("CREATE TABLE IF NOT EXISTS orders (id INT PRIMARY KEY, amount NUMERIC)");
    }
    try (var connection =
            DriverManager.getConnection(
                "jdbc:mariadb://"
                    + MYSQL_SOURCE.getHost()
                    + ":"
                    + MYSQL_SOURCE.getMappedPort(MYSQL_PORT)
                    + "/"
                    + MYSQL_DATABASE
                    + "?sslMode=trust",
                MYSQL_USER,
                MYSQL_SOURCE_PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute("CREATE TABLE IF NOT EXISTS customers (id INT PRIMARY KEY, name TEXT)");
    }
  }

  @BeforeEach
  void startCatalog() {
    catalog = PhysicalCatalog.start(storeSettings());
    catalogName = "catalog_" + UUID.randomUUID().toString().replace("-", "");
    catalog.createCatalog(catalogName);
  }

  @AfterEach
  void closeCatalog() {
    catalog.close();
  }

  @Test
  void registersAndResolvesSourcesByConnectorNameAndOptions() {
    var registered = catalog.registerDataSource(catalogName, "crm", connectorRegistration());

    assertThat(registered)
        .isEqualTo(
            new DataSourceDescriptor(
                catalogName,
                "crm",
                "example",
                Map.of(
                    "host",
                    text("example.com"),
                    "port",
                    new DataSourceRegistration.Value.IntegerValue(8443),
                    "verbose",
                    new DataSourceRegistration.Value.BooleanValue(true))));
    assertThat(catalog.findDataSource(catalogName, "crm")).contains(registered);
    assertThat(catalog.findDataSource(catalogName, "missing")).isEmpty();
    assertThat(catalog.listDataSources(catalogName)).containsExactly(registered);
    // The stored registration reads back with every value in its form.
    var resolved = catalog.resolveRegistration(catalogName, "crm").orElseThrow();
    assertThat(resolved.connector()).isEqualTo("example");
    assertThat(resolved.plainOptions()).isEqualTo(registered.options());
    assertThat(resolved.options().get("token"))
        .isInstanceOf(DataSourceRegistration.Option.Hidden.class);
    assertThat(resolved.connectorOptions())
        .containsExactly(
            Map.entry("host", "example.com"),
            Map.entry("port", "8443"),
            Map.entry("verbose", "true"),
            Map.entry("token", CONNECTOR_SECRET));
    assertThat(catalog.resolveRegistration(catalogName, "missing")).isEmpty();
    assertNoSecret(registered.toString() + resolved.toString());
  }

  @Test
  void readsSourcesThatReleasedVersionsRegisteredInTheUpstreamCatalog() {
    registerInUpstreamCatalog("warehouse", "crm");

    assertThat(catalog.listDataSources(catalogName))
        .containsExactly(
            new DataSourceDescriptor(
                catalogName,
                "crm",
                "mysql",
                Map.of(
                    "host",
                    text(MYSQL_SOURCE.getHost()),
                    "port",
                    new DataSourceRegistration.Value.IntegerValue(
                        MYSQL_SOURCE.getMappedPort(MYSQL_PORT)),
                    "user",
                    text(MYSQL_USER),
                    "tinyint1_as_boolean",
                    new DataSourceRegistration.Value.BooleanValue(true))),
            new DataSourceDescriptor(
                catalogName,
                "warehouse",
                "postgresql",
                Map.of(
                    "host",
                    text(POSTGRES_SOURCE.getHost()),
                    "port",
                    new DataSourceRegistration.Value.IntegerValue(
                        POSTGRES_SOURCE.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT)),
                    "database",
                    text(POSTGRES_SOURCE.getDatabaseName()),
                    "user",
                    text(POSTGRES_SOURCE.getUsername()))));
    assertThat(
            catalog.resolveRegistration(catalogName, "warehouse").orElseThrow().connectorOptions())
        .containsEntry("password", POSTGRES_SOURCE_PASSWORD);
    assertThat(catalog.resolveRegistration(catalogName, "crm").orElseThrow().connectorOptions())
        .containsEntry("password", MYSQL_SOURCE_PASSWORD)
        .doesNotContainKey("database");
    // A name taken in the upstream catalog is not registered again.
    assertThatThrownBy(
            () -> catalog.registerDataSource(catalogName, "warehouse", connectorRegistration()))
        .isInstanceOfSatisfying(
            PhysicalCatalogException.class,
            e -> assertThat(e.error()).isInstanceOf(PhysicalCatalogError.AlreadyExists.class));
  }

  @Test
  void refusesRegistrationIntoAMissingCatalog() {
    assertThatThrownBy(
            () -> catalog.registerDataSource("missing_catalog", "crm", connectorRegistration()))
        .isInstanceOfSatisfying(
            PhysicalCatalogException.class,
            e -> assertThat(e.error()).isInstanceOf(PhysicalCatalogError.InvalidRequest.class));
  }

  @Test
  void boundsSerializedCallsWhenTheStoreStopsAnswering() throws Exception {
    var settings =
        new PhysicalCatalogSettings(
            STORE.getJdbcUrl(),
            Optional.of(STORE.getUsername()),
            Secret.of(STORE.getPassword()),
            Duration.ofSeconds(1));
    try (var bounded = PhysicalCatalog.start(settings)) {
      var docker = STORE.getDockerClient();
      docker.pauseContainerCmd(STORE.getContainerId()).exec();
      try {
        var started = System.nanoTime();

        var result =
            bounded.callSerialized(
                DataSourceServiceGrpc.getListDataSourcesMethod().getFullMethodName(),
                ListDataSourcesRequest.newBuilder()
                    .setCatalogName(catalogName)
                    .build()
                    .toByteArray());

        assertThat(failureStatus(result).getCode())
            .isEqualTo(io.grpc.Status.Code.DEADLINE_EXCEEDED.value());
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
      } finally {
        docker.unpauseContainerCmd(STORE.getContainerId()).exec();
      }
    }
  }

  @Test
  void keepsStateInTheStoreAcrossCatalogInstances() {
    var registered = catalog.registerDataSource(catalogName, "crm", connectorRegistration());
    catalog.close();

    catalog = PhysicalCatalog.start(storeSettings());

    assertThat(catalog.findDataSource(catalogName, "crm")).contains(registered);
    assertThat(catalog.resolveRegistration(catalogName, "crm").orElseThrow().connectorOptions())
        .containsEntry("token", CONNECTOR_SECRET);
  }

  @Test
  void serializedCallsReturnResolvedMetadataWithoutCredentials() throws Exception {
    registerInUpstreamCatalog("warehouse", "crm");

    var dataSources =
        catalog.callSerialized(
            DataSourceServiceGrpc.getListDataSourcesMethod().getFullMethodName(),
            ListDataSourcesRequest.newBuilder().setCatalogName(catalogName).build().toByteArray());
    var tables =
        catalog.callSerialized(
            TableServiceGrpc.getListTablesMethod().getFullMethodName(),
            ListTablesRequest.newBuilder().setCatalogName(catalogName).build().toByteArray());

    var dataSourcesBytes = responseBytes(dataSources);
    var tablesBytes = responseBytes(tables);
    assertThat(ListDataSourcesResponse.parseFrom(dataSourcesBytes).getDataSourcesList())
        .extracting(dataSource -> dataSource.getName())
        .containsExactlyInAnyOrder("warehouse", "crm");
    // Schema resolution connected to both sources and recorded their tables.
    assertThat(ListTablesResponse.parseFrom(tablesBytes).getTablesList())
        .extracting(table -> table.getTable().getInfo().getName())
        .contains("orders", "customers");
    assertNoSecret(new String(dataSourcesBytes, StandardCharsets.ISO_8859_1));
    assertNoSecret(new String(tablesBytes, StandardCharsets.ISO_8859_1));
  }

  @Test
  void serializedCallsRefuseMethodsThatModifyState() throws Exception {
    var request =
        RegisterRequest.newBuilder()
            .setCatalogName(catalogName)
            .setDataSourceName("warehouse")
            .setProviderPayloadJson("{\"type\": \"postgresql\"}")
            .build();

    var result =
        catalog.callSerialized(
            DataSourceServiceGrpc.getRegisterMethod().getFullMethodName(), request.toByteArray());

    assertThat(failureStatus(result).getCode())
        .isEqualTo(io.grpc.Status.Code.PERMISSION_DENIED.value());
    assertThat(catalog.findDataSource(catalogName, "warehouse")).isEmpty();
  }

  @Test
  void reportsDuplicateRegistration() {
    catalog.registerDataSource(catalogName, "crm", connectorRegistration());

    assertThatThrownBy(
            () -> catalog.registerDataSource(catalogName, "crm", connectorRegistration()))
        .isInstanceOfSatisfying(
            PhysicalCatalogException.class,
            e -> assertThat(e.error()).isInstanceOf(PhysicalCatalogError.AlreadyExists.class));
  }

  @Test
  void failsCallsAfterClosing() throws Exception {
    catalog.close();

    var result =
        catalog.callSerialized(
            HealthGrpc.getCheckMethod().getFullMethodName(),
            HealthCheckRequest.getDefaultInstance().toByteArray());

    assertThat(failureStatus(result).getCode()).isEqualTo(io.grpc.Status.Code.UNAVAILABLE.value());
    assertThatThrownBy(() -> catalog.listDataSources(catalogName))
        .isInstanceOfSatisfying(
            PhysicalCatalogException.class,
            e -> assertThat(e.error()).isInstanceOf(PhysicalCatalogError.Unavailable.class));
    catalog = PhysicalCatalog.start(storeSettings());
  }

  @Test
  void servesHealthChecks() throws Exception {
    var result =
        catalog.callSerialized(
            HealthGrpc.getCheckMethod().getFullMethodName(),
            HealthCheckRequest.getDefaultInstance().toByteArray());

    assertThat(HealthCheckResponse.parseFrom(responseBytes(result)).getStatus())
        .isEqualTo(HealthCheckResponse.ServingStatus.SERVING);
  }

  @Test
  void failsToStartWithAnUnreachableStore() {
    var settings =
        new PhysicalCatalogSettings(
            "jdbc:postgresql://127.0.0.1:1/missing",
            Optional.of("nobody"),
            Secret.of(POSTGRES_SOURCE_PASSWORD));

    assertThatThrownBy(() -> PhysicalCatalog.start(settings))
        .isInstanceOfSatisfying(
            PhysicalCatalogException.class,
            e -> {
              assertThat(e.error()).isInstanceOf(PhysicalCatalogError.InitializationFailed.class);
              assertNoSecret(stackTrace(e));
            });
  }

  private static PhysicalCatalogSettings storeSettings() {
    return new PhysicalCatalogSettings(
        STORE.getJdbcUrl(), Optional.of(STORE.getUsername()), Secret.of(STORE.getPassword()));
  }

  /** A registration with an option of every form and a secret one. */
  private static DataSourceRegistration connectorRegistration() {
    var options = new LinkedHashMap<String, DataSourceRegistration.Option>();
    options.put("host", new DataSourceRegistration.Option.Plain(text("example.com")));
    options.put(
        "port",
        new DataSourceRegistration.Option.Plain(
            new DataSourceRegistration.Value.IntegerValue(8443)));
    options.put(
        "verbose",
        new DataSourceRegistration.Option.Plain(
            new DataSourceRegistration.Value.BooleanValue(true)));
    options.put("token", new DataSourceRegistration.Option.Hidden(Secret.of(CONNECTOR_SECRET)));
    return new DataSourceRegistration("example", options);
  }

  private static DataSourceRegistration.Value text(String value) {
    return new DataSourceRegistration.Value.StringValue(value);
  }

  /**
   * Registers sources in the upstream catalog the way released versions did, through its use case,
   * which connects to each source to resolve its schema.
   */
  private void registerInUpstreamCatalog(String postgresName, String mysqlName) {
    try (var context =
        new SpringApplicationBuilder(EmbeddedCatalogConfiguration.class)
            .environment(PhysicalCatalog.environment(storeSettings()))
            .web(WebApplicationType.NONE)
            .bannerMode(Banner.Mode.OFF)
            .logStartupInfo(false)
            .registerShutdownHook(false)
            .run()) {
      var useCase = context.getBean(DataSourceUseCase.class);
      useCase.register(
          EmbeddedIdentityInterceptor.APPLICATION_USER_ID,
          new RegisterDataSourceRequest(
              catalogName,
              postgresName,
              PostgreSql.builder()
                  .host(POSTGRES_SOURCE.getHost())
                  .port(POSTGRES_SOURCE.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT))
                  .database(POSTGRES_SOURCE.getDatabaseName())
                  .username(POSTGRES_SOURCE.getUsername())
                  .password(POSTGRES_SOURCE_PASSWORD)
                  .build(),
              null));
      useCase.register(
          EmbeddedIdentityInterceptor.APPLICATION_USER_ID,
          new RegisterDataSourceRequest(
              catalogName,
              mysqlName,
              MySql.builder()
                  .host(MYSQL_SOURCE.getHost())
                  .port(MYSQL_SOURCE.getMappedPort(MYSQL_PORT))
                  .database(MYSQL_DATABASE)
                  .username(MYSQL_USER)
                  .password(MYSQL_SOURCE_PASSWORD)
                  .build(),
              null));
    }
  }

  private static byte[] responseBytes(SerializedCallResult result) throws Exception {
    if (result instanceof SerializedCallResult.Response response) {
      return response.message();
    }
    throw new AssertionError("Expected a response but got " + failureStatus(result).getMessage());
  }

  private static Status failureStatus(SerializedCallResult result) throws Exception {
    if (result instanceof SerializedCallResult.Failure failure) {
      var status = Status.parseFrom(failure.status());
      assertNoSecret(status.toString());
      return status;
    }
    throw new AssertionError("Expected a failure");
  }

  private static void assertNoSecret(String text) {
    assertThat(text)
        .doesNotContain(POSTGRES_SOURCE_PASSWORD)
        .doesNotContain(MYSQL_SOURCE_PASSWORD)
        .doesNotContain(CONNECTOR_SECRET);
  }

  private static String stackTrace(Throwable throwable) {
    var writer = new StringWriter();
    throwable.printStackTrace(new PrintWriter(writer));
    return writer.toString();
  }
}
