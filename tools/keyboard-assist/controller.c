#include "controller_setup.h"

#define ARRAY_LENGTH(array) (sizeof(array) / sizeof((array)[0]))

enum command {
    THROTTLE = 1,
    BRAKE = 2,
    LEFT = 4,
    RIGHT = 8
};

static double throttle_phase;
static double brake_phase;
static double steering_phase;
static unsigned previous_steering;
static unsigned trail_ticks;

static double absolute(double value)
{
    return value < 0.0 ? -value : value;
}

static double clamp_duty(double value)
{
    if (value < 0.0) return 0.0;
    if (value > 1.0) return 1.0;
    return value;
}

/* Average the middle two speeds to reduce the effect of one locked or spinning wheel. */
static double representative_wheel_speed(double fl, double fr, double rl, double rr)
{
    double speeds[] = {absolute(fl), absolute(fr), absolute(rl), absolute(rr)};
    for (unsigned i = 1; i < ARRAY_LENGTH(speeds); ++i) {
        double speed = speeds[i];
        unsigned j = i;
        while (j > 0 && speeds[j - 1] > speed) {
            speeds[j] = speeds[j - 1];
            --j;
        }
        speeds[j] = speed;
    }
    return (speeds[1] + speeds[2]) * 0.5;
}

static double curve_duty(const struct curve_point *points, unsigned count, double speed)
{
    if (speed <= points[0].wheel_rad_per_sec) return points[0].duty;
    for (unsigned i = 1; i < count; ++i) {
        if (speed <= points[i].wheel_rad_per_sec) {
            struct curve_point lower = points[i - 1];
            struct curve_point upper = points[i];
            double t = (speed - lower.wheel_rad_per_sec)
                / (upper.wheel_rad_per_sec - lower.wheel_rad_per_sec);
            return lower.duty + t * (upper.duty - lower.duty);
        }
    }
    return points[count - 1].duty;
}

/* Accumulate fractional duty so each channel emits only full or released ticks. */
static unsigned pulse(unsigned command, double duty, double *phase)
{
    if (command == 0 || duty <= 0.0) {
        *phase = 0.0;
        return 0;
    }
    *phase += clamp_duty(duty);
    if (*phase < 1.0) return 0;
    *phase -= 1.0;
    return command;
}

/*
 * Wheel angular speeds are signed radians per second. Chassis slip is radians.
 * Static variables retain their values between ticks, starting at zero.
 */
unsigned owr_step_v1(double front_left, double front_right,
                     double rear_left, double rear_right,
                     double chassis_slip, unsigned keys)
{
    unsigned brake = keys & BRAKE;
    unsigned throttle = brake ? 0 : keys & THROTTLE;
    unsigned steering = keys & (LEFT | RIGHT);
    if (steering == (LEFT | RIGHT)) steering = 0;
    if (steering != previous_steering) {
        steering_phase = 0.0;
        trail_ticks = 0;
        previous_steering = steering;
    }

    double speed = representative_wheel_speed(front_left, front_right, rear_left, rear_right);
    double throttle_duty = curve_duty(throttle_curve, ARRAY_LENGTH(throttle_curve), speed);
    double steering_duty = curve_duty(steering_curve, ARRAY_LENGTH(steering_curve), speed);
    double brake_duty = curve_duty(brake_curve, ARRAY_LENGTH(brake_curve), speed);

    if (brake && steering) {
        if (trail_ticks < trail_release_ticks) ++trail_ticks;
        double release = trail_release_ticks == 0 ? 1.0 : (double)trail_ticks / trail_release_ticks;
        double steering_margin = trail_steering_boost_cutoff_rad > 0.0
            ? clamp_duty(1.0 - absolute(chassis_slip) / trail_steering_boost_cutoff_rad)
            : 0.0;
        brake_duty *= 1.0 - release * trail_max_brake_release;
        steering_duty += release * steering_margin * trail_max_steering_boost;
    } else {
        trail_ticks = 0;
    }

    return pulse(throttle, throttle_duty, &throttle_phase)
        | pulse(brake, brake_duty, &brake_phase)
        | pulse(steering, steering_duty, &steering_phase);
}
