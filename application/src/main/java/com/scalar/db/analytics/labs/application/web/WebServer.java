/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scalar.db.analytics.labs.application.ApplicationFailure;
import com.scalar.db.analytics.labs.application.agent.AgentSessions;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The local workspace profile's HTTP server: the Web UI's static files and its JSON API, on the
 * loopback interface only. It is not a remote or multi-user server, so it trusts its caller as the
 * person running it, and it refuses requests that name another host or come from another origin.
 */
public final class WebServer implements AutoCloseable {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
  private static final String ASSETS = "/META-INF/scalardb-analytics/web/";
  // index.html, and the files the Web UI build puts in assets/ with a content hash in their names.
  private static final Pattern ASSET =
      Pattern.compile("(index\\.html|assets/[A-Za-z0-9_-]+\\.(js|css|svg|woff2))");
  private static final Pattern SESSION_PATH =
      Pattern.compile("/api/agent/sessions/([0-9a-f-]{36})/(messages|events|cancel)");
  private static final long LONGEST_EVENT_WAIT_MILLIS = 30_000;
  private static final int LARGEST_BODY = 4 * 1024 * 1024;

  private final HttpServer server;
  private final CommandApi commands;
  private final BuildWatch build;
  private final @Nullable AgentSessions agent;
  private final Path workspace;
  private final Set<String> hosts;

  private WebServer(
      HttpServer server, InProcessCli.Factory cli, @Nullable AgentSessions agent, Path workspace) {
    this.server = server;
    this.commands = new CommandApi(cli);
    this.build = new BuildWatch(cli);
    this.agent = agent;
    this.workspace = workspace;
    var port = server.getAddress().getPort();
    this.hosts = Set.of("127.0.0.1:" + port, "localhost:" + port);
    server.createContext("/", this::handle);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
  }

  /**
   * Starts serving on the loopback interface.
   *
   * @param port the port, or 0 for any free one
   * @param agent the agent sessions, or null when no agent is configured
   */
  public static WebServer start(
      int port, InProcessCli.Factory cli, @Nullable AgentSessions agent, Path workspace)
      throws IOException {
    var server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
    var web = new WebServer(server, cli, agent, workspace);
    server.start();
    return web;
  }

  /** The address the Web UI opens at. */
  public URI uri() {
    return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
  }

  @Override
  public void close() {
    build.stop();
    if (agent != null) {
      agent.close();
    }
    server.stop(0);
  }

  private void handle(HttpExchange exchange) throws IOException {
    // Not try-with-resources: its catch clauses run after the exchange is closed, too late to
    // send the error response.
    try {
      handleOpen(exchange);
    } finally {
      exchange.close();
    }
  }

  private void handleOpen(HttpExchange exchange) throws IOException {
    try {
      // Read the whole request first: a response sent before it would end the connection that the
      // client goes on to reuse.
      var body = exchange.getRequestBody().readNBytes(LARGEST_BODY + 1);
      if (body.length > LARGEST_BODY) {
        respond(exchange, 413, error("INVALID_REQUEST", "The request body is too large."));
        return;
      }
      // No page of another site may frame the Web UI and lure the owner into clicking it.
      exchange.getResponseHeaders().set("X-Frame-Options", "DENY");
      exchange.getResponseHeaders().set("Content-Security-Policy", "frame-ancestors 'none'");
      if (!hosts.contains(
          Objects.requireNonNullElse(exchange.getRequestHeaders().getFirst("Host"), ""))) {
        respond(exchange, 421, error("INVALID_REQUEST", "The request names another host."));
        return;
      }
      var path = exchange.getRequestURI().getRawPath();
      if (!path.startsWith("/api/")) {
        asset(exchange, path);
        return;
      }
      if (exchange.getRequestMethod().equals("POST") && !trustedWrite(exchange)) {
        respond(
            exchange,
            403,
            error("INVALID_REQUEST", "A write must be JSON from the Web UI's own origin."));
        return;
      }
      api(exchange, path, body);
    } catch (ApplicationFailure e) {
      respond(exchange, status(e.code()), error(e.code(), Objects.requireNonNull(e.getMessage())));
    } catch (IllegalArgumentException e) {
      respond(
          exchange,
          400,
          error("INVALID_REQUEST", Objects.requireNonNullElse(e.getMessage(), "Invalid request.")));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (RuntimeException e) {
      // An unclassified failure; the CLI would show it as a failed command, not a product error.
      respond(
          exchange,
          500,
          error("INTERNAL_ERROR", e.getClass().getSimpleName() + ": " + e.getMessage()));
    }
  }

  /** A write comes as JSON, which a page of another origin cannot send without asking first. */
  private boolean trustedWrite(HttpExchange exchange) {
    var type = exchange.getRequestHeaders().getFirst("Content-Type");
    if (type == null || !type.toLowerCase(java.util.Locale.ROOT).startsWith("application/json")) {
      return false;
    }
    var origin = exchange.getRequestHeaders().getFirst("Origin");
    return origin == null || hosts.stream().anyMatch(host -> origin.equals("http://" + host));
  }

  private void api(HttpExchange exchange, String path, byte[] body)
      throws IOException, InterruptedException {
    var method = exchange.getRequestMethod();
    var matched = CommandApi.match(method, decode(path));
    if (matched.isPresent()) {
      command(exchange, matched.get(), body);
      return;
    }
    switch (method + " " + path) {
      case "GET /api/workspace" -> respond(exchange, 200, workspace());
      case "GET /api/build" ->
          respond(exchange, 200, build.status(longParameter(exchange, "after", 0)));
      case "POST /api/build/start" -> {
        build.start();
        respond(exchange, 202, build.status(Long.MAX_VALUE));
      }
      case "POST /api/build/stop" -> {
        build.stop();
        respond(exchange, 202, build.status(Long.MAX_VALUE));
      }
      case "POST /api/agent/sessions" -> {
        var session = agent().create();
        respond(exchange, 201, envelope("agent-session", "session", session));
      }
      default -> agentSession(exchange, method, path, body);
    }
  }

  private void agentSession(HttpExchange exchange, String method, String path, byte[] body)
      throws IOException, InterruptedException {
    var matcher = SESSION_PATH.matcher(path);
    if (!matcher.matches()) {
      respond(exchange, 404, error("NOT_FOUND", "No API at " + method + " " + path + "."));
      return;
    }
    var session = matcher.group(1);
    switch (method + " " + matcher.group(2)) {
      case "POST messages" -> {
        var json = json(exchange, body);
        var text = json == null ? null : json.get("text");
        if (text == null || !text.isTextual()) {
          throw new IllegalArgumentException("The body needs the text property \"text\".");
        }
        agent().send(session, text.textValue());
        respond(exchange, 202, envelope("agent-message", "session", session));
      }
      case "POST cancel" -> {
        agent().cancel(session);
        respond(exchange, 202, envelope("agent-cancel", "session", session));
      }
      case "GET events" -> {
        var after = longParameter(exchange, "after", 0);
        var wait = Math.min(longParameter(exchange, "wait", 0), LONGEST_EVENT_WAIT_MILLIS);
        var events = agent().events(session, after, wait);
        respond(
            exchange,
            200,
            envelope(
                "agent-events",
                "session",
                session,
                "running",
                agent().running(session),
                "events",
                events));
      }
      default -> respond(exchange, 405, error("INVALID_REQUEST", "Method not allowed."));
    }
  }

  private void command(HttpExchange exchange, CommandApi.Matched matched, byte[] body)
      throws IOException {
    var result = commands.run(matched, query(exchange), json(exchange, body));
    var output = result.standardOutput().strip();
    if (result.exitCode() == 2 || output.isEmpty()) {
      var reason = result.standardError().strip().lines().findFirst().orElse("Invalid request.");
      respond(exchange, 400, error("INVALID_REQUEST", reason));
      return;
    }
    var lines = output.lines().toList();
    var last = OBJECT_MAPPER.readTree(lines.getLast());
    var status = result.exitCode() == 0 ? 200 : status(last.path("code").asText());
    send(exchange, status, lines.getLast());
  }

  private Map<String, @Nullable Object> workspace() {
    var agentIdentity = agent == null ? null : agent.identity();
    return envelope("web-workspace", "workspace", workspace.toString(), "agent", agentIdentity);
  }

  private AgentSessions agent() {
    if (agent == null) {
      throw new ApplicationFailure(
          "AGENT_NOT_CONFIGURED", "No agent is configured; start serve with --agent.");
    }
    return agent;
  }

  private static int status(String code) {
    return switch (code) {
      case "INVALID_REQUEST" -> 400;
      case "NOT_FOUND" -> 404;
      case "SEMANTIC_CATALOG_UNAVAILABLE", "UNAVAILABLE", "DATA_SOURCE_UNREACHABLE" -> 503;
      case "AGENT_NOT_CONFIGURED" -> 501;
      default -> 409;
    };
  }

  private void asset(HttpExchange exchange, String path) throws IOException {
    var name = path.equals("/") ? "index.html" : path.substring(1);
    var matcher = ASSET.matcher(name);
    try (var stream =
        matcher.matches() ? WebServer.class.getResourceAsStream(ASSETS + name) : null) {
      if (stream == null || !exchange.getRequestMethod().equals("GET")) {
        respond(exchange, 404, error("NOT_FOUND", "Not found."));
        return;
      }
      var extension = name.substring(name.lastIndexOf('.') + 1);
      var type =
          switch (extension) {
            case "html" -> "text/html; charset=utf-8";
            case "js" -> "text/javascript; charset=utf-8";
            case "css" -> "text/css; charset=utf-8";
            case "woff2" -> "font/woff2";
            default -> "image/svg+xml";
          };
      var bytes = stream.readAllBytes();
      exchange.getResponseHeaders().set("Content-Type", type);
      // A hashed asset never changes; the page is revalidated so it names the current ones.
      exchange
          .getResponseHeaders()
          .set(
              "Cache-Control",
              name.startsWith("assets/") ? "public, max-age=31536000, immutable" : "no-cache");
      exchange.sendResponseHeaders(200, bytes.length);
      exchange.getResponseBody().write(bytes);
    }
  }

  /** The JSON body of a {@code POST}, or null for another method or an empty body. */
  private static @Nullable JsonNode json(HttpExchange exchange, byte[] body) throws IOException {
    if (!exchange.getRequestMethod().equals("POST") || body.length == 0) {
      return null;
    }
    try {
      return OBJECT_MAPPER.readTree(body);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("The body is not JSON.");
    }
  }

  private static Map<String, List<String>> query(HttpExchange exchange) {
    var parameters = new LinkedHashMap<String, List<String>>();
    var raw = exchange.getRequestURI().getRawQuery();
    if (raw == null || raw.isEmpty()) {
      return parameters;
    }
    for (var pair : raw.split("&")) {
      if (pair.isEmpty()) {
        continue;
      }
      var separator = pair.indexOf('=');
      var name = decode(separator < 0 ? pair : pair.substring(0, separator));
      var value = separator < 0 ? "" : decode(pair.substring(separator + 1));
      parameters.computeIfAbsent(name, ignored -> new java.util.ArrayList<>()).add(value);
    }
    return parameters;
  }

  private static long longParameter(HttpExchange exchange, String name, long otherwise) {
    var values = query(exchange).get(name);
    if (values == null || values.isEmpty()) {
      return otherwise;
    }
    try {
      return Long.parseLong(values.getLast());
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("\"" + name + "\" must be a number.");
    }
  }

  private static String decode(String text) {
    return URLDecoder.decode(text, StandardCharsets.UTF_8);
  }

  private static Map<String, @Nullable Object> envelope(String schema, @Nullable Object... fields) {
    var output = new LinkedHashMap<String, @Nullable Object>();
    output.put("schema", "scalardb-analytics/" + schema);
    output.put("schemaVersion", "1");
    for (var index = 0; index < fields.length; index += 2) {
      output.put((String) fields[index], fields[index + 1]);
    }
    return output;
  }

  private static Map<String, Object> error(String code, String message) {
    var output = new LinkedHashMap<String, Object>();
    output.put("schema", "scalardb-analytics/error");
    output.put("schemaVersion", "1");
    output.put("executionId", UUID.randomUUID().toString());
    output.put("code", code);
    output.put("message", message);
    return output;
  }

  private static void respond(HttpExchange exchange, int status, Object body) throws IOException {
    send(exchange, status, OBJECT_MAPPER.writeValueAsString(body));
  }

  private static void send(HttpExchange exchange, int status, String json) throws IOException {
    var bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
  }
}
