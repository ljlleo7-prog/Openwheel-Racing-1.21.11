package com.openwheelracing.content.assist;

import com.dylibso.chicory.runtime.ExportFunction;
import com.dylibso.chicory.runtime.Instance;
import com.dylibso.chicory.wasm.Parser;
import com.dylibso.chicory.wasm.WasmModule;
import com.dylibso.chicory.wasm.types.ExternalType;
import com.dylibso.chicory.wasm.types.ValType;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

final class WasmKeyboardController implements KeyboardController {
    private static final int MAX_BYTES = 128 * 1024;
    private static final int MAX_MEMORY_PAGES = 8;
    private static final int MAX_TABLE_ENTRIES = 256;
    private static final int TICK_BUDGET = 12000;
    private static final String ENTRY = "owr_step_v1";
    private static final List<ValType> INPUTS = List.of(
        ValType.F64, ValType.F64, ValType.F64, ValType.F64, ValType.F64, ValType.I32);

    private final WasmModule module;
    private final String digest;

    private WasmKeyboardController(WasmModule module, String digest) {
        this.module = module;
        this.digest = digest;
    }

    static WasmKeyboardController load(Path file) throws IOException {
        try (var stream = Files.newInputStream(file)) {
            return parse(stream.readNBytes(MAX_BYTES + 1));
        }
    }

    static WasmKeyboardController parse(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Wasm controller exceeds 128 KiB");
        try {
            WasmModule module = Parser.parse(bytes);
            validate(module);
            var controller = new WasmKeyboardController(module, KeyboardController.sha256(bytes));
            controller.newRunner();
            return controller;
        } catch (RuntimeException | StackOverflowError exception) {
            throw new IllegalArgumentException("Invalid Wasm keyboard controller", exception);
        }
    }

    private static void validate(WasmModule module) {
        if (module.importSection().importCount() != 0 || module.startSection().isPresent()) {
            throw new IllegalArgumentException("Wasm controllers cannot import host features or have a start function");
        }
        if (module.memorySection().isPresent()) {
            var memories = module.memorySection().orElseThrow();
            if (memories.memoryCount() > 1) throw new IllegalArgumentException("Expected at most one memory");
            if (memories.memoryCount() == 1) {
                var limits = memories.getMemory(0).limits();
                if (limits.shared() || limits.maximumPages() > MAX_MEMORY_PAGES) {
                    throw new IllegalArgumentException("Memory must be private and limited to eight pages");
                }
            }
        }
        var tables = module.tableSection();
        if (tables.tableCount() > 1) throw new IllegalArgumentException("Expected at most one table");
        if (tables.tableCount() == 1) {
            var limits = tables.getTable(0).limits();
            if (limits.shared() || limits.max() > MAX_TABLE_ENTRIES) {
                throw new IllegalArgumentException("Function table must be private and bounded");
            }
        }

        var exports = module.exportSection();
        for (int i = 0; i < exports.exportCount(); i++) {
            var export = exports.getExport(i);
            if (!export.name().equals(ENTRY) || export.exportType() != ExternalType.FUNCTION) continue;
            var signature = module.functionSection().getFunctionType(export.index(), module.typeSection());
            if (signature.params().equals(INPUTS) && signature.returns().equals(List.of(ValType.I32))) return;
        }
        throw new IllegalArgumentException("Expected owr_step_v1(f64, f64, f64, f64, f64, i32) -> i32");
    }

    @Override
    public String digest() {
        return digest;
    }

    @Override
    public Runner newRunner() {
        return new WasmRunner();
    }

    private final class WasmRunner implements Runner {
        private final ExportFunction step;
        private int fuel;

        private WasmRunner() {
            fuel = TICK_BUDGET;
            step = Instance.builder(module).withStart(false)
                .withUnsafeExecutionListener((instruction, stack) -> {
                    fuel -= switch (instruction.opcode()) {
                        case MEMORY_GROW, MEMORY_COPY, MEMORY_FILL, MEMORY_INIT,
                             TABLE_GROW, TABLE_COPY, TABLE_FILL, TABLE_INIT -> 256;
                        default -> 1;
                    };
                    if (fuel < 0) throw new IllegalStateException("Wasm instruction budget exceeded");
                }).build().export(ENTRY);
        }

        @Override
        public int step(double fl, double fr, double rl, double rr, double slip, int keys) {
            if (!Double.isFinite(fl) || !Double.isFinite(fr) || !Double.isFinite(rl)
                    || !Double.isFinite(rr) || !Double.isFinite(slip)) return -1;
            fuel = TICK_BUDGET;
            try {
                int result = (int) step.apply(Double.doubleToRawLongBits(fl), Double.doubleToRawLongBits(fr),
                    Double.doubleToRawLongBits(rl), Double.doubleToRawLongBits(rr), Double.doubleToRawLongBits(slip), keys)[0];
                return result >= 0 && result <= 15 ? result : -1;
            } catch (RuntimeException | StackOverflowError exception) {
                return -1;
            }
        }
    }
}
