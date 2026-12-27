package com.haven.kegent.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HumanDriftTest {
    @Test
    public void driftIsBoundedSmoothAndDiffersAcrossLaps() {
        HumanDrift drift = new HumanDrift(123456789L, 2.5);
        RunRoute.Point base = new RunRoute.Point(40.6892, 122.0708);

        RunRoute.Point lap1 = drift.apply(base, 100.0, 45f);
        RunRoute.Point lap2 = drift.apply(base, 500.0, 45f);
        RunRoute.Point nearby = drift.apply(base, 101.0, 45f);

        assertTrue(RunRoute.distance(base, lap1) <= 3.5);
        assertTrue(RunRoute.distance(base, lap2) <= 3.5);
        assertTrue(RunRoute.distance(lap1, nearby) < 0.8);
        assertTrue(RunRoute.distance(lap1, lap2) > 0.05);
    }

    @Test
    public void realisticPaceProfilePreservesTotalEffortAndBounds() {
        PaceProfile profile = new PaceProfile(5000.0, true, 987654321L, true);
        assertEquals(0.0, profile.distanceAt(0.0), 1e-6);
        assertEquals(5000.0, profile.distanceAt(5000.0), 1e-6);
        assertEquals(5000.0, profile.effortAt(5000.0), 1e-6);
        assertTrue(profile.maxSpeedFactor() > 1.05 && profile.maxSpeedFactor() < 1.6);
    }
}
