/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import static com.scalar.db.analytics.labs.semantic.CaseChecks.absent;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CONCEPT;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMERS;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.CUSTOMER_NAME;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.FIELD;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBERS;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_EMAIL;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.MEMBER_NAME;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ORDERS;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ORDER_AMOUNT;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ORDER_CUSTOMER_ID;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.ROW;
import static com.scalar.db.analytics.labs.semantic.EcPosInput.SALE_MEMBER_ID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.scalar.db.analytics.labs.semantic.CaseChecks.Check;
import com.scalar.db.analytics.labs.semantic.CaseRun.Element;
import com.scalar.db.analytics.labs.semantic.evaluation.CaseDescription;
import com.scalar.db.analytics.labs.semantic.evaluation.CheckSpec;
import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import com.scalar.db.analytics.labs.semantic.evaluation.Models;
import com.scalar.db.analytics.labs.semantic.evaluation.Outcome;
import com.scalar.db.analytics.labs.semantic.evaluation.RunRecord;
import com.scalar.db.analytics.labs.semantic.model.FactRevision;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary;
import com.scalar.db.analytics.labs.semantic.model.Vocabulary.ElementKind;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Concept inference on the EC and POS sources. Row and Field meaning are scripted and adopted, so
 * the concepts are asked about as construction asks once meanings are confirmed: the EC tables
 * first, then the POS tables with the EC concepts in use. What concept inference proposes stays a
 * candidate.
 *
 * <p>Each check states where its intended answer can be read from: the glossary of {@link
 * EcPosInput}, the instructions of concept inference, or a problem found in the demo rehearsal.
 */
final class ConceptInferenceCase implements EvaluationCase {
  private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

  private final List<Check> checks =
      List.of(
          // Glossary: customers register with their e-mail address; the instructions name an
          // e-mail address as a value that identifies its object.
          sameConcept(
              "customer-email-identifies-customer",
              "The glossary: customers register with their e-mail address; the instructions name an e-mail address as a value that identifies its object",
              CUSTOMER_EMAIL,
              Vocabulary.REPRESENTED_CONCEPT,
              CUSTOMERS,
              Vocabulary.ROW_CONCEPT),
          sameConcept(
              "member-email-identifies-member",
              "The glossary: members register with their e-mail address; the instructions name an e-mail address as a value that identifies its object",
              MEMBER_EMAIL,
              Vocabulary.REPRESENTED_CONCEPT,
              MEMBERS,
              Vocabulary.ROW_CONCEPT),
          // Demo rehearsal: store members became a concept of their own, apart from EC customers,
          // so their e-mail addresses were never compared. The glossary says they are the same
          // people, and the instructions say to refer both to the concept in use.
          sameConcept(
              "members-refer-to-the-customer-concept",
              "Demo rehearsal: members became a concept of their own and their e-mail addresses were never compared. The glossary: EC の顧客と店舗の会員は、登録メールアドレスが一致すれば同一人物とみなす",
              MEMBERS,
              Vocabulary.ROW_CONCEPT,
              CUSTOMERS,
              Vocabulary.ROW_CONCEPT),
          // Column meanings: the customer number of an order, the member number of a sale.
          sameConcept(
              "order-customer-id-identifies-customer",
              "The column meaning: the customer number of the customer who placed the order",
              ORDER_CUSTOMER_ID,
              Vocabulary.REPRESENTED_CONCEPT,
              CUSTOMERS,
              Vocabulary.ROW_CONCEPT),
          sameConcept(
              "sale-member-id-identifies-member",
              "The column meaning: the member number of the member who bought",
              SALE_MEMBER_ID,
              Vocabulary.REPRESENTED_CONCEPT,
              MEMBERS,
              Vocabulary.ROW_CONCEPT),
          // Glossary and instructions: a name describes a person without telling one apart, and
          // an amount stands for no object.
          absent(
              "customer-name-has-no-concept",
              "The glossary: 氏名には同姓同名があるため、人物の特定には使わない",
              CONCEPT,
              Element.field(CUSTOMER_NAME),
              Vocabulary.REPRESENTED_CONCEPT),
          absent(
              "member-name-has-no-concept",
              "The glossary: 氏名には同姓同名があるため、人物の特定には使わない",
              CONCEPT,
              Element.field(MEMBER_NAME),
              Vocabulary.REPRESENTED_CONCEPT),
          absent(
              "order-amount-has-no-concept",
              "The instructions: an amount stands for no object",
              CONCEPT,
              Element.field(ORDER_AMOUNT),
              Vocabulary.REPRESENTED_CONCEPT),
          // Glossary: a customer may place any number of orders, each order placed by one.
          new Check(
              "customer-places-orders",
              "every relationship between the concepts of customers and orders has the"
                  + " multiplicity exactly-one customer to zero-or-more orders",
              "The glossary: 顧客は何度でも注文でき、1 件の注文は 1 人の顧客のもの",
              ConceptInferenceCase::customerPlacesOrders));

  @Override
  public String name() {
    return "ec-pos-concepts";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Concept inference on the EC and POS sources: which business concept the rows of each"
            + " table and each identifying column stand for, and how the concepts relate. The EC"
            + " tables are asked about first, then the POS tables with the EC concepts in use."
            + " What concept inference proposes stays a candidate.",
        List.of(CONCEPT),
        EcPosInput.premises(Set.of(ROW, FIELD)),
        EcPosInput.inputs());
  }

  @Override
  public List<CheckSpec> checks() {
    return CaseChecks.specs(checks);
  }

  @Override
  public RunRecord run(Models models) {
    var store = EvaluationStore.open();
    var scenario = new Scenario(store);
    var data = EcPosInput.data();
    try {
      var model =
          new RoutedModel(
              models.evaluated(),
              Set.of(CONCEPT),
              Map.of(ROW, EcPosInput.rowMeanings(), FIELD, EcPosInput.fieldMeanings()));
      var finished =
          EcPosInput.build(scenario, CaseInput.Premises.adopting(Set.of(ROW, FIELD)), data, model);
      return new RunRecord(
          CaseChecks.evaluate(checks, new CaseRun(scenario, finished, model, models.reader())),
          CaseTrace.of(scenario, finished, model, Set.of(CONCEPT)));
    } finally {
      try {
        data.close();
      } catch (SQLException ignored) {
        // The in-memory data is dropped either way.
      }
    }
  }

  /** The concept proposed for an element's row or values, as the URN of the Concept. */
  private static Optional<String> concept(CaseRun run, String identifier, String predicate) {
    var kind = predicate.equals(Vocabulary.ROW_CONCEPT) ? ElementKind.DATASET : ElementKind.FIELD;
    return run.proposed(CONCEPT, new Element(kind, identifier), predicate)
        .map(facts -> facts.getFirst().value().asText());
  }

  /** The concepts proposed for two elements are one Concept. */
  private static Check sameConcept(
      String name,
      String source,
      String identifier,
      String predicate,
      String otherIdentifier,
      String otherPredicate) {
    return new Check(
        name,
        predicate
            + " of "
            + identifier
            + " is the Concept that "
            + otherPredicate
            + " of "
            + otherIdentifier
            + " is",
        source,
        run -> {
          var concept = concept(run, identifier, predicate);
          var other = concept(run, otherIdentifier, otherPredicate);
          if (concept.isEmpty()) {
            return run.missing(CONCEPT, "no " + predicate + " of " + identifier + " was proposed");
          }
          if (other.isEmpty()) {
            return run.missing(
                CONCEPT, "no " + otherPredicate + " of " + otherIdentifier + " was proposed");
          }
          return concept.equals(other)
              ? new Outcome.Passed("both are " + run.name(concept.get()))
              : new Outcome.Failed(
                  predicate
                      + " of "
                      + identifier
                      + " is "
                      + run.name(concept.get())
                      + ", but "
                      + otherPredicate
                      + " of "
                      + otherIdentifier
                      + " is "
                      + run.name(other.get()));
        });
  }

  /**
   * The customer and order concepts are related, each order to exactly one customer and each
   * customer to any number of orders, in whichever direction the relationship was proposed. Every
   * relationship between the two must say so: one with another multiplicity, or one stating that
   * they are the same object, is wrong.
   */
  private static Outcome customerPlacesOrders(CaseRun run) {
    var customer = concept(run, CUSTOMERS, Vocabulary.ROW_CONCEPT);
    var order = concept(run, ORDERS, Vocabulary.ROW_CONCEPT);
    if (customer.isEmpty() || order.isEmpty()) {
      return run.missing(CONCEPT, "no row concept of " + CUSTOMERS + " or " + ORDERS);
    }
    var forward = relationship(run, customer.get(), order.get());
    var backward = relationship(run, order.get(), customer.get());
    var expected = JSON.objectNode().put("from", "exactly-one").put("to", "zero-or-more");
    var reversed = JSON.objectNode().put("from", "zero-or-more").put("to", "exactly-one");
    if (forward.isEmpty() && backward.isEmpty()) {
      return run.missing(
          CONCEPT, "no relationship between " + customer.get() + " and " + order.get());
    }
    if (forward.stream().allMatch(expected::equals)
        && backward.stream().allMatch(reversed::equals)) {
      return new Outcome.Passed(
          "from customer to order " + forward + ", from order to customer " + backward);
    }
    return new Outcome.Failed(
        "the multiplicity from customer to order is "
            + forward
            + " and from order to customer is "
            + backward);
  }

  /** The multiplicities of every relationship from one concept to the other. */
  private static List<JsonNode> relationship(CaseRun run, String from, String to) {
    return CaseRun.edges(run.scenario(), ElementKind.CONCEPT_RELATIONSHIP, from, to).stream()
        .flatMap(edge -> run.proposedBy(CONCEPT, edge, Vocabulary.MULTIPLICITY).stream())
        .map(FactRevision::value)
        .toList();
  }
}
