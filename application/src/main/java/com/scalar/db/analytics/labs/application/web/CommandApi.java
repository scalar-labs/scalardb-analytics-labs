/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.web;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Maps the HTTP API's catalog reads and operations to CLI commands. A request names a command by
 * its path; its options come from the query string of a {@code GET} or the JSON object body of a
 * {@code POST}, each member {@code name} becoming {@code --name}. The command's envelope is the
 * response, unchanged.
 */
final class CommandApi {
  /** Options a request may not set: the workspace is the served one, and files are not read. */
  private static final Set<String> RESERVED = Set.of("workspace", "file", "help", "version");

  private static final Pattern OPTION = Pattern.compile("[a-z][a-z0-9-]*");

  /** How a route takes its input. */
  enum Input {
    /** Options from the query string. */
    QUERY,
    /** Options from the members of a JSON object body. */
    BODY_OPTIONS,
    /** The JSON body as the command's {@code --file -} input. */
    BODY_FILE
  }

  /**
   * One route.
   *
   * @param path the path, or its prefix when the command takes the rest of the path as its one
   *     positional argument
   * @param positional whether the rest of the path after {@code path/} is a positional argument
   * @param flags the options that take no value
   */
  record Route(
      String method,
      String path,
      List<String> command,
      boolean positional,
      Input input,
      Set<String> flags) {}

  static final List<Route> ROUTES =
      List.of(
          get("/api/sources", "source", "list"),
          positional("GET", "/api/sources", Input.QUERY, "source", "show"),
          get("/api/metadata", "metadata", "list"),
          get("/api/semantic/read", Set.of("recursive", "unconfirmed"), "semantic", "read"),
          get("/api/semantic/elements", "semantic", "elements"),
          get("/api/semantic/knowledge", Set.of("unconfirmed"), "semantic", "knowledge"),
          positional("GET", "/api/semantic/fact", Input.QUERY, "semantic", "fact"),
          get("/api/semantic/review", "semantic", "review"),
          get("/api/semantic/tasks", "semantic", "tasks"),
          get("/api/semantic/languages", "semantic", "languages"),
          post("/api/semantic/present", Input.BODY_OPTIONS, "semantic", "present"),
          post("/api/semantic/answer", Input.BODY_FILE, "semantic", "answer"),
          post("/api/semantic/select", Input.BODY_OPTIONS, "semantic", "select"),
          post("/api/semantic/feedback", Input.BODY_OPTIONS, "semantic", "feedback"),
          post("/api/semantic/translate", Input.BODY_OPTIONS, "semantic", "translate"),
          positional("POST", "/api/semantic/resume", Input.BODY_OPTIONS, "semantic", "resume"),
          post("/api/query", Input.BODY_OPTIONS, "query"));

  private final InProcessCli.Factory cli;

  CommandApi(InProcessCli.Factory cli) {
    this.cli = cli;
  }

  /** The route for a request, if any. */
  static Optional<Matched> match(String method, String path) {
    for (var route : ROUTES) {
      if (!route.method().equals(method)) {
        continue;
      }
      if (!route.positional() && path.equals(route.path())) {
        return Optional.of(new Matched(route, null));
      }
      if (route.positional() && path.startsWith(route.path() + "/")) {
        var argument = path.substring(route.path().length() + 1);
        if (!argument.isEmpty()) {
          return Optional.of(new Matched(route, argument));
        }
      }
    }
    return Optional.empty();
  }

  /** A route with the positional argument the path gave it. */
  record Matched(Route route, @Nullable String argument) {}

  /** What a command printed and how it exited. */
  record Result(int exitCode, String standardOutput, String standardError) {}

  /**
   * Runs the matched command.
   *
   * @param query the decoded query parameters, each with its values in order
   * @param body the JSON body of a {@code POST}, or null
   * @throws IllegalArgumentException for an option the request may not set
   */
  Result run(Matched matched, Map<String, List<String>> query, @Nullable JsonNode body) {
    var route = matched.route();
    var arguments = new ArrayList<>(route.command());
    byte[] input = new byte[0];
    switch (route.input()) {
      case QUERY ->
          query.forEach(
              (name, values) -> {
                option(name);
                for (var value : values) {
                  if (route.flags().contains(name)) {
                    if (value.isEmpty() || value.equals("true")) {
                      arguments.add("--" + name);
                    }
                  } else {
                    arguments.add(valued(name, value));
                  }
                }
              });
      case BODY_OPTIONS -> {
        if (body != null) {
          if (!body.isObject()) {
            throw new IllegalArgumentException("The body must be a JSON object.");
          }
          for (var member : body.properties()) {
            options(arguments, option(member.getKey()), member.getValue());
          }
        }
      }
      case BODY_FILE -> {
        if (body == null) {
          throw new IllegalArgumentException("The request needs a JSON body.");
        }
        arguments.add("--file=-");
        input = body.toString().getBytes(StandardCharsets.UTF_8);
      }
    }
    if (matched.argument() != null) {
      // After the end of options, so a path segment that looks like an option stays the argument.
      arguments.add("--");
      arguments.add(matched.argument());
    }
    var output = new ByteArrayOutputStream();
    var error = new ByteArrayOutputStream();
    try (var invocation =
        cli.open(
            new ByteArrayInputStream(input),
            new PrintStream(output, true, StandardCharsets.UTF_8),
            new PrintStream(error, true, StandardCharsets.UTF_8))) {
      var exitCode = invocation.execute(arguments.toArray(String[]::new));
      return new Result(
          exitCode,
          output.toString(StandardCharsets.UTF_8),
          error.toString(StandardCharsets.UTF_8));
    }
  }

  private static String option(String name) {
    if (!OPTION.matcher(name).matches() || RESERVED.contains(name)) {
      throw new IllegalArgumentException("The request may not set \"" + name + "\".");
    }
    return name;
  }

  private static void options(List<String> arguments, String name, JsonNode value) {
    if (value.isBoolean()) {
      if (value.booleanValue()) {
        arguments.add("--" + name);
      }
    } else if (value.isArray()) {
      for (var element : value) {
        options(arguments, name, element);
      }
    } else if (value.isTextual() || value.isNumber()) {
      arguments.add(valued(name, value.asText()));
    } else if (!value.isNull()) {
      throw new IllegalArgumentException("\"" + name + "\" must be text, a number, or a list.");
    }
  }

  /**
   * An option with its value in one argument, so a value that looks like an option, such as {@code
   * --workspace}, stays the value.
   */
  private static String valued(String name, String value) {
    return "--" + name + "=" + value;
  }

  private static Route get(String path, String... command) {
    return get(path, Set.of(), command);
  }

  private static Route get(String path, Set<String> flags, String... command) {
    return new Route("GET", path, List.of(command), false, Input.QUERY, flags);
  }

  private static Route post(String path, Input input, String... command) {
    return new Route("POST", path, List.of(command), false, input, Set.of());
  }

  private static Route positional(String method, String path, Input input, String... command) {
    return new Route(method, path, List.of(command), true, input, Set.of());
  }
}
