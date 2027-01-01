/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.device.actions

import android.app.KeyguardManager
import android.app.SearchManager
import android.app.StatusBarManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraManager.TorchCallback
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import com.android.internal.util.ScreenshotHelper
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_ASSISTANT
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_CAMERA
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_LAUNCH_APP
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_MEDIA_PLAY_PAUSE
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_NOTIFICATIONS
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_SCREENSHOT
import org.lineageos.settings.device.MotoActionsSettings.BACK_TAP_ACTION_TORCH
import org.lineageos.settings.device.MotoActionsSettings.GESTURE_BACK_TAP_ACTION_KEY
import org.lineageos.settings.device.MotoActionsSettings.GESTURE_BACK_TAP_APP_KEY
import org.lineageos.settings.device.MotoActionsSettings.GESTURE_BACK_TAP_KEY
import org.lineageos.settings.device.MotoActionsSettings.GESTURE_BACK_TAP_SCREEN_OFF_KEY
import org.lineageos.settings.device.SensorHelper
import org.lineageos.settings.device.SensorHelper.Companion.SENSOR_TYPE_MMI_TAP

class BackTap(
    private val context: Context,
    private val sharedPreferences: SharedPreferences,
    private val sensorHelper: SensorHelper,
) : UpdatedStateNotifier {

    private val tapSensor: Sensor? = sensorHelper.getSensor(SENSOR_TYPE_MMI_TAP)
    private val proximitySensor: Sensor? = sensorHelper.getSensor(Sensor.TYPE_PROXIMITY)
    private val powerManager: PowerManager = context.getSystemService(PowerManager::class.java)
    private val keyguardManager: KeyguardManager =
        context.getSystemService(KeyguardManager::class.java)
    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    private val statusBarManager: StatusBarManager =
        context.getSystemService(StatusBarManager::class.java)
    private val searchManager: SearchManager = context.getSystemService(SearchManager::class.java)
    private val vibrator: Vibrator = context.getSystemService(Vibrator::class.java)
    private val cameraManager: CameraManager = context.getSystemService(CameraManager::class.java)
    private val screenshotHelper = ScreenshotHelper(context)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var screenOn = powerManager.isInteractive
    private var isListening = false
    private var proxIsCovered = false
    private var torchEnabled = false
    private var rearCameraId: String? = null
    private var lastTriggerTime = 0L

    init {
        if (tapSensor != null) {
            cameraManager.registerTorchCallback(
                object : TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        if (cameraId != rearCameraId) return
                        torchEnabled = enabled
                    }

                    override fun onTorchModeUnavailable(cameraId: String) {
                        if (cameraId != rearCameraId) return
                        torchEnabled = false
                    }
                },
                null,
            )
            runCatching {
                cameraManager.cameraIdList.forEach { cameraId ->
                    val characteristics = cameraManager.getCameraCharacteristics(cameraId)
                    val orientation = characteristics.get(CameraCharacteristics.LENS_FACING)
                    if (orientation == CameraCharacteristics.LENS_FACING_BACK) {
                        rearCameraId = cameraId
                        return@forEach
                    }
                }
            }
        }
    }

    @Synchronized
    fun onScreenStateChanged(screenOn: Boolean) {
        this.screenOn = screenOn
        updateState()
    }

    @Synchronized
    override fun updateState() {
        val sensor = tapSensor ?: return
        val enabled = sharedPreferences.getBoolean(GESTURE_BACK_TAP_KEY, false)
        val allowScreenOff = sharedPreferences.getBoolean(GESTURE_BACK_TAP_SCREEN_OFF_KEY, false)
        val shouldListen = enabled && (screenOn || allowScreenOff)
        if (shouldListen == isListening) {
            return
        }
        if (shouldListen) {
            Log.d(TAG, "Enabling")
            sensorHelper.registerListener(sensor, tapListener)
            proximitySensor?.let { sensorHelper.registerListener(it, proximityListener) }
        } else {
            Log.d(TAG, "Disabling")
            sensorHelper.unregisterListener(tapListener)
            if (proximitySensor != null) {
                sensorHelper.unregisterListener(proximityListener)
            }
            proxIsCovered = false
        }
        isListening = shouldListen
    }

    private fun wakeScreenIfNeeded() {
        if (!powerManager.isInteractive) {
            powerManager.wakeUp(SystemClock.uptimeMillis(), PowerManager.WAKE_REASON_GESTURE, TAG)
        }
    }

    private fun performAction(action: String, interactive: Boolean) {
        when (action) {
            BACK_TAP_ACTION_SCREENSHOT -> {
                if (!interactive) return
                screenshotHelper.takeScreenshot(
                    WindowManager.ScreenshotSource.SCREENSHOT_VENDOR_GESTURE,
                    mainHandler,
                    null,
                )
            }
            BACK_TAP_ACTION_MEDIA_PLAY_PAUSE -> {
                audioManager.dispatchMediaKeyEvent(
                    KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                )
                audioManager.dispatchMediaKeyEvent(
                    KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                )
            }
            BACK_TAP_ACTION_TORCH -> {
                rearCameraId?.let { id ->
                    runCatching {
                        cameraManager.setTorchMode(id, !torchEnabled)
                        torchEnabled = !torchEnabled
                    }
                }
            }
            BACK_TAP_ACTION_CAMERA -> {
                wakeScreenIfNeeded()
                val intentAction =
                    if (keyguardManager.isKeyguardLocked) {
                        MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE
                    } else {
                        MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
                    }
                val intent = Intent(intentAction).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                runCatching { context.startActivity(intent) }
                    .onFailure { Log.e(TAG, "Failed to launch camera", it) }
            }
            BACK_TAP_ACTION_NOTIFICATIONS -> {
                if (!interactive) return
                runCatching { statusBarManager.togglePanel() }
                    .onFailure { Log.e(TAG, "Failed to toggle notification shade", it) }
            }
            BACK_TAP_ACTION_ASSISTANT -> {
                wakeScreenIfNeeded()
                runCatching { searchManager.launchAssist(Bundle()) }
                    .onFailure { Log.e(TAG, "Failed to launch assistant", it) }
            }
            BACK_TAP_ACTION_LAUNCH_APP -> {
                val packageName = sharedPreferences.getString(GESTURE_BACK_TAP_APP_KEY, null)
                if (packageName.isNullOrEmpty()) return
                val intent =
                    context.packageManager.getLaunchIntentForPackage(packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                if (intent == null) {
                    Log.w(TAG, "No launch intent found for $packageName")
                    return
                }
                wakeScreenIfNeeded()
                runCatching { context.startActivity(intent) }
                    .onFailure { Log.e(TAG, "Failed to launch $packageName", it) }
            }
        }
    }

    private val tapListener =
        object : SensorEventListener {
            @Synchronized
            override fun onSensorChanged(event: SensorEvent) {
                val taps = event.values.firstOrNull()?.toInt() ?: return
                Log.d(TAG, "mot_tap event: taps=$taps")
                if (taps != 2) {
                    return
                }
                if (proxIsCovered) {
                    Log.d(TAG, "proximity sensor covered, ignoring back tap")
                    return
                }
                val now = SystemClock.elapsedRealtime()
                if (now - lastTriggerTime < TRIGGER_DEBOUNCE_MS) {
                    return
                }
                lastTriggerTime = now

                val interactive = powerManager.isInteractive
                if (
                    !interactive &&
                        !sharedPreferences.getBoolean(GESTURE_BACK_TAP_SCREEN_OFF_KEY, false)
                ) {
                    return
                }
                val action =
                    sharedPreferences.getString(
                        GESTURE_BACK_TAP_ACTION_KEY,
                        BACK_TAP_ACTION_SCREENSHOT,
                    ) ?: BACK_TAP_ACTION_SCREENSHOT
                if (
                    !interactive &&
                        (action == BACK_TAP_ACTION_SCREENSHOT ||
                            action == BACK_TAP_ACTION_NOTIFICATIONS)
                ) {
                    return
                }

                if (action == BACK_TAP_ACTION_LAUNCH_APP) {
                    val pkg = sharedPreferences.getString(GESTURE_BACK_TAP_APP_KEY, null)
                    if (pkg.isNullOrEmpty()) return
                }

                vibrator.vibrate(
                    VibrationEffect.get(VibrationEffect.EFFECT_DOUBLE_CLICK),
                    HARDWARE_FEEDBACK_VIBRATION_ATTRIBUTES,
                )
                performAction(action, interactive)
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }

    private val proximityListener =
        object : SensorEventListener {
            @Synchronized
            override fun onSensorChanged(event: SensorEvent) {
                val sensor = proximitySensor ?: return
                val maxRange = kotlin.math.round(sensor.maximumRange * 10f) / 10f
                proxIsCovered = event.values[0] < maxRange
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {}
        }

    companion object {
        private const val TAG = "BackTap"
        private const val TRIGGER_DEBOUNCE_MS = 500L
        private val HARDWARE_FEEDBACK_VIBRATION_ATTRIBUTES =
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK)
    }
}
