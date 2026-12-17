/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import com.scalar.db.analytics.labs.semantic.model.BuildTask;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import com.scalar.db.analytics.labs.semantic.model.Urns;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ElementKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * What one run of a case recorded: the build tasks it ran, in the order they finished, and the
 * model that answered them.
 */
record CaseRun(
    Scenario scenario, List<BuildTask> finished, RoutedModel model, LanguageModel reader) {
  CaseRun {
    finished = List.copyOf(finished);
  }

  /** An element by its identifier, resolved against the run's domain. */
  record Element(ElementKind kind, String identifier) {
    static Element dataset(String table) {
      return new Element(ElementKind.DATASET, table);
    }

    static Element field(String column) {
      return new Element(ElementKind.FIELD, column);
    }
  }

  /** A URN of the run's domain without the prefix they all share, as a report names it. */
  String name(String urn) {
    var prefix = "urn:scalardb:analytics:" + scenario.domain + ":";
    return urn.startsWith(prefix) ? urn.substring(prefix.length()) : urn;
  }

  String urn(Element element) {
    return EcPosSample.element(scenario, element.kind(), element.identifier());
  }

  /** The identifier correspondences from one Field to another, whatever their normalization. */
  List<String> correspondences(String from, String to) {
    return correspondences(scenario, from, to);
  }

  static List<String> correspondences(Scenario s, String from, String to) {
    return edges(
        s,
        ElementKind.IDENTIFIER_CORRESPONDENCE,
        EcPosSample.element(s, ElementKind.FIELD, from),
        EcPosSample.element(s, ElementKind.FIELD, to));
  }

  /**
   * The edges of a kind from one element to another that have an existence Fact. Edges between the
   * same ends that differ in what identifies them otherwise, such as a correspondence's
   * normalization or a concept relationship's kind, get the URN with a sequence number appended.
   */
  static List<String> edges(Scenario s, ElementKind kind, String from, String to) {
    var base = Urns.edge(s.domain, kind, List.of(from), List.of(to));
    var found = new ArrayList<String>();
    if (!EcPosSample.facts(s, base, Vocabulary.EXISTENCE).isEmpty()) {
      found.add(base);
    }
    // Sequence numbers are taken in order from 2, so the first one without an edge ends them.
    for (var number = 2; ; number++) {
      var numbered = Urns.numbered(base, number);
      if (EcPosSample.facts(s, numbered, Vocabulary.EXISTENCE).isEmpty()) {
        return found;
      }
      found.add(numbered);
    }
  }

  /** Whether the Generator ran at all. */
  boolean ran(String generator) {
    return finished.stream().anyMatch(task -> runs(task, generator));
  }

  /** Why the Generator's run failed, if it did; a run that never started counts as failed. */
  Optional<String> failure(String generator) {
    if (!ran(generator)) {
      return Optional.of("it did not run");
    }
    return finished.stream()
        .filter(task -> runs(task, generator))
        .map(BuildTask::status)
        .filter(BuildTask.Status.Failed.class::isInstance)
        .map(status -> ((BuildTask.Status.Failed) status).reason())
        .findFirst()
        .map(
            reason ->
                model
                    .lastAnswer(generator)
                    .map(answer -> reason + "; the model's last answer: " + answer)
                    .orElse(reason));
  }

  /**
   * Whether a failure of the Generator says something about its answers: it does when the model
   * answered at all, and not when it could not be reached.
   */
  Outcome failed(String generator, String reason) {
    return model.lastAnswer(generator).isPresent()
        ? new Outcome.Failed(generator + " failed: " + reason)
        : new Outcome.NoAnswer(generator + " failed: " + reason);
  }

  private static boolean runs(BuildTask task, String generator) {
    return task.work() instanceof BuildTask.Work.GeneratorRun run
        && run.generator().equals(generator);
  }

  List<FactRevision> facts(Element element, String predicate) {
    return facts(urn(element), predicate);
  }

  /** The latest revision of each Fact at an element's Fact Address of a predicate. */
  List<FactRevision> facts(String element, String predicate) {
    return EcPosSample.facts(scenario, element, predicate);
  }

  /**
   * The latest revision of each Fact at the address that the Generator proposed. A Fact is found by
   * the commits of the Generator's runs, since a later acceptance by another Generator, such as a
   * data check adding its result, replaces the provenance its latest revision gives.
   */
  List<FactRevision> proposedBy(String generator, String element, String predicate) {
    var commits =
        finished.stream()
            .filter(task -> runs(task, generator))
            .map(BuildTask::status)
            .filter(BuildTask.Status.Succeeded.class::isInstance)
            .map(status -> ((BuildTask.Status.Succeeded) status).result())
            .filter(BuildTask.Result.Generated.class::isInstance)
            .map(result -> ((BuildTask.Result.Generated) result).commit())
            .filter(Objects::nonNull)
            .toList();
    return facts(element, predicate).stream()
        .filter(fact -> commits.stream().anyMatch(commit -> acceptedAt(generator, fact, commit)))
        .toList();
  }

  /** Whether the Generator accepted the Fact at the commit. */
  private boolean acceptedAt(String generator, FactRevision fact, long commit) {
    return scenario
        .at(commit, snapshot -> snapshot.latestRevision(fact.fact()))
        .filter(
            revision ->
                revision.event().commit() == commit
                    && revision.provenance().path("generator").asText().equals(generator))
        .isPresent();
  }

  /** The Facts proposed at the address; empty when there are none or the Generator failed. */
  Optional<List<FactRevision>> proposed(String generator, Element element, String predicate) {
    if (failure(generator).isPresent()) {
      return Optional.empty();
    }
    var facts = facts(element, predicate);
    return facts.isEmpty() ? Optional.empty() : Optional.of(facts);
  }

  /** No answer when the Generator failed; a failure when it ran and proposed nothing here. */
  Outcome missing(String generator, Element element, String predicate) {
    return missing(generator, "no " + predicate + " of " + element.identifier() + " was proposed");
  }

  /** No answer when the Generator failed; otherwise a failure for the reason given. */
  Outcome missing(String generator, String reason) {
    return failure(generator)
        .<Outcome>map(failure -> new Outcome.NoAnswer(generator + " failed: " + failure))
        .orElseGet(() -> new Outcome.Failed(reason));
  }
}
