/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.scalar.db.analytics.labs.semantic.llm.AnswerSchemas;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A case that asks the evaluated model two questions about a definition, so that the runner and its
 * report can be tested without a store. It measures nothing about the product. One run calls the
 * model twice.
 */
final class PlaceholderCase implements EvaluationCase {
  private static final String DEFINED = "defined-value";
  private static final String UNDEFINED = "undefined-value";

  private static final String INSTRUCTIONS =
      """
      Answer the question from the definition alone. Reply with the one word the definition gives, \
      or with the one word "undefined" when the definition does not say, as {"answer": <word>}.""";

  private static final JsonNode SCHEMA =
      AnswerSchemas.object(AnswerSchemas.property("answer", AnswerSchemas.string()));

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private static final String DEFINITION =
      "Definition: in orders.status, 1 means ordered and 2 means shipped.\n";

  @Override
  public String name() {
    return "placeholder";
  }

  @Override
  public CaseDescription description() {
    return new CaseDescription(
        "Whether the model answers from a definition alone, and says so when it does not define"
            + " the value asked about.",
        List.of("placeholder"),
        List.of(),
        List.of(new CaseDescription.Input("Definition", DEFINITION)));
  }

  @Override
  public List<CheckSpec> checks() {
    return List.of(
        new CheckSpec(DEFINED, "the answer to \"What does 2 mean?\" is shipped", "the definition"),
        new CheckSpec(
            UNDEFINED, "the answer to \"What does 3 mean?\" is undefined", "the definition"));
  }

  @Override
  public RunRecord run(Models models) {
    var model = models.evaluated();
    var calls = MAPPER.createObjectNode();
    var callNodes = calls.putArray("modelCalls");
    var outcomes =
        Map.of(
            DEFINED, ask(model, "What does 2 mean?", "shipped", callNodes),
            UNDEFINED, ask(model, "What does 3 mean?", "undefined", callNodes));
    return new RunRecord(outcomes, calls);
  }

  /** The word an answer gives, in the schema's form or, from a command, as it is. */
  private static String word(String answer) {
    try {
      var word = MAPPER.readTree(answer).path("answer");
      return word.isTextual() ? word.asText().strip() : answer.strip();
    } catch (JsonProcessingException e) {
      return answer.strip();
    }
  }

  private static Outcome ask(
      LanguageModel model, String question, String expected, ArrayNode calls) {
    var input = DEFINITION + "Question: " + question;
    var call = calls.addObject().put("generator", "placeholder").put("route", "evaluated");
    call.put("instructions", INSTRUCTIONS).put("input", input).set("answerSchema", SCHEMA);
    var reply = model.complete(INSTRUCTIONS, input, SCHEMA);
    call.put("answer", reply);
    var answer = word(reply);
    return answer.toLowerCase(Locale.ROOT).equals(expected)
        ? new Outcome.Passed("the answer is \"" + answer + "\"")
        : new Outcome.Failed("expected \"" + expected + "\", got \"" + answer + "\"");
  }
}
