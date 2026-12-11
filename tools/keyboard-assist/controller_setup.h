#ifndef OWR_CONTROLLER_SETUP_H
#define OWR_CONTROLLER_SETUP_H

struct curve_point {
    double wheel_rad_per_sec;
    double duty;
};

/* Keep the speeds strictly increasing and duties in the range 0–1. */
static const struct curve_point throttle_curve[] = {
    {0.0, 0.50}, {50.0, 0.65}, {120.0, 0.88}, {220.0, 1.00}
};

static const struct curve_point steering_curve[] = {
    {0.0, 0.85}, {50.0, 0.50}, {120.0, 0.26}, {220.0, 0.14}
};

static const struct curve_point brake_curve[] = {
    {0.0, 1.00}, {50.0, 0.92}, {120.0, 0.82}, {220.0, 0.76}
};

/* Trail braking fades the brake as the driver holds brake and steering. */
static const unsigned trail_release_ticks = 8;
static const double trail_max_brake_release = 0.35;
static const double trail_max_steering_boost = 0.08;
static const double trail_steering_boost_cutoff_rad = 0.15;

#endif
