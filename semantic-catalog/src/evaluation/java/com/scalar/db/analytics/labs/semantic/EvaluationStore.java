/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.semantic;

/**
 * The store the cases run in: the PostgreSQL container and store the store tests use, opened once
 * for the process when the first case runs. Every run creates a domain of its own in it.
 */
final class EvaluationStore {
  private static boolean opened;

  private EvaluationStore() {}

  static synchronized SemanticCatalogStore open() {
    if (!opened) {
      StoreScenarioTest.store =
          SemanticCatalogStore.open(
              TestStore.settings(), TestStore.PARSER, domain -> StoreScenarioTest.LANGUAGES);
      opened = true;
    }
    return StoreScenarioTest.store;
  }
}
