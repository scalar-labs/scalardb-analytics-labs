/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

import com.scalar.db.analytics.labs.semantic.llm.LanguageModel;

/**
 * The models a case calls.
 *
 * @param evaluated the model under evaluation, which answers the evaluated Generator
 * @param reader a fixed model that answers questions about a proposed value, so that a free-text
 *     value is judged by what a reader takes from it; it stays the same when the evaluated model
 *     changes
 */
public record Models(LanguageModel evaluated, LanguageModel reader) {}
