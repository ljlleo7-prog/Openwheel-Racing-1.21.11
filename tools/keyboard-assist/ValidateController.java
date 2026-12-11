import com.openwheelracing.content.assist.AssistProgram;
import com.openwheelracing.content.assist.KeyboardController;
import java.nio.file.Path;

class ValidateController {
    public static void main(String[] args) throws Exception {
        var module = Path.of(args[0]).toAbsolutePath();
        String name = module.getFileName().toString();
        var controller = KeyboardController.load(module.getParent(), name.substring(0, name.length() - 5));
        if (controller.probe(0x12ab34cd56ef7890L).contains("x")) {
            throw new IllegalArgumentException("Controller failed the login probe");
        }

        System.out.println(" wheel rad/s   throttle   brake   steer left   trail brake   trail steer");
        for (double speed : new double[]{0, 25, 50, 120, 220}) {
            int throttle = count(controller, speed, 0, AssistProgram.THROTTLE, AssistProgram.THROTTLE);
            int brake = count(controller, speed, 0, AssistProgram.BRAKE, AssistProgram.BRAKE);
            int steer = count(controller, speed, 0, AssistProgram.LEFT, AssistProgram.LEFT);
            int trailKeys = AssistProgram.BRAKE | AssistProgram.LEFT;
            int trailBrake = count(controller, speed, 0, trailKeys, AssistProgram.BRAKE);
            int trailSteer = count(controller, speed, 0, trailKeys, AssistProgram.LEFT);
            count(controller, speed, -0.2, AssistProgram.BRAKE | AssistProgram.RIGHT, AssistProgram.RIGHT);
            System.out.printf(" %11.0f   %7d%%   %4d%%   %9d%%   %10d%%   %10d%%%n",
                speed, throttle, brake, steer, trailBrake, trailSteer);
        }
        System.out.println("SHA-256 " + controller.digest());
    }

    private static int count(KeyboardController controller, double speed, double slip, int keys, int bit) {
        var runner = controller.newRunner();
        int count = 0;
        for (int tick = 0; tick < 100; tick++) {
            int result = runner.step(speed, speed, speed, speed, slip, keys);
            if (result < 0) {
                throw new IllegalArgumentException(
                    "Controller fault at tick " + tick + ", wheel speed " + speed + ", key mask " + keys);
            }
            if ((AssistProgram.constrain(result, keys) & bit) != 0) count++;
        }
        return count;
    }
}
