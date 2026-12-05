package com.m13.finderskeepers.command;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DurationTest {

    @Test
    void parses() {
        assertEquals(0, HuntCommand.parseDuration("forever"));
        assertEquals(3 * 86_400_000L, HuntCommand.parseDuration("3d"));
        assertEquals(86_400_000L + 12 * 3_600_000L, HuntCommand.parseDuration("1d12h"));
        assertEquals(30 * 60_000L, HuntCommand.parseDuration("30m"));
        assertEquals(-1, HuntCommand.parseDuration("3 days"));
        assertEquals(-1, HuntCommand.parseDuration("x3d"));
    }
}
