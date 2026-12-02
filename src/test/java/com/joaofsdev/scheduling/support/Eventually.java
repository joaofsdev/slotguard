package com.joaofsdev.scheduling.support;

import java.time.Duration;

/**
 * Retries an assertion until it passes or time runs out: for results produced asynchronously
 * (a message consumed by a listener thread). Fails with the assertion's own last error.
 */
public final class Eventually {

    private Eventually() {
    }

    public static void within(Duration timeout, ThrowingRunnable assertion) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError | Exception ex) {
                if (System.nanoTime() > deadline) {
                    throw ex;
                }
            }
            Thread.sleep(50);
        }
    }

    @FunctionalInterface
    public interface ThrowingRunnable {
        void run() throws Exception;
    }
}
