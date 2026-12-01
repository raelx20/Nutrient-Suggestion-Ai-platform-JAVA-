package com.vitaledge.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * B10: unit tests for {@link ShutdownFlag}. Hermetic - no Spring context needed.
 */
class ShutdownFlagTest {

    @Test
    void startsNotShuttingDown() {
        ShutdownFlag flag = new ShutdownFlag();
        assertFalse(flag.isShuttingDown());
    }

    @Test
    void shutdownSetsFlag() {
        ShutdownFlag flag = new ShutdownFlag();
        flag.shutdown();
        assertTrue(flag.isShuttingDown());
    }
}
