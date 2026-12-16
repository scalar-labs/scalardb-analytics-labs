/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import java.util.List;
import org.junit.jupiter.api.Test;

/** A reader's reply is scored only when it is one of the offered choices. */
class ReaderQuestionTest {
  private static final ReaderQuestion QUESTION =
      new ReaderQuestion("Does it include tax?", List.of("Yes", "No", "Not stated"), 0);

  @Test
  void aReplyOfOneChoiceIsScored() {
    assertThat(QUESTION.ask(replying("A"), "tax included")).isInstanceOf(Outcome.Passed.class);
    assertThat(QUESTION.ask(replying(" (a) "), "tax included")).isInstanceOf(Outcome.Passed.class);
    assertThat(QUESTION.ask(replying("B."), "tax included")).isInstanceOf(Outcome.Failed.class);
  }

  @Test
  void anyOtherReplyHasNoAnswerInsteadOfBeingReadForALetter() {
    // Its first letter is the correct choice, A.
    assertThat(QUESTION.ask(replying("Answer: B"), "tax included"))
        .isInstanceOf(Outcome.NoAnswer.class);
    assertThat(QUESTION.ask(replying("D"), "tax included")).isInstanceOf(Outcome.NoAnswer.class);
    // An opening parenthesis needs its closing one.
    assertThat(QUESTION.ask(replying("(A"), "tax included")).isInstanceOf(Outcome.NoAnswer.class);
    assertThat(QUESTION.ask(replying("(A."), "tax included")).isInstanceOf(Outcome.NoAnswer.class);
  }

  private static LanguageModel replying(String reply) {
    return new LanguageModel() {
      @Override
      public JsonNode identity() {
        return JsonNodeFactory.instance.objectNode().put("adapter", "fake").put("model", "fake");
      }

      @Override
      public String complete(String instructions, String input, JsonNode answerSchema) {
        return reply;
      }
    };
  }
}
