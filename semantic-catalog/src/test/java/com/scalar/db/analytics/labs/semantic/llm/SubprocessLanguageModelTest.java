/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The command adapter cannot enforce the answer's schema, so it gives it to the command. */
class SubprocessLanguageModelTest {
  @Test
  void theCommandAdapterGivesTheAnswerSchemaToItsCommand() {
    var schema = AnswerSchemas.object(AnswerSchemas.property("answer", AnswerSchemas.string()));
    var model =
        LanguageModel.open(
            new LanguageModelSettings.Command(
                "cat > /dev/null; printf '%s' \"$SCALARDB_ANALYTICS_ANSWER_SCHEMA\"",
                "echo-schema", Duration.ofSeconds(30)));

    var answer = model.complete("Answer.", "Anything.", schema);

    assertThat(answer).isEqualTo(schema.toString());
  }
}
