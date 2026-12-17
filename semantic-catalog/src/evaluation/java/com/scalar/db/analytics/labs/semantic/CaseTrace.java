/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.semantic.model.BuildTask;
import com.scalar.db.analytics.labs.semantic.model.Check;
import com.scalar.db.analytics.labs.semantic.model.ElementIdentity;
import com.scalar.db.analytics.labs.semantic.model.LogRecord;
import com.scalar.db.analytics.labs.semantic.model.Ref;
import com.scalar.db.analytics.labs.semantic.model.Urns;
import com.scalar.db.analytics.labs.semantic.storage.JdbcStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * What happened in one run of a case, as its report shows it: the calls to the model, the build
 * tasks, and every Fact the run's domain holds, read from the domain's log with what supports each
 * and every decision on it.
 */
final class CaseTrace {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  private static @Nullable JdbcStore log;

  private CaseTrace() {}

  /**
   * The trace of a run.
   *
   * @param evaluated the Generators whose Facts the case evaluates, which the report marks
   */
  static JsonNode of(
      Scenario s, List<BuildTask> finished, RoutedModel model, Set<String> evaluated) {
    var trace = JSON.objectNode();
    trace.set("modelCalls", model.calls());
    var tasks = trace.putArray("buildTasks");
    for (var task : finished) {
      tasks.add(task(task));
    }
    var facts = trace.putArray("facts");
    facts(s).stream()
        .sorted(
            (one, other) ->
                Boolean.compare(
                    evaluated.contains(other.path("proposedBy").asText()),
                    evaluated.contains(one.path("proposedBy").asText())))
        .forEach(
            fact ->
                facts.add(
                    fact.put("evaluated", evaluated.contains(fact.path("proposedBy").asText()))));
    return trace;
  }

  private static ObjectNode task(BuildTask task) {
    var node = JSON.objectNode().put("number", task.number());
    node.put(
        "work",
        task.work() instanceof BuildTask.Work.GeneratorRun run
            ? run.generator()
            : task.work().getClass().getSimpleName());
    var notes = node.putArray("notes");
    switch (task.status()) {
      case BuildTask.Status.Succeeded succeeded -> {
        node.put("status", "succeeded");
        if (succeeded.result() instanceof BuildTask.Result.Generated generated) {
          generated.missingInputs().forEach(notes::add);
        }
      }
      case BuildTask.Status.Failed failed -> {
        node.put("status", "failed");
        notes.add(failed.reason());
      }
      default ->
          node.put("status", task.status().getClass().getSimpleName().toLowerCase(Locale.ROOT));
    }
    return node;
  }

  // Facts, from the log

  private static synchronized JdbcStore log() {
    if (log == null) {
      var settings = TestStore.settings();
      log = JdbcStore.open(settings.jdbcUrl(), settings.username(), settings.password(), 2);
    }
    return log;
  }

  /** What the trace knows of one Fact while it reads the log. */
  private static final class FactEntry {
    final ObjectNode node;
    final List<String> checks = new ArrayList<>();
    final List<String> decisions = new ArrayList<>();

    FactEntry(ObjectNode node) {
      this.node = node;
    }
  }

  private static List<ObjectNode> facts(Scenario s) {
    var records = log().read(transaction -> transaction.logRecords(s.domain));
    var elements = new LinkedHashMap<String, String>();
    var addresses = new LinkedHashMap<String, String[]>();
    var facts = new LinkedHashMap<String, FactEntry>();
    // What each decision recorded said, by its log record, for a rejection that follows one.
    var events = new HashMap<String, String>();
    for (var positioned : records) {
      switch (positioned.record()) {
        case LogRecord.Element element when element.urn() != null ->
            elements.put(element.urn(), describe(s, element.urn(), element.identity(), elements));
        case LogRecord.FactAddress address when address.urn() != null ->
            addresses.put(
                address.urn(), new String[] {urn(address.element()), address.predicate()});
        case LogRecord.Fact fact when fact.urn() != null -> {
          var at = addresses.getOrDefault(urn(fact.address()), new String[] {"?", "?"});
          var node = JSON.objectNode();
          node.put("fact", fact.urn());
          node.put("element", elements.getOrDefault(at[0], shortened(s, at[0])));
          node.put("predicate", withoutPrefix(s, at[1]));
          node.set("value", readable(s, fact.value(), elements));
          facts.put(fact.urn(), new FactEntry(node));
        }
        case LogRecord.Accept accept -> {
          var entry = facts.get(urn(accept.fact()));
          if (entry != null) {
            var generator = accept.provenance().path("generator").asText();
            if (!entry.node.has("proposedBy")) {
              entry.node.put("proposedBy", generator);
            }
            for (var check : accept.checks()) {
              entry.checks.add(check(generator, check));
            }
          }
        }
        case LogRecord.EvaluatePolicy policy -> {
          var text = "policy: " + name(policy.result()) + ": " + policy.reason();
          events.put(Urns.logRecord(s.domain, positioned.position()), text);
          var entry = facts.get(urn(policy.fact()));
          if (entry != null) {
            entry.decisions.add(text);
          }
        }
        case LogRecord.Answer answer -> {
          var text =
              answer.decidedBy() + ": " + name(answer.answerType()) + ": " + answer.wording();
          events.put(Urns.logRecord(s.domain, positioned.position()), text);
          var entry = facts.get(urn(answer.fact()));
          if (entry != null) {
            entry.decisions.add(text);
          }
        }
        case LogRecord.Confirm confirm -> {
          var entry = facts.get(urn(confirm.fact()));
          if (entry != null) {
            entry.decisions.add("confirmed by " + name(confirm.path()));
          }
        }
        case LogRecord.Reject reject -> {
          var entry = facts.get(urn(reject.fact()));
          if (entry != null) {
            entry.decisions.add("rejected: " + basis(s, reject.basis(), events));
          }
        }
        case LogRecord.Retire retire -> {
          var entry = facts.get(urn(retire.fact()));
          if (entry != null) {
            entry.decisions.add("retired: " + basis(s, retire.basis(), events));
          }
        }
        case LogRecord.ProposeRetire proposal -> {
          var entry = facts.get(urn(proposal.fact()));
          if (entry != null) {
            var generator = proposal.provenance().path("generator").asText();
            entry.decisions.add(
                "retirement proposed by " + generator + ": " + name(proposal.reason()));
            for (var check : proposal.checks()) {
              entry.checks.add("against it: " + check(generator, check));
            }
          }
        }
        default -> {}
      }
    }
    var result = new ArrayList<ObjectNode>();
    for (var entry : facts.values()) {
      var urn = entry.node.path("fact").asText();
      entry.node.put(
          "state",
          s.latest(snapshot -> snapshot.factState(urn))
              .map(CaseTrace::name)
              .orElse("not accepted"));
      var checks = entry.node.putArray("checks");
      entry.checks.forEach(check -> checks.add(withoutPrefix(s, check)));
      var decisions = entry.node.putArray("decisions");
      entry.decisions.forEach(decision -> decisions.add(withoutPrefix(s, decision)));
      result.add(entry.node);
    }
    return result;
  }

  /** Why a Fact was rejected or retired: a decision on it, or a premise that went away. */
  private static String basis(Scenario s, LogRecord.Basis basis, Map<String, String> events) {
    return switch (basis) {
      case LogRecord.Basis.Event event ->
          events.getOrDefault(urn(event.logRecord()), shortened(s, urn(event.logRecord())));
      case LogRecord.Basis.Cascade cascade ->
          "its premise " + shortened(s, urn(cascade.fact())) + " was rejected or retired";
    };
  }

  /** An enum constant as the catalog's vocabulary writes it, such as machine-judgement. */
  private static String name(Enum<?> constant) {
    return constant.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  private static String check(String generator, Check check) {
    var text = new StringBuilder();
    text.append(name(check.method())).append(" ").append(name(check.result()));
    if (!check.details().isEmpty()) {
      text.append(": ").append(check.details());
    }
    text.append(" (").append(generator).append(")");
    return text.toString();
  }

  /** An element as the report names it: its kind and identifier, with what else identifies it. */
  private static String describe(
      Scenario s, String urn, ElementIdentity identity, Map<String, String> elements) {
    var name = shortened(s, urn);
    return switch (identity) {
      case ElementIdentity.ConceptRelationship relationship ->
          name + " (" + relationship.relationshipKind() + ")";
      case ElementIdentity.IdentifierCorrespondence correspondence ->
          name
              + " ["
              + correspondence.condition().hops().stream()
                  .flatMap(hop -> hop.pairs().stream())
                  .map(
                      pair ->
                          steps(pair.from().normalization())
                              + " = "
                              + steps(pair.to().normalization()))
                  .collect(Collectors.joining("; "))
              + "]";
      default -> name;
    };
  }

  private static String steps(List<?> steps) {
    return steps.isEmpty()
        ? "as stored"
        : steps.stream()
            .map(step -> step.toString().toLowerCase(Locale.ROOT).replace('_', '-'))
            .collect(Collectors.joining(", "));
  }

  /** A value with every URN of an element replaced by the element's name. */
  private static JsonNode readable(Scenario s, JsonNode value, Map<String, String> elements) {
    if (value.isTextual() && value.asText().startsWith("urn:")) {
      return JSON.textNode(elements.getOrDefault(value.asText(), shortened(s, value.asText())));
    }
    return value;
  }

  /** Text with the prefix every URN of the run's domain shares removed wherever it occurs. */
  private static String withoutPrefix(Scenario s, String text) {
    return text.replace("urn:scalardb:analytics:" + s.domain + ":", "");
  }

  /** A URN without the prefix every URN of the run's domain shares. */
  private static String shortened(Scenario s, String urn) {
    var prefix = "urn:scalardb:analytics:" + s.domain + ":";
    return urn.startsWith(prefix) ? urn.substring(prefix.length()) : urn;
  }

  private static String urn(Ref ref) {
    return ref.urnValue();
  }
}
