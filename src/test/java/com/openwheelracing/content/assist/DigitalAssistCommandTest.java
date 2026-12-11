package com.openwheelracing.content.assist;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DigitalAssistCommandTest {
    @Test
    void acceptsOnlyDigitalCommandsWithStockAssistsOff() {
        assertTrue(AssistProgram.isDigitalCommand(1, 0, -1, false, false));
        assertTrue(AssistProgram.isDigitalCommand(0, 1, 1, false, false));
        assertTrue(AssistProgram.isDigitalCommand(0, 0, 0, false, false));
        assertFalse(AssistProgram.isDigitalCommand(0.5f, 0, 0, false, false));
        assertFalse(AssistProgram.isDigitalCommand(0, 0, 0.5f, false, false));
        assertFalse(AssistProgram.isDigitalCommand(0, 0, Float.NaN, false, false));
        assertFalse(AssistProgram.isDigitalCommand(1, 1, 0, false, false));
        assertFalse(AssistProgram.isDigitalCommand(1, 0, 0, true, false));
        assertFalse(AssistProgram.isDigitalCommand(1, 0, 0, false, true));
    }
}
