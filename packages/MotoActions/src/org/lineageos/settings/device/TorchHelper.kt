/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.device

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraManager.TorchCallback
import android.os.Handler
import android.os.Looper
import android.util.Log

class TorchHelper(context: Context) {

    private val cameraManager = context.getSystemService(CameraManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val torchStates = mutableMapOf<String, Boolean>()

    private var torchCameraId: String? = null

    private val torchCallback =
        object : TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                synchronized(this@TorchHelper) {
                    if (torchCameraId == null) {
                        torchCameraId = findTorchCameraId()
                    }
                    torchStates[cameraId] = enabled
                }
            }

            override fun onTorchModeUnavailable(cameraId: String) {
                synchronized(this@TorchHelper) { torchStates[cameraId] = false }
            }
        }

    init {
        torchCameraId = findTorchCameraId()
        cameraManager.registerTorchCallback(torchCallback, mainHandler)
    }

    @Synchronized
    fun toggle(): Boolean {
        if (torchCameraId == null) {
            torchCameraId = findTorchCameraId()
        }
        val primaryId = torchCameraId
        val activeId =
            when {
                primaryId != null && torchStates[primaryId] == true -> primaryId
                else -> torchStates.entries.firstOrNull { it.value }?.key
            }
        val targetId = activeId ?: primaryId ?: return false
        val newState = activeId == null
        return runCatching {
                cameraManager.setTorchMode(targetId, newState)
                torchStates[targetId] = newState
                true
            }
            .onFailure { Log.w(TAG, "Failed to set torch mode for camera $targetId", it) }
            .getOrDefault(false)
    }

    private fun findTorchCameraId(): String? =
        runCatching {
                val ids = cameraManager.cameraIdList

                fun isBackFlashCamera(id: String): Boolean {
                    val cc = cameraManager.getCameraCharacteristics(id)
                    val flashAvailable = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)
                    val lensFacing = cc.get(CameraCharacteristics.LENS_FACING)
                    return flashAvailable == true &&
                        lensFacing == CameraCharacteristics.LENS_FACING_BACK
                }

                fun isLogicalCamera(id: String): Boolean {
                    val cc = cameraManager.getCameraCharacteristics(id)
                    return cc.physicalCameraIds.isNotEmpty()
                }

                ids.firstOrNull { isBackFlashCamera(it) && isLogicalCamera(it) }
                    ?: ids.firstOrNull { isBackFlashCamera(it) }
            }
            .onFailure { Log.w(TAG, "Failed to find torch camera ID", it) }
            .getOrNull()

    companion object {
        private const val TAG = "TorchHelper"
    }
}
