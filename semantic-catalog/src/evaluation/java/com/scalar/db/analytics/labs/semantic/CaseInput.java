/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scalar.db.analytics.labs.semantic.TableMetadataObservation.Read;
import com.scalar.db.analytics.labs.semantic.TableMetadataObservation.SourceMetadata;
import com.scalar.db.analytics.labs.semantic.policy.PolicyEvaluationModel;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/** How the cases register their input, and the policy evaluation they run under. */
final class CaseInput {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
  private static final AtomicLong VERSIONS = new AtomicLong();

  private CaseInput() {}

  static ObjectNode column(String name, String kind, boolean nullable) {
    return JSON.objectNode()
        .put("name", name)
        .put("nullable", nullable)
        .put("dataSourceType", kind)
        .set("analyticsType", JSON.objectNode().put("kind", kind));
  }

  /**
   * A table a case registers.
   *
   * @param identifier its name, {@code <catalog>.<schema>.<table>}
   * @param key the column of its primary key
   */
  record Table(String identifier, String comment, String key, List<ObjectNode> columns) {
    Table(String identifier, String comment, String key, ObjectNode... columns) {
      this(identifier, comment, key, List.of(columns));
    }

    void register(Scenario s) {
      CaseInput.register(s, identifier, comment, key, columns.toArray(ObjectNode[]::new));
    }
  }

  /** The tables as a report shows them: each with its comment, columns, and primary key. */
  static String describe(List<Table> tables) {
    var text = new StringBuilder();
    for (var table : tables) {
      text.append(table.identifier()).append("  -- ").append(table.comment()).append('\n');
      for (var column : table.columns()) {
        var name = column.path("name").asText();
        text.append("  ")
            .append(name)
            .append(' ')
            .append(column.path("dataSourceType").asText())
            .append(column.path("nullable").asBoolean() ? "" : " not null")
            .append(name.equals(table.key()) ? " primary key" : "")
            .append('\n');
      }
    }
    return text.toString();
  }

  /**
   * Registers a table, named {@code <catalog>.<schema>.<table>}, with its primary key and comment,
   * as the PostgreSQL connector reads them.
   */
  static void register(
      Scenario s, String identifier, String comment, String key, ObjectNode... columns) {
    var parts = identifier.split("\\.");
    var metadata = JSON.objectNode();
    metadata.putArray("table").add(parts[1]).add(parts[2]);
    metadata.put("kind", "table");
    var array = metadata.putArray("columns");
    for (var index = 0; index < columns.length; index++) {
      array.add(columns[index].put("ordinal", index + 1));
    }
    metadata.put("columnsMayBeHidden", false);
    var primaryKey =
        metadata
            .putObject("constraints")
            .put("state", "value")
            .putArray("value")
            .addObject()
            .put("kind", "primary-key")
            .put("name", parts[2] + "_pkey")
            .put("enforced", true);
    primaryKey.putArray("columns").add(key);
    var version = VERSIONS.incrementAndGet();
    s.store.registerTableMetadata(
        s.domain,
        "app",
        new TableMetadataObservation(
            identifier,
            Optional.of(Scenario.table(identifier)),
            version,
            new Read(
                true,
                metadata,
                new SourceMetadata(
                    "postgresql", JSON.objectNode().put("comment", comment).set("table", metadata)),
                Scenario.SCHEMA,
                Instant.parse("2026-11-16T00:00:00Z")),
            JSON.objectNode(),
            "digest-" + version));
  }

  /**
   * A policy evaluation that adopts the candidates of the Generators a case takes as given, so the
   * Facts the evaluated Generators need are confirmed, and asks for consent on every other
   * candidate, so what the evaluated Generators proposed stays as proposed.
   */
  static final class Premises implements PolicyEvaluationModel {
    private final String name;
    private final Predicate<String> adopts;

    private Premises(String name, Predicate<String> adopts) {
      this.name = name;
      this.adopts = adopts;
    }

    /** Adopts the candidates of these Generators and asks for consent on the others. */
    static Premises adopting(Set<String> generators) {
      var adopted = Set.copyOf(generators);
      return new Premises("adopting-premises", adopted::contains);
    }

    /** Adopts every candidate, as a policy that needs no judgement from a person would. */
    static Premises adoptingAll() {
      return new Premises("adopting-all", generator -> true);
    }

    @Override
    public JsonNode version() {
      return JSON.objectNode().put("model", name);
    }

    @Override
    public Decision evaluate(Subject subject) {
      if (subject instanceof Subject.Confirmation confirmation
          && adopts.test(confirmation.fact().revision().provenance().path("generator").asText())) {
        return new Decision.Adopt("a premise of the evaluation");
      }
      return new Decision.RequestConsent("an evaluation", JSON.objectNode());
    }
  }
}
