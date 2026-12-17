/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.scalar.db.analytics.labs.semantic.llm.AnswerSchemas;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;
import com.scalar.db.analytics.labs.semantic.llm.LanguageModelException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A question with a known answer that a reader given only a proposed value must answer, so that a
 * free-text value is judged by what a reader takes from it rather than by its wording. The reader
 * chooses among fixed choices, so its answer is scored without judgement.
 *
 * @param question what the reader is asked
 * @param choices the answers offered, one of them correct
 * @param correct the index of the correct choice
 */
public record ReaderQuestion(String question, List<String> choices, int correct) {
  private static final String INSTRUCTIONS =
      """
      You read one statement from a data catalog and answer a question about the data it \
      describes. Use only the statement. Answer with {"choice": <the letter of one choice>}.""";

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  /** One choice letter, alone or as "B)", "(B)", or "B.". */
  private static final Pattern CHOICE = Pattern.compile("\\(([A-Za-z])\\)|([A-Za-z])[).]?");

  public ReaderQuestion {
    choices = List.copyOf(choices);
    Objects.checkIndex(correct, choices.size());
  }

  /** What the check expects: the reader's correct answer to the question. */
  public String expected() {
    return "a reader given only the value answers \""
        + question
        + "\" with "
        + letter(correct)
        + ") "
        + choices.get(correct)
        + ", among "
        + String.join(" / ", choices);
  }

  /** Asks the reader, given only the statement. */
  public Outcome ask(LanguageModel reader, String statement) {
    var input = new StringBuilder("Statement: ").append(statement).append("\n\n");
    input.append("Question: ").append(question).append('\n');
    for (var index = 0; index < choices.size(); index++) {
      input.append(letter(index)).append(") ").append(choices.get(index)).append('\n');
    }
    String answer;
    try {
      answer = chosenLetter(reader.complete(INSTRUCTIONS, input.toString(), schema())).strip();
    } catch (LanguageModelException e) {
      return new Outcome.NoAnswer("the reader gave no answer: " + e.getMessage());
    }
    // Only a reply that is one offered letter is scored; reading a letter out of prose could
    // take "Answer: B" for "A".
    var matcher = CHOICE.matcher(answer);
    var chosen =
        !matcher.matches()
            ? ""
            : Objects.requireNonNullElse(matcher.group(1), matcher.group(2))
                .toUpperCase(Locale.ROOT);
    if (chosen.isEmpty() || chosen.charAt(0) - 'A' >= choices.size()) {
      return new Outcome.NoAnswer("the reader did not reply with one choice: \"" + answer + "\"");
    }
    if (chosen.equals(letter(correct))) {
      return new Outcome.Passed(
          "a reader given \""
              + statement
              + "\" answered "
              + chosen
              + ") "
              + choices.get(correct)
              + " to \""
              + question
              + "\"");
    }
    return new Outcome.Failed(
        "a reader given \""
            + statement
            + "\" answered \""
            + answer
            + "\" to \""
            + question
            + "\"; the answer is "
            + letter(correct)
            + ") "
            + choices.get(correct));
  }

  /** The answer: one of the offered letters. */
  private JsonNode schema() {
    return AnswerSchemas.object(
        AnswerSchemas.property(
            "choice",
            AnswerSchemas.choice(
                java.util.stream.IntStream.range(0, choices.size())
                    .mapToObj(ReaderQuestion::letter)
                    .toList())));
  }

  /**
   * The letter in an answer in the schema's form; an answer in another form, as an adapter that
   * cannot enforce the schema may give, is read as it is.
   */
  private static String chosenLetter(String answer) {
    try {
      var choice = MAPPER.readTree(answer).path("choice");
      return choice.isTextual() ? choice.asText() : answer;
    } catch (JsonProcessingException e) {
      return answer;
    }
  }

  private static String letter(int index) {
    return String.valueOf((char) ('A' + index));
  }
}
