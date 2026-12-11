package com.openwheelracing.content.assist;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Versioned register program with private state, bounded work and no host calls. */
public final class AssistProgram implements KeyboardController {
    public static final int THROTTLE = 1, BRAKE = 2, LEFT = 4, RIGHT = 8;
    private static final int REGISTER_COUNT = 64;
    private static final int INPUT_COUNT = 9;
    private static final int MAX_INSTRUCTIONS = 512;
    private static final int TICK_BUDGET = 2048;
    private static final int MAX_BYTES = 32768;
    private final List<Instruction> instructions;
    private final String digest;

    private AssistProgram(List<Instruction> instructions, String digest) {
        this.instructions = List.copyOf(instructions);
        this.digest = digest;
    }

    @Override
    public String digest() {
        return digest;
    }

    public static AssistProgram load(Path file) throws IOException {
        try (var stream = Files.newInputStream(file)) {
            return parse(stream.readNBytes(MAX_BYTES + 1));
        }
    }

    public static AssistProgram parse(byte[] source) {
        if (source.length > MAX_BYTES) throw new IllegalArgumentException("Controller exceeds 32 KiB");
        var lines = new String(source, StandardCharsets.UTF_8).lines().iterator();
        if (!lines.hasNext() || !lines.next().strip().equals("owr-assist 1")) {
            throw new IllegalArgumentException("Expected owr-assist 1 header");
        }

        var program = new ArrayList<Instruction>();
        while (lines.hasNext()) {
            String line = lines.next().split("#", 2)[0].strip();
            if (line.isEmpty()) continue;
            if (program.size() == MAX_INSTRUCTIONS) throw new IllegalArgumentException("Controller exceeds 512 instructions");
            try {
                program.add(Instruction.parse(line));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Instruction " + (program.size() + 1) + ": " + line, e);
            }
        }
        if (program.isEmpty() || program.getLast().op != Op.RETURN) {
            throw new IllegalArgumentException("Controller must end with RETURN");
        }
        for (Instruction instruction : program) {
            if ((instruction.op == Op.JUMP || instruction.op == Op.JZ)
                    && (instruction.target < 1 || instruction.target > program.size())) {
                throw new IllegalArgumentException("Jump target is outside the controller");
            }
        }
        return new AssistProgram(program, KeyboardController.sha256(source));
    }

    @Override
    public Runner newRunner() {
        return new Runner();
    }

    public static boolean isDigitalCommand(float throttle, float brake, float steering, boolean keyboardAssist, boolean override) {
        return !keyboardAssist && !override
            && (throttle == 0 || throttle == 1) && (brake == 0 || brake == 1) && throttle + brake <= 1
            && (steering == -1 || steering == 0 || steering == 1);
    }

    public static int constrain(int command, int keys) {
        int pedals = command & keys & (THROTTLE | BRAKE);
        if ((pedals & BRAKE) != 0) pedals = BRAKE;
        int direction = command & (LEFT | RIGHT);
        int steeringKeys = keys & (LEFT | RIGHT);
        return pedals | (Integer.bitCount(direction) == 1 && Integer.bitCount(steeringKeys) == 1 ? direction : 0);
    }

    public final class Runner implements KeyboardController.Runner {
        private final double[] registers = new double[REGISTER_COUNT];

        /** Returns a four-bit command, or -1 on a fault. */
        @Override
        public int step(double fl, double fr, double rl, double rr, double slip, int keys) {
            if (!Double.isFinite(fl) || !Double.isFinite(fr) || !Double.isFinite(rl)
                    || !Double.isFinite(rr) || !Double.isFinite(slip)) return -1;
            registers[0] = fl;
            registers[1] = fr;
            registers[2] = rl;
            registers[3] = rr;
            registers[4] = slip;
            for (int i = 0; i < 4; i++) registers[5 + i] = (keys >>> i) & 1;
            int pc = 0;
            for (int fuel = 0; fuel < TICK_BUDGET && pc < instructions.size(); fuel++) {
                Instruction instruction = instructions.get(pc++);
                double a = registers[instruction.a];
                double b = registers[instruction.b];
                switch (instruction.op) {
                    case RETURN -> {
                        return a == (int) a && a >= 0 && a <= 15 ? (int) a : -1;
                    }
                    case JUMP -> pc = instruction.target - 1;
                    case JZ -> {
                        if (a == 0) pc = instruction.target - 1;
                    }
                    default -> {
                        double value = switch (instruction.op) {
                            case CONST -> instruction.value;
                            case MOV -> a;
                            case ABS -> Math.abs(a);
                            case ADD -> a + b;
                            case SUB -> a - b;
                            case MUL -> a * b;
                            case DIV -> a / b;
                            case MIN -> Math.min(a, b);
                            case MAX -> Math.max(a, b);
                            case LT -> a < b ? 1 : 0;
                            default -> throw new IllegalStateException();
                        };
                        if (!Double.isFinite(value)) return -1;
                        registers[instruction.dest] = value;
                    }
                }
            }
            return -1;
        }
    }

    private enum Op { CONST, MOV, ABS, ADD, SUB, MUL, DIV, MIN, MAX, LT, JUMP, JZ, RETURN }

    private record Instruction(Op op, int dest, int a, int b, int target, double value) {
        static Instruction parse(String line) {
            String[] words = line.split("\\s+");
            Op op = Op.valueOf(words[0]);
            int count = switch (op) {
                case RETURN, JUMP -> 2;
                case CONST, MOV, ABS, JZ -> 3;
                default -> 4;
            };
            if (words.length != count) throw new IllegalArgumentException("Wrong operand count");
            return switch (op) {
                case RETURN -> new Instruction(op, 0, register(words[1], false), 0, 0, 0);
                case JUMP -> new Instruction(op, 0, 0, 0, Integer.parseInt(words[1]), 0);
                case JZ -> new Instruction(op, 0, register(words[1], false), 0, Integer.parseInt(words[2]), 0);
                case CONST -> {
                    double value = Double.parseDouble(words[2]);
                    if (!Double.isFinite(value)) throw new IllegalArgumentException("Constant must be finite");
                    yield new Instruction(op, register(words[1], true), 0, 0, 0, value);
                }
                case MOV, ABS -> new Instruction(op, register(words[1], true), register(words[2], false), 0, 0, 0);
                default -> new Instruction(op, register(words[1], true), register(words[2], false), register(words[3], false), 0, 0);
            };
        }

        private static int register(String token, boolean write) {
            if (!token.startsWith("r")) throw new IllegalArgumentException("Expected register");
            int index = Integer.parseInt(token.substring(1));
            if (index < (write ? INPUT_COUNT : 0) || index >= REGISTER_COUNT) {
                throw new IllegalArgumentException("Register out of range");
            }
            return index;
        }
    }
}
