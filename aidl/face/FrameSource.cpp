/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include "FrameSource.h"

namespace aidl::android::hardware::biometrics::face {

std::unique_ptr<FrameSource> createFrameSource() {
    // AIDL camera provider (rtwo and newer) or HIDL provider@2.4 (dubai and the
    // other sm7325 phones).
    if (auto aidl = createProviderFrameSource()) return aidl;
    return createHidlProviderFrameSource();
}

}  // namespace aidl::android::hardware::biometrics::face
