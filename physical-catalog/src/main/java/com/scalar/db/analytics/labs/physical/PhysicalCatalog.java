/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.physical;

import com.google.protobuf.Any;
import com.google.protobuf.InvalidProtocolBufferException;
import com.scalar.db.analytics.api.error.AnalyticsErrorCode;
import com.scalar.db.analytics.api.error.AnalyticsException;
import com.scalar.db.analytics.grpc.generated.catalog.v1.CatalogServiceGrpc;
import com.scalar.db.analytics.grpc.generated.catalog.v1.CreateCatalogRequest;
import com.scalar.db.analytics.grpc.generated.catalog.v1.FindCatalogRequest;
import com.scalar.db.analytics.grpc.generated.datasource.v1.DataSourceServiceGrpc;
import com.scalar.db.analytics.grpc.generated.error.v1.AnalyticsError;
import com.scalar.db.analytics.grpc.generated.namespace.v1.NamespaceServiceGrpc;
import com.scalar.db.analytics.grpc.generated.table.v1.TableServiceGrpc;
import com.scalar.db.analytics.server.grpc.CatalogServiceImpl;
import com.scalar.db.analytics.server.grpc.DataSourceServiceImpl;
import com.scalar.db.analytics.server.grpc.ExceptionHandlingInterceptor;
import com.scalar.db.analytics.server.grpc.HealthService;
import com.scalar.db.analytics.server.grpc.NamespaceServiceImpl;
import com.scalar.db.analytics.server.grpc.TableServiceImpl;
import com.scalar.db.analytics.usecase.DataSourceUseCase;
import io.grpc.BindableService;
import io.grpc.CallOptions;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
import io.grpc.Server;
import io.grpc.ServerInterceptors;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.health.v1.HealthGrpc;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.protobuf.StatusProto;
import io.grpc.stub.ClientCalls;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/**
 * The upstream Physical Catalog embedded in the application process.
 *
 * <p>The catalog keeps its state in the configured ScalarDB store, which is the source of truth;
 * this object holds no catalog state of its own. Its upstream gRPC service implementations are
 * reachable only through an in-process server. Application code uses the typed operations, and
 * native consumers such as the DuckDB extension use {@link #callSerialized(String, byte[])}, which
 * admits only read-only methods. Every response and failure leaving the catalog has its credentials
 * removed. Only {@link #resolveConnection(String, String)} returns credentials, and only to
 * application code.
 *
 * <p>A data source is registered by its Connector name and connection options. Until the catalog is
 * rebuilt on the upstream catalog components, these registrations are kept in a labs table of the
 * same store, because the upstream catalog records only the source types it has codecs for. The
 * PostgreSQL and MySQL sources that released versions registered in the upstream catalog are read
 * as registrations of their Connectors.
 *
 * <p>An instance is safe for concurrent use. Catalog work runs on the catalog's own threads. A
 * serialized call returns {@code DEADLINE_EXCEEDED} to its caller once the configured timeout
 * elapses, even if the store has not answered. Typed operations wait for the store without a labs
 * deadline. Calls that start after {@link #close()} fail as unavailable.
 */
public final class PhysicalCatalog implements AutoCloseable {
  private static final String SERVER_NAME_PREFIX = "scalardb-analytics-physical-catalog-";
  private static final long SHUTDOWN_TIMEOUT_SECONDS = 10;

  /** Methods a native consumer may call. None of them modifies catalog state. */
  private static final Set<String> SERIALIZED_READ_METHODS =
      Set.of(
          HealthGrpc.getCheckMethod().getFullMethodName(),
          CatalogServiceGrpc.getFindCatalogMethod().getFullMethodName(),
          CatalogServiceGrpc.getFindCatalogByIdMethod().getFullMethodName(),
          CatalogServiceGrpc.getListAllCatalogsMethod().getFullMethodName(),
          DataSourceServiceGrpc.getFindDataSourceMethod().getFullMethodName(),
          DataSourceServiceGrpc.getFindDataSourceByIdMethod().getFullMethodName(),
          DataSourceServiceGrpc.getListDataSourcesMethod().getFullMethodName(),
          NamespaceServiceGrpc.getListNamespacesMethod().getFullMethodName(),
          NamespaceServiceGrpc.getDescribeNamespaceMethod().getFullMethodName(),
          NamespaceServiceGrpc.getDescribeNamespaceByIdMethod().getFullMethodName(),
          TableServiceGrpc.getListTablesMethod().getFullMethodName(),
          TableServiceGrpc.getListTablesByNamespaceMethod().getFullMethodName(),
          TableServiceGrpc.getDescribeTableMethod().getFullMethodName(),
          TableServiceGrpc.getDescribeTableByIdMethod().getFullMethodName());

  private final ConfigurableApplicationContext context;
  private final ExecutorService serverExecutor;
  private final Server server;
  private final ManagedChannel channel;
  private final Duration serializedCallTimeout;
  private final CatalogServiceGrpc.CatalogServiceBlockingStub catalogs;
  private final DataSourceUseCase dataSourceUseCase;
  private final ConnectorRegistrations registrations;
  private final Map<String, MethodDescriptor<byte[], byte[]>> serializedMethods =
      new ConcurrentHashMap<>();
  private final AtomicBoolean closed = new AtomicBoolean();

  private PhysicalCatalog(
      ConfigurableApplicationContext context,
      ExecutorService serverExecutor,
      Server server,
      ManagedChannel channel,
      Duration serializedCallTimeout,
      ConnectorRegistrations registrations) {
    this.context = context;
    this.serverExecutor = serverExecutor;
    this.server = server;
    this.channel = channel;
    this.serializedCallTimeout = serializedCallTimeout;
    catalogs = CatalogServiceGrpc.newBlockingStub(channel);
    dataSourceUseCase = context.getBean(DataSourceUseCase.class);
    this.registrations = registrations;
  }

  /**
   * Opens the configured store, applies the upstream schema migration, creates the labs
   * registration table if it is missing, and starts the catalog.
   *
   * @throws PhysicalCatalogException if the store cannot be opened or initialized
   */
  public static PhysicalCatalog start(PhysicalCatalogSettings settings) {
    ConfigurableApplicationContext context = null;
    // Catalog work runs on these threads rather than the caller's, so a deadline can release a
    // caller, such as a DuckDB worker thread, while the store is still answering.
    var serverExecutor = Executors.newVirtualThreadPerTaskExecutor();
    Server server = null;
    try {
      context =
          new SpringApplicationBuilder(EmbeddedCatalogConfiguration.class)
              .environment(environment(settings))
              .web(WebApplicationType.NONE)
              .bannerMode(Banner.Mode.OFF)
              .logStartupInfo(false)
              .registerShutdownHook(false)
              .run();

      var serverName = SERVER_NAME_PREFIX + UUID.randomUUID();
      var serverBuilder = InProcessServerBuilder.forName(serverName).executor(serverExecutor);
      for (BindableService service : services(context)) {
        // The last interceptor sees a call first. Redaction therefore wraps every response and
        // every failure, including failures produced by upstream exception handling.
        serverBuilder.addService(
            ServerInterceptors.intercept(
                service,
                new EmbeddedIdentityInterceptor(),
                new ExceptionHandlingInterceptor(),
                new CredentialRedactingInterceptor()));
      }
      var registrations = ConnectorRegistrations.open(context.getBean(DataSource.class));
      server = serverBuilder.build().start();
      var channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
      return new PhysicalCatalog(
          context,
          serverExecutor,
          server,
          channel,
          settings.serializedCallTimeout(),
          registrations);
    } catch (IOException | SQLException | RuntimeException e) {
      if (server != null) {
        server.shutdownNow();
      }
      serverExecutor.shutdownNow();
      if (context != null) {
        try {
          context.close();
        } catch (RuntimeException ignored) {
          // The initialization failure is the error reported to the caller.
        }
      }
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.InitializationFailed(
              "Could not start the Physical Catalog with the configured store."));
    }
  }

  /** Creates an empty catalog that data sources can be registered into. */
  public void createCatalog(String catalogName) {
    requireName(catalogName, "catalogName");
    call(
        () ->
            catalogs.createCatalog(
                CreateCatalogRequest.newBuilder().setCatalogName(catalogName).build()));
  }

  /**
   * Registers a data source by its Connector name and connection options.
   *
   * <p>The catalog records the options as given, without interpreting them or connecting to the
   * source: the application checks them against the Connector before it registers them.
   *
   * @throws PhysicalCatalogException with {@link PhysicalCatalogError.InvalidRequest} if the
   *     catalog does not exist, or {@link PhysicalCatalogError.AlreadyExists} if it already has a
   *     data source of that name
   */
  public DataSourceDescriptor registerDataSource(
      String catalogName, String dataSourceName, DataSourceConnection connection) {
    requireName(catalogName, "catalogName");
    requireName(dataSourceName, "dataSourceName");
    var catalog =
        call(
            () ->
                catalogs.findCatalog(
                    FindCatalogRequest.newBuilder().setCatalogName(catalogName).build()));
    if (!catalog.hasCatalog()) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.InvalidRequest("The catalog does not exist."));
    }
    if (findUpstreamDataSource(catalogName, dataSourceName).isPresent()
        || !store(() -> registrations.insert(catalogName, dataSourceName, connection))) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.AlreadyExists("The catalog or data source already exists."));
    }
    return descriptor(catalogName, dataSourceName, connection);
  }

  /** Resolves a registered logical data source by name. */
  public Optional<DataSourceDescriptor> findDataSource(String catalogName, String dataSourceName) {
    return resolveConnection(catalogName, dataSourceName)
        .map(connection -> descriptor(catalogName, dataSourceName, connection));
  }

  /** Lists the logical data sources registered in a catalog, by name. */
  public List<DataSourceDescriptor> listDataSources(String catalogName) {
    requireName(catalogName, "catalogName");
    var descriptors = new ArrayList<DataSourceDescriptor>();
    for (var source :
        upstreamUseCase(
            () ->
                dataSourceUseCase.listDataSources(
                    EmbeddedIdentityInterceptor.APPLICATION_USER_ID, catalogName))) {
      descriptors.add(
          descriptor(catalogName, source.getName(), LegacyRegistrations.connection(source)));
    }
    for (var registration : store(() -> registrations.list(catalogName))) {
      descriptors.add(descriptor(catalogName, registration.name(), registration.connection()));
    }
    descriptors.sort(Comparator.comparing(DataSourceDescriptor::name));
    return List.copyOf(descriptors);
  }

  /**
   * Resolves the Connector and connection options of a registered data source, including its secret
   * options.
   *
   * <p>This operation is for application code that must connect to the source itself. It reads the
   * catalog store directly rather than through the in-process gRPC server, so it is unreachable
   * through {@link #callSerialized(String, byte[])}. Callers must not pass a secret value into SQL
   * text.
   */
  public Optional<DataSourceConnection> resolveConnection(
      String catalogName, String dataSourceName) {
    requireName(catalogName, "catalogName");
    requireName(dataSourceName, "dataSourceName");
    var registration = store(() -> registrations.find(catalogName, dataSourceName));
    if (registration.isPresent()) {
      return registration;
    }
    return findUpstreamDataSource(catalogName, dataSourceName).map(LegacyRegistrations::connection);
  }

  /**
   * A data source registered in the upstream catalog by a released version, which registered
   * PostgreSQL and MySQL sources there.
   */
  private Optional<com.scalar.db.analytics.api.model.DataSource> findUpstreamDataSource(
      String catalogName, String dataSourceName) {
    return upstreamUseCase(
        () ->
            dataSourceUseCase.findDataSource(
                EmbeddedIdentityInterceptor.APPLICATION_USER_ID, catalogName, dataSourceName));
  }

  private <T> T upstreamUseCase(java.util.function.Supplier<T> operation) {
    requireOpen();
    try {
      return operation.get();
    } catch (AnalyticsException e) {
      throw new PhysicalCatalogException(toError(e.getErrorCode()));
    } catch (RuntimeException e) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.OperationFailed(
              "The Physical Catalog operation could not be completed."));
    }
  }

  private <T> T store(StoreOperation<T> operation) {
    requireOpen();
    try {
      return operation.run();
    } catch (SQLException e) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.Unavailable("The Physical Catalog store is unavailable."));
    } catch (RuntimeException e) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.OperationFailed(
              "The Physical Catalog operation could not be completed."));
    }
  }

  @FunctionalInterface
  private interface StoreOperation<T> {
    T run() throws SQLException;
  }

  private void requireOpen() {
    if (closed.get()) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.Unavailable("The Physical Catalog is unavailable."));
    }
  }

  private static DataSourceDescriptor descriptor(
      String catalogName, String dataSourceName, DataSourceConnection connection) {
    return new DataSourceDescriptor(
        catalogName, dataSourceName, connection.connector(), connection.plainOptions());
  }

  /**
   * Performs one read-only unary call in serialized gRPC form.
   *
   * <p>This is the entry point for native consumers. The method name is the fully qualified gRPC
   * method name. Methods that could modify catalog state are refused with {@code
   * PERMISSION_DENIED}. A call that does not finish within the configured timeout returns {@code
   * DEADLINE_EXCEEDED}. This method never throws for call failures: every failure, including a
   * closed catalog, is returned as a serialized status.
   */
  public SerializedCallResult callSerialized(String fullMethodName, byte[] request) {
    if (!SERIALIZED_READ_METHODS.contains(fullMethodName)) {
      return failure(Status.Code.PERMISSION_DENIED);
    }
    try {
      var method = serializedMethods.computeIfAbsent(fullMethodName, PhysicalCatalog::byteMethod);
      var options =
          CallOptions.DEFAULT.withDeadlineAfter(
              serializedCallTimeout.toNanos(), TimeUnit.NANOSECONDS);
      return new SerializedCallResult.Response(
          ClientCalls.blockingUnaryCall(channel, method, options, request));
    } catch (StatusRuntimeException e) {
      // The redacting interceptor already reduced server failures to code and error code. Client
      // side failures, such as a closed channel, carry only a gRPC code and description.
      var status = StatusProto.fromThrowable(e);
      return new SerializedCallResult.Failure(
          status != null
              ? status.toByteArray()
              : statusOf(e.getStatus().getCode(), "").toByteArray());
    } catch (RuntimeException e) {
      return failure(Status.Code.INTERNAL);
    }
  }

  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) {
      return;
    }
    var failed = false;
    channel.shutdownNow();
    server.shutdownNow();
    serverExecutor.shutdownNow();
    try {
      if (!server.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
          || !channel.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        failed = true;
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      failed = true;
    }
    try {
      context.close();
    } catch (RuntimeException e) {
      failed = true;
    }
    if (failed) {
      throw new PhysicalCatalogException(
          new PhysicalCatalogError.ShutdownFailed("Could not close the Physical Catalog."));
    }
  }

  private static List<BindableService> services(ConfigurableApplicationContext context) {
    return List.of(
        context.getBean(CatalogServiceImpl.class),
        context.getBean(DataSourceServiceImpl.class),
        context.getBean(NamespaceServiceImpl.class),
        context.getBean(TableServiceImpl.class),
        context.getBean(HealthService.class));
  }

  static StandardEnvironment environment(PhysicalCatalogSettings settings) {
    Map<String, Object> properties = new HashMap<>();
    // Ignore application.properties files from the classpath and the working directory: the
    // embedded catalog is configured only by the application.
    properties.put(
        "spring.config.location", "optional:classpath:/scalardb-analytics-labs/physical-catalog/");
    properties.put("spring.main.banner-mode", "off");
    properties.put("spring.main.allow-bean-definition-overriding", "false");
    properties.put("logging.level.root", "OFF");
    properties.put("scalar.db.analytics.server.db.contact-points", settings.storeJdbcUrl());
    settings
        .storeUsername()
        .ifPresent(username -> properties.put("scalar.db.analytics.server.db.username", username));
    if (!settings.storePassword().isEmpty()) {
      properties.put("scalar.db.analytics.server.db.password", settings.storePassword().reveal());
    }
    var environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(new MapPropertySource("scalardbAnalyticsLabsPhysicalCatalog", properties));
    return environment;
  }

  private <T> T call(java.util.function.Supplier<T> operation) {
    try {
      return operation.get();
    } catch (StatusRuntimeException e) {
      throw new PhysicalCatalogException(toError(e));
    }
  }

  private static PhysicalCatalogError toError(StatusRuntimeException exception) {
    var errorCode = analyticsErrorCode(exception);
    if (errorCode == null) {
      return exception.getStatus().getCode() == Status.Code.UNAVAILABLE
          ? new PhysicalCatalogError.Unavailable("The Physical Catalog is unavailable.")
          : new PhysicalCatalogError.OperationFailed(
              "The Physical Catalog operation could not be completed.");
    }
    return toError(errorCode);
  }

  private static PhysicalCatalogError toError(AnalyticsErrorCode errorCode) {
    return switch (errorCode) {
      case CATALOG_ALREADY_EXISTS, DATA_SOURCE_ALREADY_EXISTS ->
          new PhysicalCatalogError.AlreadyExists("The catalog or data source already exists.");
      default -> {
        if (errorCode.isRetryable()) {
          yield new PhysicalCatalogError.Unavailable("The Physical Catalog store is unavailable.");
        }
        if (errorCode.isUserError()) {
          yield new PhysicalCatalogError.InvalidRequest(
              "The Physical Catalog rejected the request.");
        }
        yield new PhysicalCatalogError.OperationFailed(
            "The Physical Catalog operation could not be completed.");
      }
    };
  }

  private static @Nullable AnalyticsErrorCode analyticsErrorCode(StatusRuntimeException exception) {
    var status = StatusProto.fromThrowable(exception);
    if (status == null) {
      return null;
    }
    for (Any detail : status.getDetailsList()) {
      if (detail.is(AnalyticsError.class)) {
        try {
          var code = detail.unpack(AnalyticsError.class).getErrorCode();
          for (var candidate : AnalyticsErrorCode.values()) {
            if (candidate.getCode().equals(code)) {
              return candidate;
            }
          }
        } catch (InvalidProtocolBufferException e) {
          return null;
        }
      }
    }
    return null;
  }

  private static void requireName(String value, String name) {
    if (value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }

  private static SerializedCallResult failure(Status.Code code) {
    return new SerializedCallResult.Failure(statusOf(code, "").toByteArray());
  }

  private static com.google.rpc.Status statusOf(Status.Code code, String message) {
    return com.google.rpc.Status.newBuilder()
        .setCode(code.value())
        .setMessage(message.isEmpty() ? code.name() : message)
        .build();
  }

  private static MethodDescriptor<byte[], byte[]> byteMethod(String fullMethodName) {
    return MethodDescriptor.<byte[], byte[]>newBuilder()
        .setType(MethodDescriptor.MethodType.UNARY)
        .setFullMethodName(fullMethodName)
        .setRequestMarshaller(ByteMarshaller.INSTANCE)
        .setResponseMarshaller(ByteMarshaller.INSTANCE)
        .build();
  }

  private enum ByteMarshaller implements MethodDescriptor.Marshaller<byte[]> {
    INSTANCE;

    @Override
    public InputStream stream(byte[] value) {
      return new ByteArrayInputStream(value);
    }

    @Override
    public byte[] parse(InputStream stream) {
      try {
        return stream.readAllBytes();
      } catch (IOException e) {
        throw Status.INTERNAL.asRuntimeException();
      }
    }
  }
}
