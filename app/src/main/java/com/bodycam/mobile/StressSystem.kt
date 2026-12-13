package com.bodycam.mobile

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class StressSystem {

    var stress: Float = 0.08f
        private set
    var heartRateBpm: Float = 72f
        private set
    var breathCycle: Float = 0f
        private set
    var breathIntensity: Float = 0.1f
        private set
    var tremorX: Float = 0f
        private set
    var tremorY: Float = 0f
        private set

    private var timeAccum: Float = 0f
    private var combatCalmTimer: Float = 0f

    fun reset() {
        stress = 0.08f
        heartRateBpm = 72f
        breathCycle = 0f
        breathIntensity = 0.1f
        tremorX = 0f
        tremorY = 0f
        combatCalmTimer = 0f
    }

    fun onPlayerFired() {
        addStress(0.025f)
    }

    fun onEnemyShotNear(distance: Float) {
        val factor = (1.0f - distance / 24.0f).coerceIn(0.15f, 1.0f)
        addStress(0.085f * factor)
    }

    fun onBulletWhiz() {
        addStress(0.18f)
    }

    fun onPlayerDamaged(damage: Int) {
        addStress(0.24f + damage * 0.008f)
    }

    fun onDryClickEmpty() {
        addStress(0.14f)
    }

    fun onCloseRangeKill(distance: Float) {
        if (distance < 6.0f) addStress(0.12f)
    }

    private fun addStress(amount: Float) {
        stress = min(1.0f, stress + amount)
        combatCalmTimer = 0f
    }

    fun update(dt: Float, health: Int, isSprinting: Boolean, isCrouching: Boolean) {
        timeAccum += dt
        combatCalmTimer += dt

        // Minimum floor stress when wounded
        val woundFloor = ((100 - health) / 100f).coerceIn(0f, 1f) * 0.62f

        if (isSprinting) {
            stress = min(1.0f, stress + dt * 0.055f)
            combatCalmTimer = min(combatCalmTimer, 1.0f)
        } else if (combatCalmTimer > 2.2f) {
            // Gradually calm down when out of immediate danger; crouching steadies breathing faster
            val decay = if (isCrouching) 0.075f else 0.048f
            stress = max(woundFloor, stress - dt * decay)
        } else {
            stress = max(woundFloor, stress)
        }

        val targetBpm = 70f + stress * 102f
        heartRateBpm += (targetBpm - heartRateBpm) * min(1f, dt * 2.4f)

        // Breathing rate accelerates with stress (0.28 Hz calm -> 0.85 Hz panicked)
        val breathHz = 0.28f + stress * 0.56f
        breathCycle += dt * breathHz * 6.2831853f
        breathIntensity = (stress * 0.85f + woundFloor * 0.35f).coerceIn(0.05f, 1.0f)

        // Multi-frequency organic hand/adrenaline micro-tremor (non-sinusoidal)
        val amp = (stress * stress) * 0.011f
        tremorX = (
            sin(timeAccum * 13.7f) * 0.52f +
                cos(timeAccum * 23.1f + 1.3f) * 0.31f +
                sin(timeAccum * 37.9f + 0.7f) * 0.17f
            ) * amp
        tremorY = (
            cos(timeAccum * 15.3f + 0.5f) * 0.50f +
                sin(timeAccum * 27.4f + 2.1f) * 0.32f +
                cos(timeAccum * 41.2f + 1.1f) * 0.18f
            ) * amp
    }

    /** Calm reload = 1.45s, high stress reload = up to 2.35s */
    fun reloadDurationSec(): Float = 1.45f + (stress * stress) * 0.90f

    /** Fumble jitter intensity during magazine insertion */
    fun reloadFumble(): Float = ((stress - 0.35f) / 0.65f).coerceIn(0f, 1f)

    /** Multiplier for weapon sway & free-aim drift */
    fun swayMultiplier(): Float = 1.0f + stress * 1.85f
}
