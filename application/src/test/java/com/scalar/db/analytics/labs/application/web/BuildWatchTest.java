/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.scalar.db.analytics.labs.application.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** The Web UI's watching build, with a stand-in CLI that takes a while to begin watching. */
class BuildWatchTest {
  @Test
  void aStopAskedBeforeTheBuildBeginsWatchingStopsItOnceItDoes() throws Exception {
    var begin = new CountDownLatch(1);
    var watching = new CountDownLatch(1);
    var stopped = new CountDownLatch(1);
    var build =
        new BuildWatch(
            (input, output, error) ->
                new InProcessCli() {
                  @Override
                  public int execute(String... arguments) {
                    try {
                      begin.await();
                      watching.countDown();
                      return stopped.await(10, TimeUnit.SECONDS) ? 0 : 1;
                    } catch (InterruptedException e) {
                      Thread.currentThread().interrupt();
                      return 1;
                    }
                  }

                  @Override
                  public boolean cancel() {
                    // Like the build command, which takes a stop only once it watches.
                    if (watching.getCount() > 0) {
                      return false;
                    }
                    stopped.countDown();
                    return true;
                  }

                  @Override
                  public void close() {}
                });

    build.start();
    build.stop();
    begin.countDown();

    assertThat(stopped.await(10, TimeUnit.SECONDS)).isTrue();
  }
}
