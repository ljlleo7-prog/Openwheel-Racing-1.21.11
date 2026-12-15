import com.openwheelracing.content.assist.KeyboardController;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

class ServeController {
    public static void main(String[] args) throws IOException {
        var module = Path.of(args[0]).toAbsolutePath();
        var controller = KeyboardController.load(module.getParent(), "openwheelracing-assist");
        if (controller.probe(0).contains("x")) throw new IllegalArgumentException("Controller probe failed / 控制器测试失败");
        UUID session = null;
        KeyboardController.Runner runner = null;
        try (var server = new ServerSocket()) {
            server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 28967));
            System.out.println("Listening / 正在监听 127.0.0.1:28967");
            while (true) {
                try (var socket = server.accept()) {
                    socket.setSoTimeout(100);
                    byte[] request = socket.getInputStream().readNBytes(256);
                    if (request.length == 256) continue;
                    String[] fields = new String(request, StandardCharsets.US_ASCII).strip().split(" ");
                    if (fields.length != 9 || !fields[0].equals("OWR1")) continue;
                    UUID current = UUID.fromString(fields[1]);
                    if (!current.equals(session)) {
                        runner = controller.newRunner();
                        session = current;
                    }
                    int result = runner.step(Double.parseDouble(fields[3]), Double.parseDouble(fields[4]),
                        Double.parseDouble(fields[5]), Double.parseDouble(fields[6]),
                        Double.parseDouble(fields[7]), Integer.parseInt(fields[8]));
                    if (result >= 0) {
                        socket.getOutputStream().write(Character.forDigit(result, 16));
                        socket.getOutputStream().write('\n');
                    }
                } catch (IOException | IllegalArgumentException ignored) {
                    // The client uses raw keys when a frame has no valid reply.
                }
            }
        }
    }
}
