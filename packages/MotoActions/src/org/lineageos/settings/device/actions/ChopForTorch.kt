/*
 * SPDX-FileCopyrightText: 2015-2016 The CyanogenMod Project
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.device.actions

import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import org.lineageos.settings.device.MotoActionsSettings.GESTURE_CHOP_CHOP_KEY
import org.lineageos.settings.device.SensorHelper
import org.lineageos.settings.device.SensorHelper.Companion.SENSOR_TYPE_MMI_CHOP_CHOP
import org.lineageos.settings.device.TorchHelper

class ChopForTorch(
    context: Context,
    private val sharedPreferences: SharedPreferences,
    private val sensorHelper: SensorHelper,
    private val torchHelper: TorchHelper,
) : UpdatedStateNotifier {

    private val vibrator = context.getSystemService(Vibrator::class.java)
    private val chopChopSensor: Sensor = sensorHelper.getSensor(SENSOR_TYPE_MMI_CHOP_CHOP)!!
    private val proximitySensor: Sensor = sensorHelper.getSensor(Sensor.TYPE_PROXIMITY)!!

    private val handler = Handler(Looper.getMainLooper())

    private var isEnabled = false
    private var proxCheckPending = false

    @Synchronized
    override fun updateState() {
        val enabled = sharedPreferences.getBoolean(GESTURE_CHOP_CHOP_KEY, true)
        if (enabled == isEnabled) {
            return
        }
        if (enabled) {
            Log.d(TAG, "Enabling")
            sensorHelper.registerListener(chopChopSensor, chopChopListener)
        } else {
            Log.d(TAG, "Disabling")
            sensorHelper.unregisterListener(chopChopListener)
            cancelProxCheck()
        }
        isEnabled = enabled
    }

    private fun cancelProxCheck() {
        handler.removeCallbacks(proxTimeout)
        sensorHelper.unregisterListener(proximityListener)
        proxCheckPending = false
    }

    @Synchronized
    private fun finishProxCheck(proxIsCovered: Boolean) {
        if (!proxCheckPending) return
        cancelProxCheck()

        if (proxIsCovered) {
            Log.d(TAG, "proximity sensor covered, ignoring chop-chop")
            return
        }
        if (torchHelper.toggle()) {
            vibrator.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private val proxTimeout = Runnable {
        Log.d(TAG, "no proximity reading, assuming uncovered")
        finishProxCheck(false)
    }

    private val chopChopListener =
        object : SensorEventListener {
            @Synchronized
            override fun onSensorChanged(event: SensorEvent) {
                Log.d(TAG, "chop chop triggered")
                if (proxCheckPending) return
                proxCheckPending = true
                sensorHelper.registerListener(proximitySensor, proximityListener)
                handler.postDelayed(proxTimeout, PROX_TIMEOUT_MS)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }

    private val proximityListener =
        object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val maxRange = kotlin.math.round(proximitySensor.maximumRange * 10f) / 10f
                finishProxCheck(event.values[0] < maxRange)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }

    companion object {
        private const val TAG = "ChopForTorch"
        private const val PROX_TIMEOUT_MS = 500L
    }
}
