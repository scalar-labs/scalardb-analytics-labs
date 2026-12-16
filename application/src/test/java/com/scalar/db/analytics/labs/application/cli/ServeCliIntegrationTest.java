/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.application.workspace.Workspace;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Serving the Web UI for a workspace with {@code serve}: its API returns the CLI's own envelopes,
 * runs the watching build, takes the semantics owner's answers, and runs agent sessions through an
 * agent adapter.
 */
@Testcontainers
class ServeCliIntegrationTest {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
  private static final String POSTGRES_PASSWORD = "pg-serve-" + UUID.randomUUID();
  private static final String STORE_PASSWORD = "store-" + UUID.randomUUID();
  private static final Duration PATIENCE = Duration.ofSeconds(120);

  /** As in the Semantic Catalog CLI test: infers that orders rows are events and asks about it. */
  private static final String INFERRING_ORDER_EVENTS =
      """
      input=$(cat)
      case "$input" in
        *"row meaning inference generator"*)
          printf '%s' '{"targets": [{"ref": "warehouse.public.orders", "values": {"row-kind": \
      {"value": "event", "basis": "the table is named orders"}}}]}' ;;
        *'"decision": "request-consent"'*)
          printf '%s' '{"decision": "request-consent", "reason": "only the name suggests it", \
      "reviewMaterial": {"question": "Is each row of orders one order placed?", "uncertain": \
      "whether rows are events", "evidenceFor": ["the table name"], "evidenceAgainst": [], \
      "suggestedAnswer": "consent", "suggestionReasons": ["the name"]}}' ;;
        *) printf '%s' '{"targets": []}' ;;
      esac
      """;

  /**
   * An agent host behind the command adapter: it echoes the message, reports one CLI call whose
   * output registered review presentation 7, and says where it worked.
   */
  private static final String AGENT =
      """
      message=$(cat)
      printf '%s\\n' "{\\"type\\": \\"text\\", \\"text\\": \\"heard: $message\\"}"
      printf '%s\\n' 'not an event'
      printf '%s\\n' '{"type": "operation", "id": "op-1", "tool": "Bash", "command": "scalardb-analytics semantic present --kind confirmation --fact urn:x"}'
      printf '%s\\n' '{"type": "operation-result", "id": "op-1", "failed": false, "output": "{\\"schema\\":\\"scalardb-analytics/review-presentation\\",\\"schemaVersion\\":\\"1\\",\\"presentation\\":7}"}'
      printf '%s\\n' "{\\"type\\": \\"text\\", \\"text\\": \\"workspace $SCALARDB_ANALYTICS_WORKSPACE\\"}"
      """;

  @Container
  private static final PostgreSQLContainer<?> STORE =
      new PostgreSQLContainer<>("postgres:16.4").withPassword(STORE_PASSWORD);

  @Container
  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16.4").withPassword(POSTGRES_PASSWORD);

  @TempDir Path temporaryDirectory;

  private final HttpClient http = HttpClient.newHttpClient();
  private Path workspace;
  private Map<String, String> environment;
  private ScalarDbAnalyticsCli server;
  private CompletableFuture<Integer> serving;
  private URI base;

  @BeforeAll
  static void prepareSource() throws SQLException {
    try (var connection =
            DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES_PASSWORD);
        var statement = connection.createStatement()) {
      statement.execute("CREATE TABLE orders (id INT PRIMARY KEY, customer_id INT, amount INT)");
      statement.execute("INSERT INTO orders VALUES (1, 10, 1000), (2, 11, 2500)");
    }
  }

  @BeforeEach
  void serveWorkspace() throws Exception {
    workspace = temporaryDirectory.resolve("workspace").toAbsolutePath();
    var catalogName = "catalog_" + UUID.randomUUID().toString().replace("-", "");
    environment = new HashMap<>();
    environment.put("STORE_PASSWORD", STORE_PASSWORD);
    environment.put("POSTGRES_PASSWORD", POSTGRES_PASSWORD);
    assertThat(
            execute(
                "workspace",
                "init",
                "--workspace",
                workspace.toString(),
                "--catalog",
                catalogName,
                "--store-jdbc-url",
                STORE.getJdbcUrl(),
                "--store-user",
                STORE.getUsername(),
                "--store-password-env",
                "STORE_PASSWORD"))
        .contains("\"schema\"");
    var model = temporaryDirectory.resolve("model.sh");
    Files.writeString(model, INFERRING_ORDER_EVENTS);
    var path = workspace.resolve(Workspace.CONFIG_FILE_NAME);
    var configuration = (ObjectNode) OBJECT_MAPPER.readTree(path.toFile());
    configuration
        .putObject("semanticCatalog")
        .putObject("languageModel")
        .put("adapter", "command")
        .put("command", "sh '" + model + "'")
        .put("model", "stub-model")
        .put("timeoutSeconds", 10);
    Files.writeString(path, OBJECT_MAPPER.writeValueAsString(configuration));
    execute(
        "source",
        "register",
        "--workspace",
        workspace.toString(),
        "--name",
        "warehouse",
        "--file",
        postgresSourceFile().toString());

    var agent = temporaryDirectory.resolve("agent.sh");
    Files.writeString(agent, AGENT);
    var output = new ByteArrayOutputStream();
    server =
        new ScalarDbAnalyticsCli(
            new ByteArrayInputStream(new byte[0]),
            new PrintStream(output, true, StandardCharsets.UTF_8),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            environment);
    serving =
        CompletableFuture.supplyAsync(
            () ->
                server.execute(
                    "serve",
                    "--workspace",
                    workspace.toString(),
                    "--port",
                    "0",
                    "--agent",
                    "command",
                    "--agent-command",
                    "sh '" + agent + "'"));
    var deadline = System.nanoTime() + PATIENCE.toNanos();
    while (output.size() == 0 && !serving.isDone() && System.nanoTime() < deadline) {
      Thread.sleep(50);
    }
    var started = OBJECT_MAPPER.readTree(output.toString(StandardCharsets.UTF_8));
    assertThat(started.get("schema").textValue()).isEqualTo("scalardb-analytics/serve");
    base = URI.create(started.get("url").textValue());
    assertThat(base.getHost()).isEqualTo("127.0.0.1");
  }

  @AfterEach
  void stop() throws Exception {
    assertThat(server.cancel()).isTrue();
    assertThat(serving.get()).isZero();
    server.close();
  }

  @Test
  void theOwnerReviewsWhatTheWatchingBuildLeftAndReadsTheSameEnvelopesAsTheCli() throws Exception {
    assertThat(post("/api/build/start", "{}").statusCode()).isEqualTo(202);
    var item = awaitReviewItem("row-kind");
    assertThat(post("/api/build/stop", "{}").statusCode()).isEqualTo(202);
    var build = get("/api/build");
    assertThat(build.body()).contains("scalardb-analytics/build-task-event");

    // The API's review is the CLI's review.
    var reviewed = json(get("/api/semantic/review"));
    var cli =
        OBJECT_MAPPER.readTree(execute("semantic", "review", "--workspace", workspace.toString()));
    assertThat(reviewed).isEqualTo(cli);

    var fact = item.get("fact").get("revision").get("fact").textValue();
    var presented =
        json(
            post(
                "/api/semantic/present",
                OBJECT_MAPPER.writeValueAsString(
                    Map.of(
                        "kind", "confirmation",
                        "fact", List.of(fact),
                        "context", "Shown on the Web UI review screen"))));
    var presentation = presented.get("presentation").longValue();
    var answered =
        post(
            "/api/semantic/answer",
            OBJECT_MAPPER.writeValueAsString(
                Map.of(
                    "answers",
                    List.of(
                        Map.of(
                            "fact",
                            fact,
                            "type",
                            "consent",
                            "wording",
                            "Yes, one row per order",
                            "presentation",
                            presentation)))));
    assertThat(answered.statusCode()).as(answered.body()).isEqualTo(200);
    assertThat(json(answered).get("outcomes").toString()).contains("CONFIRMED");

    var read =
        json(
            get(
                "/api/semantic/read?source=warehouse&namespace=public&table=orders&recursive=true"));
    assertThat(read.get("schema").textValue()).isEqualTo("scalardb-analytics/semantic-read");
    assertThat(read.toString()).contains(fact);
  }

  @Test
  void anAgentSessionStreamsTheTurnAndPointsAtThePresentationItRegistered() throws Exception {
    var workspaceInfo = json(get("/api/workspace"));
    assertThat(workspaceInfo.get("agent").get("adapter").textValue()).isEqualTo("command");

    var session = json(post("/api/agent/sessions", "{}")).get("session").textValue();
    assertThat(
            post("/api/agent/sessions/" + session + "/messages", "{\"text\": \"hello\"}")
                .statusCode())
        .isEqualTo(202);

    var events = new ArrayList<JsonNode>();
    var deadline = System.nanoTime() + PATIENCE.toNanos();
    while (events.stream().noneMatch(event -> event.get("type").textValue().equals("turn-end"))
        && System.nanoTime() < deadline) {
      var page =
          json(get("/api/agent/sessions/" + session + "/events?wait=5000&after=" + events.size()));
      page.get("events").forEach(events::add);
    }
    assertThat(events)
        .extracting(event -> event.get("type").textValue())
        .containsExactly(
            "user-message",
            "text",
            "operation",
            "operation-result",
            "presentation",
            "text",
            "turn-end");
    assertThat(events)
        .allSatisfy(
            event ->
                assertThat(event.get("schema").textValue())
                    .isEqualTo("scalardb-analytics/agent-event"));
    assertThat(events.get(1).get("text").textValue()).isEqualTo("heard: hello");
    assertThat(events.get(4).get("presentation").longValue()).isEqualTo(7);
    assertThat(events.get(5).get("text").textValue()).isEqualTo("workspace " + workspace);
    assertThat(events.get(6).get("outcome").textValue()).isEqualTo("completed");
    assertThat(events)
        .extracting(event -> event.get("sequence").longValue())
        .containsExactly(1L, 2L, 3L, 4L, 5L, 6L, 7L);
  }

  @Test
  void theApiServesThePageAndRefusesWhatALocalPageOfAnotherOriginCouldSend() throws Exception {
    var page = get("/");
    assertThat(page.statusCode()).isEqualTo(200);
    assertThat(page.body()).contains("<title>ScalarDB Analytics</title>");
    // No page of another site may frame the Web UI.
    assertThat(page.headers().firstValue("X-Frame-Options")).hasValue("DENY");

    // A form post from another page cannot send JSON without asking first.
    var form =
        http.send(
            HttpRequest.newBuilder(base.resolve("/api/semantic/feedback"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("content=x"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(form.statusCode()).isEqualTo(403);
    var otherOrigin =
        http.send(
            HttpRequest.newBuilder(base.resolve("/api/semantic/feedback"))
                .header("Content-Type", "application/json")
                .header("Origin", "http://example.com")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(otherOrigin.statusCode()).isEqualTo(403);

    // A page reached through another host name, as by DNS rebinding, is refused.
    try (var socket = new Socket(base.getHost(), base.getPort())) {
      socket
          .getOutputStream()
          .write(
              "GET /api/sources HTTP/1.1\r\nHost: attacker.example\r\nConnection: close\r\n\r\n"
                  .getBytes(StandardCharsets.US_ASCII));
      var response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      assertThat(response).startsWith("HTTP/1.1 421");
    }

    // A request cannot point a command at another workspace.
    var elsewhere = get("/api/semantic/tasks?workspace=" + encode("/tmp"));
    assertThat(elsewhere.statusCode()).isEqualTo(400);
    assertThat(json(elsewhere).get("code").textValue()).isEqualTo("INVALID_REQUEST");
    // Nor through a file of arguments, which a request names as a value or an argument.
    var arguments = temporaryDirectory.resolve("arguments");
    Files.writeString(arguments, "--workspace\n" + temporaryDirectory.resolve("elsewhere") + "\n");
    var named = get("/api/sources/" + encode("@" + arguments));
    // It stays the name of a source, not the options the file holds.
    assertThat(json(named).get("code").textValue()).isEqualTo("SOURCE_NOT_FOUND");

    // A classified failure keeps the CLI's error envelope.
    var missing = get("/api/semantic/tasks?task=999999");
    assertThat(missing.statusCode()).isEqualTo(404);
    assertThat(json(missing).get("code").textValue()).isEqualTo("NOT_FOUND");
  }

  private Path postgresSourceFile() throws Exception {
    var sourceFile = temporaryDirectory.resolve("warehouse.json");
    Files.writeString(
        sourceFile,
        """
        {"connector": "postgresql",
         "options": {"host": "%s", "port": %d, "database": "%s", "user": "%s",
                     "password": "%s"}}
        """
            .formatted(
                POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                POSTGRES.getDatabaseName(),
                POSTGRES.getUsername(),
                POSTGRES_PASSWORD));
    return sourceFile;
  }

  private JsonNode awaitReviewItem(String predicate) throws Exception {
    var deadline = System.nanoTime() + PATIENCE.toNanos();
    while (System.nanoTime() < deadline) {
      var review = json(get("/api/semantic/review"));
      for (var group : review.get("groups")) {
        for (var item : group.get("items")) {
          if (item.get("target").get("predicate").textValue().equals(predicate)) {
            return item;
          }
        }
      }
      Thread.sleep(500);
    }
    throw new AssertionError("No " + predicate + " item appeared for review");
  }

  private HttpResponse<String> get(String path) throws Exception {
    return http.send(
        HttpRequest.newBuilder(base.resolve(path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> post(String path, String body) throws Exception {
    return http.send(
        HttpRequest.newBuilder(base.resolve(path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private static JsonNode json(HttpResponse<String> response) throws Exception {
    return OBJECT_MAPPER.readTree(response.body());
  }

  private static String encode(String text) {
    return URLEncoder.encode(text, StandardCharsets.UTF_8);
  }

  private String execute(String... arguments) {
    var output = new ByteArrayOutputStream();
    try (var cli =
        new ScalarDbAnalyticsCli(
            new ByteArrayInputStream(new byte[0]),
            new PrintStream(output, true, StandardCharsets.UTF_8),
            new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
            environment)) {
      assertThat(cli.execute(arguments)).as(output.toString(StandardCharsets.UTF_8)).isZero();
    }
    return output.toString(StandardCharsets.UTF_8);
  }
}
