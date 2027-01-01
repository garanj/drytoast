#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TARGET_JSON="${ROOT_DIR}/site/provisioning-qr-payload.json"
LOCAL_RELEASE_JSON="${ROOT_DIR}/release-dist/provisioning-qr-payload.json"
LATEST_URL="https://github.com/garanj/drytoast/releases/latest/download/provisioning-qr-payload.json"

validate_payload() {
  python3 - "$1" <<'PY'
import json, sys
data = json.load(open(sys.argv[1], encoding="utf-8"))
url = data.get("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION", "")
checksum = data.get("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_CHECKSUM", "")
if not (isinstance(url, str) and url.startswith("https://") and isinstance(checksum, str) and len(checksum) >= 32):
    raise SystemExit(1)
PY
}

if [[ "${GITHUB_ACTIONS:-}" == "true" && -f "${LOCAL_RELEASE_JSON}" ]] && validate_payload "${LOCAL_RELEASE_JSON}"; then
  cp "${LOCAL_RELEASE_JSON}" "${TARGET_JSON}"
  echo "[sync_latest_provisioning_qr] Copied CI release-dist/provisioning-qr-payload.json"
else
  TMP_JSON="$(mktemp)"
  trap 'rm -f "${TMP_JSON}"' EXIT
  if curl -fsSL "${LATEST_URL}" -o "${TMP_JSON}" && validate_payload "${TMP_JSON}"; then
    cp "${TMP_JSON}" "${TARGET_JSON}"
    echo "[sync_latest_provisioning_qr] Synced latest GitHub release provisioning-qr-payload.json"
  else
    echo "[sync_latest_provisioning_qr] Warning: could not fetch valid payload from ${LATEST_URL}; keeping existing ${TARGET_JSON}" >&2
  fi
fi

python3 "${ROOT_DIR}/scripts/build_offline_console.py"
