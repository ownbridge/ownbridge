// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import android.content.Context;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;

/** What a run does to the phone: time, battery and heat. */
final class PhoneState {
    private static final String[] HEAT = {"none", "light", "moderate", "severe", "critical", "emergency", "shutdown"};

    private final BatteryManager battery;
    private final PowerManager power;
    private final long start = SystemClock.elapsedRealtime();
    private final int batteryAtStart;
    private final boolean chargingAtStart;
    private int worstHeat;

    PhoneState(Context context) {
        battery = context.getSystemService(BatteryManager.class);
        power = context.getSystemService(PowerManager.class);
        batteryAtStart = percent();
        chargingAtStart = battery.isCharging();
        look();
    }

    synchronized void look() {
        worstHeat = Math.max(worstHeat, power.getCurrentThermalStatus());
    }

    synchronized String report() {
        return "Took " + (SystemClock.elapsedRealtime() - start) / 1000 + " s. Battery " + batteryAtStart + "% to "
                + percent() + "%" + (chargingAtStart ? ", charging at the start" : "") + ". Slowed down for heat: "
                + HEAT[Math.min(worstHeat, HEAT.length - 1)] + ".";
    }

    private int percent() {
        return battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }
}
