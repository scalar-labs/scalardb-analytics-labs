/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic.evaluation;

/**
 * What a check expects, and where its intended answer can be read from.
 *
 * @param name identifies the check within its case, the same from one report to the next
 * @param expected what the check requires of what was proposed
 * @param source where the intended answer can be read from: the case's inputs, a Generator's
 *     instructions, or a problem found earlier
 */
public record CheckSpec(String name, String expected, String source) {}
