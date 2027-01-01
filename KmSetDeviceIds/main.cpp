/*
 * SPDX-FileCopyrightText: 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

#include <android-base/logging.h>
#include <android-base/properties.h>

#include "KMHal.h"
#include "ModemIds.h"

using ::android::base::GetProperty;
using ::android::base::InitLogging;

namespace {

std::string getAttestationProperty(const std::string& name) {
    if (auto value = GetProperty("ro.product." + name + "_for_attestation", ""); !value.empty()) {
        return value;
    }
    std::string fallback = "ro.product.vendor." + name;
    return GetProperty(fallback, fallback + " unavailable");
}

}  // namespace

int main(int argc, char** argv) {
    InitLogging(argv);

    bool force = argc == 3 && std::string(argv[2]) == "--force";
    if (argc != 2 && !force) {
        LOG(ERROR) << "Usage: " << argv[0] << " <serialno> [--force]";
        return 1;
    }

    ModemIds modem = fetchModemIds();

    DeviceInfo expected = {
            .brand = getAttestationProperty("brand"),
            .device = getAttestationProperty("device"),
            .product = getAttestationProperty("name"),
            .serial = argv[1],
            .imei = modem.imei,
            .imei2 = modem.imei2,
            .meid = modem.meid,
            .manufacturer = getAttestationProperty("manufacturer"),
            .model = getAttestationProperty("model"),
    };
    LOG(INFO) << "Device info:\n" << expected.format();

    auto km = KMHal::open();
    if (!km) return 1;

    auto result = km->getDeviceInfo();
    if (!result) return 1;

    if (auto* current = std::get_if<DeviceInfo>(&*result)) {
        if (current->matches(expected)) {
            LOG(INFO) << "Device IDs are already provisioned and match.";
            return 0;
        }
        LOG(WARNING) << "Device IDs are already provisioned and differ:\n" << current->format();
        if (!force) {
            return 0;
        }
        LOG(INFO) << "Reprovisioning (--force).";
    } else {
        LOG(INFO) << "Device info not provisioned (" << std::get<std::string>(*result)
                  << "), provisioning.";
    }

    if (int32_t ret = km->provisionDeviceIds(expected)) {
        LOG(ERROR) << "IKMHal_provisionDeviceIdsWithDualImei failed: " << ret;
        return 1;
    }
    LOG(INFO) << "Device info provisioning complete.";

    result = km->getDeviceInfo();
    if (!result) return 1;
    if (auto* err = std::get_if<std::string>(&*result)) {
        LOG(ERROR) << "Failed to read back device info: " << *err;
        return 1;
    }
    if (const auto& current = std::get<DeviceInfo>(*result); !current.matches(expected)) {
        LOG(ERROR) << "Provisioned device IDs differ:\n" << current.format();
        return 1;
    }
    LOG(INFO) << "Device IDs have been verified on the device.";
    return 0;
}
