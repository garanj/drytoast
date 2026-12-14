#!/usr/bin/env bash
set -euo pipefail

PACKAGE_NAME="com.garan.drytoast"
MAIN_ACTIVITY="com.garan.drytoast/.MainActivity"
APK_PATH="app/build/outputs/apk/release/app-release.apk"
REPO="${GITHUB_REPOSITORY:-garanj/drytoast}"
HEAD_UPGRADE_VERSION_CODE=999999

mkdir -p build/upgrade-gate-tmp
WORK_DIR=$(mktemp -d -p build/upgrade-gate-tmp drytoast-upgrade-XXXXXX)
cleanup() {
    rm -rf "$WORK_DIR" || true
}
trap cleanup EXIT

http_download() {
    local url="$1"
    local dest="$2"
    local token="${3:-}"
    python3 - "$url" "$dest" "$token" << 'PY'
import sys, urllib.request

url, dest, token = sys.argv[1], sys.argv[2], sys.argv[3]
headers = {"User-Agent": "drytoast-ci-upgrade-gate", "Accept": "*/*"}
if "api.github.com" in url:
    headers["Accept"] = "application/vnd.github+json"
if token:
    headers["Authorization"] = f"Bearer {token}"
req = urllib.request.Request(url, headers=headers)
with urllib.request.urlopen(req, timeout=60) as resp, open(dest, "wb") as out:
    while True:
        chunk = resp.read(65536)
        if not chunk:
            break
        out.write(chunk)
PY
}

echo "=================================================================="
echo "  Dry Toast: Live Multi-Release APK Upgrade & Migration CI Gate"
echo "=================================================================="

if ! command -v adb &> /dev/null; then
    echo "ERROR: adb command not found in PATH." >&2
    exit 1
fi

# Resolve Android SDK root (env -> local.properties -> ~/Android/Sdk)
SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_ROOT" ] && [ -f "local.properties" ]; then
    SDK_ROOT=$(awk -F= '/^sdk\.dir=/ {print $2}' local.properties | tr -d '\r' || true)
fi
if [ -z "$SDK_ROOT" ] && [ -d "$HOME/Android/Sdk" ]; then
    SDK_ROOT="$HOME/Android/Sdk"
fi
if [ -z "$SDK_ROOT" ] || [ ! -d "$SDK_ROOT/build-tools" ]; then
    echo "ERROR: Could not locate Android SDK build-tools (SDK_ROOT='$SDK_ROOT')." >&2
    exit 1
fi

ZIPALIGN=$(find "$SDK_ROOT/build-tools" -maxdepth 2 -name zipalign | sort -V | tail -n 1)
APKSIGNER=$(find "$SDK_ROOT/build-tools" -maxdepth 2 -name apksigner | sort -V | tail -n 1)
AAPT2=$(find "$SDK_ROOT/build-tools" -maxdepth 2 -name aapt2 | sort -V | tail -n 1)

for tool_var in ZIPALIGN APKSIGNER AAPT2; do
    if [ -z "${!tool_var}" ] || [ ! -x "${!tool_var}" ]; then
        echo "ERROR: Required Android SDK build tool $tool_var not found under $SDK_ROOT/build-tools." >&2
        exit 1
    fi
done

DEVICE_COUNT=$(adb devices | grep -v "List" | (grep "device$" || true) | wc -l)
if [ "$DEVICE_COUNT" -eq 0 ]; then
    echo "ERROR: No active Android device or emulator detected via adb." >&2
    exit 1
fi

echo "==> Step 1: Waiting for device boot completion..."
adb wait-for-device
while [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" != "1" ]; do
    sleep 1
done

# Ensure HEAD release APK exists and carries a forward upgrade versionCode (>= HEAD_UPGRADE_VERSION_CODE)
CURRENT_HEAD_VC=0
if [ -f "$APK_PATH" ]; then
    CURRENT_HEAD_VC=$("$AAPT2" dump badging "$APK_PATH" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | head -n 1)
fi
if [ ! -f "$APK_PATH" ] || [ "${CURRENT_HEAD_VC:-0}" -lt "$HEAD_UPGRADE_VERSION_CODE" ]; then
    echo "==> Step 2: Assembling R8-minified HEAD Release APK (VERSION_CODE=$HEAD_UPGRADE_VERSION_CODE)..."
    VERSION_CODE="$HEAD_UPGRADE_VERSION_CODE" VERSION_NAME="HEAD-upgrade" ./gradlew :app:assembleRelease
else
    echo "==> Step 2: Found existing HEAD Release APK ($APK_PATH, versionCode=$CURRENT_HEAD_VC)."
fi

echo "==> Step 3: Resolving historical release chain from GitHub Releases ($REPO)..."
RELEASES_JSON="$WORK_DIR/releases.json"
AUTH_TOKEN="${GITHUB_TOKEN:-}"
if [ -z "$AUTH_TOKEN" ] && command -v gh &> /dev/null && gh auth token >/dev/null 2>&1; then
    AUTH_TOKEN=$(gh auth token 2>/dev/null || true)
fi

if ! http_download "https://api.github.com/repos/${REPO}/releases?per_page=40" "$RELEASES_JSON" "$AUTH_TOKEN"; then
    echo "    WARN: GitHub API query failed; falling back to known release tags (v0.2.4, v0.4.0, v0.5.3)."
    echo "[]" > "$RELEASES_JSON"
fi

CHAIN_FILE="$WORK_DIR/upgrade_chain.tsv"
python3 - "$RELEASES_JSON" "$REPO" > "$CHAIN_FILE" << 'PY'
import json, re, sys

releases_path, repo = sys.argv[1], sys.argv[2]
with open(releases_path, "r", encoding="utf-8") as f:
    raw_releases = json.load(f)

parsed = []
for rel in raw_releases:
    if rel.get("draft") or rel.get("prerelease"):
        continue
    tag = rel.get("tag_name", "")
    m = re.match(r"^v(\d+)\.(\d+)\.(\d+)$", tag)
    if not m:
        continue
    apk_url = None
    for asset in rel.get("assets", []):
        name = asset.get("name", "")
        if name.endswith(".apk"):
            apk_url = asset.get("browser_download_url")
            if name == f"drytoast-{tag}.apk":
                break
    if apk_url:
        ver = (int(m.group(1)), int(m.group(2)), int(m.group(3)))
        parsed.append((ver, tag, apk_url))

parsed.sort(key=lambda x: x[0])

if not parsed:
    for tag in ("v0.2.4", "v0.4.0", "v0.5.3"):
        print(f"{tag}\thttps://github.com/{repo}/releases/download/{tag}/drytoast-{tag}.apk")
    sys.exit(0)

latest_ver, latest_tag, latest_url = parsed[-1]
latest_major, latest_minor, _ = latest_ver

selected = []

if latest_major >= 1:
    prev_major_candidates = [p for p in parsed if p[0][0] == latest_major - 1]
    if prev_major_candidates:
        selected.append(prev_major_candidates[-1])
else:
    v02_candidates = [p for p in parsed if p[0][0] == 0 and p[0][1] == 2]
    if v02_candidates:
        selected.append(v02_candidates[-1])

prev_minor_candidates = [p for p in parsed if p[0][0] == latest_major and p[0][1] < latest_minor]
if prev_minor_candidates:
    cand = prev_minor_candidates[-1]
    if all(cand[1] != s[1] for s in selected):
        selected.append(cand)

if all(latest_tag != s[1] for s in selected):
    selected.append((latest_ver, latest_tag, latest_url))

for _, tag, url in selected:
    print(f"{tag}\t{url}")
PY

echo "    Selected live upgrade hops:"
awk -F'\t' '{printf "      - %s (%s)\n", $1, $2}' "$CHAIN_FILE"
echo "      - HEAD ($APK_PATH)"

# Generate ephemeral keystore so all APKs share an identical signing certificate for in-place `adb install -r`
KEYSTORE="$WORK_DIR/upgrade-ci.p12"
keytool -genkeypair \
    -keystore "$KEYSTORE" \
    -storetype PKCS12 \
    -storepass android \
    -keypass android \
    -alias upgradekey \
    -keyalg RSA \
    -keysize 2048 \
    -validity 365 \
    -dname "CN=DryToast CI Upgrade,O=DryToast,C=GB" >/dev/null 2>&1

resign_apk() {
    local input_apk="$1"
    local output_apk="$2"
    local stripped_apk="$WORK_DIR/stripped_$(basename "$output_apk")"
    local aligned_apk="$WORK_DIR/aligned_$(basename "$output_apk")"

    python3 - "$input_apk" "$stripped_apk" << 'PY'
import sys, zipfile

src, dst = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(src, "r") as zin, zipfile.ZipFile(dst, "w") as zout:
    for item in zin.infolist():
        upper = item.filename.upper()
        if upper.startswith("META-INF/") and (
            upper == "META-INF/MANIFEST.MF"
            or upper.endswith(".SF")
            or upper.endswith(".RSA")
            or upper.endswith(".DSA")
            or upper.endswith(".EC")
            or upper.startswith("META-INF/SIG-")
        ):
            continue
        data = zin.read(item.filename)
        zout.writestr(item, data)
PY

    "$ZIPALIGN" -f -p 4 "$stripped_apk" "$aligned_apk"
    "$APKSIGNER" sign \
        --ks "$KEYSTORE" \
        --ks-pass pass:android \
        --key-pass pass:android \
        --ks-key-alias upgradekey \
        --out "$output_apk" \
        "$aligned_apk"
}

grant_home_role() {
    local granted=0
    for i in {1..12}; do
        if adb shell cmd role add-role-holder android.app.role.HOME "$PACKAGE_NAME" 2>/dev/null; then
            local holders
            holders=$(adb shell cmd role get-role-holders android.app.role.HOME 2>/dev/null | tr -d '\r')
            if [[ "$holders" == *"$PACKAGE_NAME"* ]]; then
                granted=1
                break
            fi
        fi
        sleep 1
    done
    if [ "$granted" -ne 1 ]; then
        echo "ERROR: Failed to grant android.app.role.HOME to $PACKAGE_NAME!" >&2
        exit 1
    fi
}

verify_hop_runtime() {
    local label="$1"
    adb shell am wait-for-broadcast-idle >/dev/null 2>&1 || true
    adb shell am start -W -n "$MAIN_ACTIVITY" >/dev/null
    adb shell input keyevent KEYCODE_HOME
    sleep 2

    local focused
    focused=$(adb shell dumpsys window 2>/dev/null | (grep -E "mCurrentFocus|mFocusedApp" || true))
    if [[ "$focused" != *"$PACKAGE_NAME"* ]]; then
        echo "ERROR [$label]: $PACKAGE_NAME lost foreground focus after install/upgrade! Focus: $focused" >&2
        adb logcat -d -t 120 >&2 || true
        exit 1
    fi

    local pid
    pid=$(adb shell pidof "$PACKAGE_NAME" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)
    if ! [[ "$pid" =~ ^[0-9]+$ ]]; then
        echo "ERROR [$label]: $PACKAGE_NAME process is not alive (PID='$pid')!" >&2
        adb logcat -d -t 120 >&2 || true
        exit 1
    fi

    # Dump live accessibility/UI tree to confirm Compose rendered cleanly without crash/blank window
    adb shell uiautomator dump /sdcard/upgrade_window_dump.xml >/dev/null 2>&1 || true
    local ui_xml
    ui_xml=$(adb shell cat /sdcard/upgrade_window_dump.xml 2>/dev/null || true)
    if [[ "$ui_xml" != *"$PACKAGE_NAME"* ]]; then
        echo "ERROR [$label]: Compose UI hierarchy did not render any $PACKAGE_NAME nodes!" >&2
        echo "$ui_xml" >&2
        exit 1
    fi

    # Assert zero uncaught exceptions or crashes for com.garan.drytoast in logcat
    local crash_log
    crash_log=$(adb logcat -d -s AndroidRuntime:E 2>/dev/null | (grep -C 6 "$PACKAGE_NAME" || true))
    if [ -n "$crash_log" ]; then
        echo "ERROR [$label]: Detected FATAL EXCEPTION in $PACKAGE_NAME during upgrade hop!" >&2
        echo "$crash_log" >&2
        exit 1
    fi

    local installed_ver
    installed_ver=$(adb shell dumpsys package "$PACKAGE_NAME" 2>/dev/null | grep -E "versionCode=|versionName=" | head -n 2 | tr '\n\r' ' ' | sed 's/  */ /g')
    echo "    SUCCESS [$label]: PID=$pid focused & rendered cleanly ($installed_ver)"
}

echo "==> Step 4: Preparing clean device baseline..."
adb shell cmd role remove-role-holder android.app.role.HOME "$PACKAGE_NAME" >/dev/null 2>&1 || true
adb uninstall "$PACKAGE_NAME" >/dev/null 2>&1 || true

HOP_INDEX=0
SUMMARY_ROWS=""

while IFS=$'\t' read -r TAG URL <&3; do
    [ -z "$TAG" ] && continue
    HOP_INDEX=$((HOP_INDEX + 1))
    RAW_APK="$WORK_DIR/raw_${TAG}.apk"
    SIGNED_APK="$WORK_DIR/signed_${TAG}.apk"

    echo "==> Hop ${HOP_INDEX}: Downloading & re-signing ${TAG} (${URL})..."
    http_download "$URL" "$RAW_APK" ""
    resign_apk "$RAW_APK" "$SIGNED_APK"

    adb logcat -c </dev/null
    if [ "$HOP_INDEX" -eq 1 ]; then
        echo "    Installing baseline release ${TAG}..."
        adb install -r -g "$SIGNED_APK" </dev/null
        grant_home_role </dev/null
    else
        echo "    Upgrading in-place (-r) to ${TAG}..."
        adb install -r -g "$SIGNED_APK" </dev/null
    fi
    verify_hop_runtime "$TAG" </dev/null
    SUMMARY_ROWS="${SUMMARY_ROWS}| **Hop ${HOP_INDEX}** | \`${TAG}\` | ✅ In-place install & UI verified |\n"
done 3< "$CHAIN_FILE"

HOP_INDEX=$((HOP_INDEX + 1))
SIGNED_HEAD_APK="$WORK_DIR/signed_HEAD.apk"
echo "==> Final Hop ${HOP_INDEX}: Re-signing & upgrading in-place (-r) to HEAD R8 Release APK..."
resign_apk "$APK_PATH" "$SIGNED_HEAD_APK"
adb logcat -c
adb install -r -g "$SIGNED_HEAD_APK"
verify_hop_runtime "HEAD (R8 Release)"
SUMMARY_ROWS="${SUMMARY_ROWS}| **Final Hop ${HOP_INDEX}** | \`HEAD (R8 app-release.apk)\` | ✅ Over-the-top upgrade, Home role & UI verified |\n"

if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    {
        echo ""
        echo "### 🔄 Live Release Upgrade Migration Gate"
        echo "| Stage | Version | Status |"
        echo "| :--- | :--- | :--- |"
        printf "%b" "$SUMMARY_ROWS"
    } >> "$GITHUB_STEP_SUMMARY"
fi

echo "=================================================================="
echo "  SUCCESS: All ${HOP_INDEX} live release upgrade hops passed cleanly!"
echo "=================================================================="
