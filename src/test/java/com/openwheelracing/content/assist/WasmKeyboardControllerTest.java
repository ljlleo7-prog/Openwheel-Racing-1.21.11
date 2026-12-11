package com.openwheelracing.content.assist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HexFormat;
import org.junit.jupiter.api.Test;

class WasmKeyboardControllerTest {
    private static final String HEADER_AND_TYPE = "0061736d01000000" + "010b0160067c7c7c7c7c7f017f";
    private static final String FUNCTION = "03020100";
    private static final String EXPORT = "070f010b6f77725f737465705f76310000";
    private static final String RETURN_KEYS = "0a0601040020050b";

    @Test
    void runsTheDigitalEntryPoint() {
        var controller = parse(FUNCTION + EXPORT + RETURN_KEYS);
        assertEquals("0123456789abcdef", controller.probe(123));
    }

    @Test
    void preservesStateAcrossTicksAndClearsItOnReset() {
        var controller = parse(FUNCTION + "0606017f0141000b" + EXPORT
            + "0a10010e002300410173240023002005710b");
        var runner = controller.newRunner();
        assertEquals(1, runner.step(0, 0, 0, 0, 0, 1));
        assertEquals(0, runner.step(0, 0, 0, 0, 0, 1));
        assertEquals(1, controller.newRunner().step(0, 0, 0, 0, 0, 1));
    }

    @Test
    void faultsAfterExhaustingFuelOrReturningOutsideTheCommandRange() {
        var loop = parse(FUNCTION + EXPORT + "0a0b01090003400c000b41000b");
        var invalid = parse(FUNCTION + EXPORT + "0a0601040041100b");
        assertEquals(-1, loop.newRunner().step(0, 0, 0, 0, 0, 0));
        assertEquals(-1, invalid.newRunner().step(0, 0, 0, 0, 0, 0));
    }

    @Test
    void rejectsModulesWithImportsOrUnboundedMemory() {
        assertThrows(IllegalArgumentException.class,
            () -> parse("020701017801790000" + FUNCTION + EXPORT + RETURN_KEYS));
        assertThrows(IllegalArgumentException.class,
            () -> parse(FUNCTION + "0503010001" + EXPORT + RETURN_KEYS));
    }

    private static WasmKeyboardController parse(String sections) {
        return WasmKeyboardController.parse(HexFormat.of().parseHex(HEADER_AND_TYPE + sections));
    }
}
