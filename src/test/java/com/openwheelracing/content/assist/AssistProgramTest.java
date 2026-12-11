package com.openwheelracing.content.assist;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AssistProgramTest {
    @Test
    void controllerCanKeepStateAcrossTicksAndResetItForANewRun() {
        AssistProgram program = parse("""
            CONST r9 1
            SUB r10 r9 r10
            MUL r11 r10 r5
            RETURN r11
            """);
        var runner = program.newRunner();
        assertEquals(1, step(runner));
        assertEquals(0, step(runner));
        assertEquals(1, step(program.newRunner()));
        assertEquals(program.probe(123), program.probe(123));
    }

    @Test
    void runawayAndNonDigitalProgramsFault() {
        assertEquals(-1, step(parse("JUMP 1\nRETURN r5\n").newRunner()));
        assertEquals(-1, step(parse("CONST r9 0.5\nRETURN r9\n").newRunner()));
        assertEquals(-1, step(parse("DIV r9 r5 r6\nRETURN r9\n").newRunner()));
    }

    @Test
    void rejectsWritesToTelemetryAndOutOfRangeJumps() {
        assertThrows(IllegalArgumentException.class, () -> parse("CONST r0 1\nRETURN r0\n"));
        assertThrows(IllegalArgumentException.class, () -> parse("JZ r0 3\nRETURN r5\n"));
    }

    @Test
    void pedalsRequireTheirOwnKeyAndCountersteeringRequiresOneSteeringKey() {
        assertEquals(0, AssistProgram.constrain(15, 0));
        assertEquals(2, AssistProgram.constrain(3, 3));
        assertEquals(8, AssistProgram.constrain(8, 4));
        assertEquals(0, AssistProgram.constrain(8, 12));
    }

    private static AssistProgram parse(String source) {
        return AssistProgram.parse(("owr-assist 1\n" + source).getBytes(StandardCharsets.UTF_8));
    }

    private static int step(AssistProgram.Runner runner) {
        return runner.step(0, 0, 0, 0, 0, AssistProgram.THROTTLE);
    }
}
