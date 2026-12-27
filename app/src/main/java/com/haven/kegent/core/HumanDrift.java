package com.haven.kegent.core;

/**
 * Generates smooth, human-like lateral and longitudinal GPS trajectory drift.
 * Uses traveled distance (not wrapped lap position) so every lap follows a naturally distinct path.
 */
public final class HumanDrift {
    public static final double DEFAULT_AMPLITUDE_METERS = 2.5;
    private static final double METERS_PER_DEGREE_LAT = 111320.0;

    private final long seed;
    private final double amplitudeMeters;

    public HumanDrift(long seed, double amplitudeMeters) {
        this.seed = seed;
        this.amplitudeMeters = Math.max(0.0, Math.min(15.0, amplitudeMeters));
    }

    public RunRoute.Point apply(RunRoute.Point base, double traveledMeters, float bearingDegrees) {
        if (amplitudeMeters <= 0.0) return base;
        // Multi-octave smooth cosine-interpolated value noise along traveled distance:
        // 1) ~45m wavelength: gentle lane/sidewalk weaving
        // 2) ~16m wavelength: natural running sway / GPS wander
        // 3) ~5m wavelength: subtle receiver micro-jitter
        double lateral =
                (0.60 * smoothNoise(traveledMeters / 45.0, seed ^ 0x9E3779B97F4A7C15L)
                                + 0.28 * smoothNoise(traveledMeters / 16.0, seed ^ 0xBF58476D1CE4E5B9L)
                                + 0.12 * smoothNoise(traveledMeters / 5.0, seed ^ 0x94D049BB133111EBL))
                        * amplitudeMeters;
        double forward =
                (0.70 * smoothNoise(traveledMeters / 22.0, seed ^ 0xD6E8FEB86659FD93L)
                                + 0.30 * smoothNoise(traveledMeters / 7.0, seed ^ 0xA0761D6478BD642FL))
                        * (amplitudeMeters * 0.22);

        double rad = Math.toRadians(bearingDegrees);
        double north = forward * Math.cos(rad) - lateral * Math.sin(rad);
        double east = forward * Math.sin(rad) + lateral * Math.cos(rad);

        double dLat = north / METERS_PER_DEGREE_LAT;
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(base.latitude)));
        double dLon = east / (METERS_PER_DEGREE_LAT * cosLat);

        double lat = Math.max(-89.999999, Math.min(89.999999, base.latitude + dLat));
        double lon = base.longitude + dLon;
        if (lon > 180.0) lon -= 360.0;
        if (lon < -180.0) lon += 360.0;
        return new RunRoute.Point(lat, lon);
    }

    /** Returns smooth C1 value noise in [-1, 1]. */
    private static double smoothNoise(double x, long salt) {
        long i = (long) Math.floor(x);
        double f = x - i;
        double t = 0.5 - 0.5 * Math.cos(Math.PI * f);
        double a = hashToUnit(i, salt);
        double b = hashToUnit(i + 1, salt);
        return a + (b - a) * t;
    }

    private static double hashToUnit(long n, long salt) {
        long h = n ^ salt;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return ((h & 0xFFFFFFFFL) / (double) 0xFFFFFFFFL) * 2.0 - 1.0;
    }
}
