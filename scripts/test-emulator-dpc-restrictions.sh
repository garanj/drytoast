#!/usr/bin/env bash
set -euo pipefail

echo "=========================================================="
echo "  Dry Toast: Device Owner Managed App Restrictions Probe"
echo "=========================================================="

APP_PKG="com.garan.drytoast"
ADMIN_COMPONENT="${APP_PKG}/.dpc.DryToastDeviceAdminReceiver"
DUMMY_PKG="com.garan.drytoast.fixtures.dummy"
TEST_CLASS="com.garan.drytoast.dpc.DpcAppRestrictionsInstrumentedTest"

cleanup() {
    echo "==> Cleaning up Device Owner state and fixture APK..."
    adb shell am broadcast \
        -a com.garan.drytoast.action.DEACTIVATE_HARDENED_MODE \
        -n "${APP_PKG}/.dpc.DryToastDeviceAdminReceiver" >/dev/null 2>&1 || true
    sleep 2
    adb shell dpm remove-active-admin "${ADMIN_COMPONENT}" >/dev/null 2>&1 || true
    adb uninstall "${DUMMY_PKG}" >/dev/null 2>&1 || true
}
trap cleanup EXIT

echo "==> Step 1: Installing fixture dummy-app, debug APK, and androidTest APK..."
# Prior upgrade-hop test leaves the release APK (versionCode=999999) installed; remove it first
# so the debug APK + androidTest APK install cleanly with matching debug signing keys.
adb uninstall "${APP_PKG}" >/dev/null 2>&1 || true
adb uninstall "${APP_PKG}.test" >/dev/null 2>&1 || true
adb install -r -g fixtures/dummy-app/build/outputs/apk/debug/dummy-app-debug.apk
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

echo "==> Step 2: Provisioning Dry Toast as Device Owner..."
adb shell dpm set-device-owner "${ADMIN_COMPONENT}"

echo "==> Step 3: Running ${TEST_CLASS}..."
OUTPUT=$(adb shell am instrument -w -e class "${TEST_CLASS}" \
    "${APP_PKG}.test/androidx.test.runner.AndroidJUnitRunner")
echo "${OUTPUT}"

if ! echo "${OUTPUT}" | grep -q "OK (1 test)"; then
    echo "::error::Device Owner Managed App Restrictions probe did not report OK (1 test)!" >&2
    exit 1
fi

echo "=========================================================="
echo "  DEVICE OWNER MANAGED APP RESTRICTIONS PROBE PASSED!"
echo "=========================================================="
