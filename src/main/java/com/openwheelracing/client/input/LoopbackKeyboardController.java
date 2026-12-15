package com.openwheelracing.client.input;

import com.openwheelracing.content.assist.KeyboardController;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/** One outstanding loopback request per runner. The client tick never waits for I/O. */
public final class LoopbackKeyboardController implements KeyboardController {
    public static final int DEFAULT_PORT = 28967;
    private static final int TIMEOUT_MS = 30;
    private static final InetSocketAddress ADDRESS = new InetSocketAddress("127.0.0.1", DEFAULT_PORT);
    private static final java.util.concurrent.Executor WORKER = Executors.newVirtualThreadPerTaskExecutor();

    @Override
    public String digest() {
        return "";
    }

    @Override
    public Runner newRunner() {
        return new SocketRunner();
    }

    private static final class SocketRunner implements Runner {
        private final UUID session = UUID.randomUUID();
        private CompletableFuture<Integer> pending;
        private long frame;
        private long requestedFrame;
        private int requestedKeys;

        @Override
        public int step(double fl, double fr, double rl, double rr, double slip, int keys) {
            long sequence = ++frame;
            int output = keys;
            if (pending != null) {
                if (!pending.isDone()) return keys;
                if (requestedFrame == sequence - 1 && requestedKeys == keys) output = pending.getNow(-1);
                pending = null;
            }
            if (Double.isFinite(fl) && Double.isFinite(fr) && Double.isFinite(rl)
                    && Double.isFinite(rr) && Double.isFinite(slip)) {
                String request = "OWR1 " + session + " " + sequence + " " + fl + " " + fr + " " + rl + " "
                    + rr + " " + slip + " " + keys + "\n";
                requestedFrame = sequence;
                requestedKeys = keys;
                pending = CompletableFuture.supplyAsync(() -> exchange(request), WORKER);
            }
            return output < 0 ? keys : output;
        }
    }

    private static int exchange(String frame) {
        try (Socket socket = new Socket()) {
            socket.connect(ADDRESS, TIMEOUT_MS);
            socket.setSoTimeout(TIMEOUT_MS);
            socket.getOutputStream().write(frame.getBytes(StandardCharsets.US_ASCII));
            socket.shutdownOutput();
            var input = socket.getInputStream();
            int digit = Character.digit(input.read(), 16);
            return digit >= 0 && input.read() == '\n' ? digit : -1;
        } catch (IOException exception) {
            return -1;
        }
    }
}
