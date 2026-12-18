/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

import com.scalar.db.analytics.labs.semantic.evaluation.EvaluationCase;
import java.util.List;

/** The cases the Generator evaluation runs. */
public final class GeneratorCases {
  private GeneratorCases() {}

  public static List<EvaluationCase> all() {
    return List.of(
        new MeaningInferenceCase(),
        new ConceptInferenceCase(),
        new CorrespondenceInferenceCase(),
        new CorrespondenceWithoutJudgementCase(),
        new RejectedCorrespondenceCase(),
        new AnalyticalSemanticsCase(),
        new CorrectionInterpretationCase(),
        new RowConceptCorrectionCase());
  }
}
