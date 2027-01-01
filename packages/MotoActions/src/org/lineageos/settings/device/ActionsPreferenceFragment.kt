/*
 * SPDX-FileCopyrightText: 2015-2016 The CyanogenMod Project
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.device

import android.os.Bundle
import android.view.MenuItem
import androidx.preference.ListPreference
import androidx.preference.PreferenceCategory
import com.android.settingslib.widget.SettingsBasePreferenceFragment

class ActionsPreferenceFragment : SettingsBasePreferenceFragment() {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.actions_panel, rootKey)

        val backTapCategory: PreferenceCategory? = findPreference(BACK_TAP_CATEGORY_KEY)
        if (SensorHelper(requireContext()).getSensor(SensorHelper.SENSOR_TYPE_MMI_TAP) == null) {
            backTapCategory?.let { preferenceScreen.removePreference(it) }
            return
        }

        val actionPreference: ListPreference? =
            findPreference(MotoActionsSettings.GESTURE_BACK_TAP_ACTION_KEY)
        val appPreference: AppPickerPreference? =
            findPreference(MotoActionsSettings.GESTURE_BACK_TAP_APP_KEY)

        val currentAction =
            actionPreference?.value ?: MotoActionsSettings.BACK_TAP_ACTION_SCREENSHOT
        appPreference?.isVisible = currentAction == MotoActionsSettings.BACK_TAP_ACTION_LAUNCH_APP

        actionPreference?.setOnPreferenceChangeListener { _, newValue ->
            appPreference?.isVisible =
                newValue as? String == MotoActionsSettings.BACK_TAP_ACTION_LAUNCH_APP
            true
        }
    }

    companion object {
        private const val BACK_TAP_CATEGORY_KEY = "back_tap_category"
    }

    @Deprecated("Deprecated in Java")
    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return if (item.itemId == android.R.id.home) {
            activity?.onBackPressedDispatcher?.onBackPressed()
            true
        } else {
            false
        }
    }
}
