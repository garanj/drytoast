#!/usr/bin/env python3
"""
Builds a single-file, zero-dependency offline Dry Toast Console at
`site/console/drytoast-console.html` from the live console sources.

The generated file bundles both:
  - 01 · Settings Lock (QR + 6-digit HMAC-SHA256 code + ADB commands)
  - 02 · Hardened Mode (6-Tap QR with embedded release payload, WebUSB/ADB
    enable wizard, and Disable QR + 6-digit HMAC-SHA256 code + ADB command)

It uses zero external scripts, stylesheets, fonts, or network fetches when
opened via `file://`, and includes a pure-JS HMAC-SHA256 fallback for browsers
that disable `crypto.subtle` on `file://` origins.
"""

from __future__ import annotations

import json
import re
import urllib.parse
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SITE_DIR = ROOT / "site"
CONSOLE_DIR = SITE_DIR / "console"
SETTINGS_HTML = CONSOLE_DIR / "index.html"
HARDENING_HTML = CONSOLE_DIR / "hardening" / "index.html"
HMAC_JS = CONSOLE_DIR / "hmac.js"
QRCODE_JS = CONSOLE_DIR / "qrcode.js"
WEBADB_JS = CONSOLE_DIR / "webadb.bundle.js"
PROVISIONING_JSON = SITE_DIR / "provisioning-qr-payload.json"
FAVICON_SVG = SITE_DIR / "favicon.svg"
OUTPUT_HTML = CONSOLE_DIR / "drytoast-console.html"


def extract_between(text: str, start_marker: str, end_marker: str, label: str) -> str:
    start = text.find(start_marker)
    if start == -1:
        raise ValueError(f"Could not find start marker for {label}: {start_marker!r}")
    start += len(start_marker)
    end = text.find(end_marker, start)
    if end == -1:
        raise ValueError(f"Could not find end marker for {label}: {end_marker!r}")
    return text[start:end]


def escape_inline_script(js: str) -> str:
    return js.replace("</script>", "<\\/script>").replace("</SCRIPT>", "<\\/SCRIPT>")


def build() -> str:
    settings_raw = SETTINGS_HTML.read_text(encoding="utf-8")
    hardening_raw = HARDENING_HTML.read_text(encoding="utf-8")
    hmac_js = escape_inline_script(HMAC_JS.read_text(encoding="utf-8"))
    qrcode_js = escape_inline_script(QRCODE_JS.read_text(encoding="utf-8"))
    webadb_js = escape_inline_script(WEBADB_JS.read_text(encoding="utf-8"))
    provisioning_data = json.loads(PROVISIONING_JSON.read_text(encoding="utf-8"))
    provisioning_json_literal = escape_inline_script(json.dumps(provisioning_data, separators=(",", ":")))
    favicon_data_uri = "data:image/svg+xml," + urllib.parse.quote(FAVICON_SVG.read_text(encoding="utf-8").strip())

    # Use hardening page's full stylesheet (superset of settings lock styles)
    hardening_css = extract_between(hardening_raw, "<style>", "</style>", "hardening CSS")

    # Extract Settings Lock body (from <h1> to right before <aside class="offline-archive">)
    settings_body = extract_between(
        settings_raw,
        "<h1>Settings Lock &amp; Unlock</h1>",
        '<aside class="offline-archive"',
        "settings lock body",
    )
    settings_body = "<h1>Settings Lock &amp; Unlock</h1>" + settings_body
    settings_body = settings_body.replace('id="challenge-input"', 'id="settings-challenge-input"')
    settings_body = settings_body.replace('for="challenge-input"', 'for="settings-challenge-input"')
    settings_body = settings_body.replace('id="response-output"', 'id="settings-response-output"')

    # Extract Hardened Mode body (from <h1> to right before <aside class="offline-archive">)
    hardening_body = extract_between(
        hardening_raw,
        "<h1>Hardened Mode (Device Owner)</h1>",
        '<aside class="offline-archive"',
        "hardening body",
    )
    hardening_body = "<h1>Hardened Mode (Device Owner)</h1>" + hardening_body
    hardening_body = hardening_body.replace('id="challenge-input"', 'id="hardened-challenge-input"')
    hardening_body = hardening_body.replace('for="challenge-input"', 'for="hardened-challenge-input"')
    hardening_body = hardening_body.replace('id="response-output"', 'id="hardened-response-output"')

    # Extract Hardened Mode inline logic script (after webadb.bundle.js)
    hardening_script = extract_between(
        hardening_raw,
        '<script src="/console/webadb.bundle.js?v=1"></script>\n  <script>',
        "</script>\n</body>",
        "hardening inline script",
    )
    # Scope hardening script IDs and make 6-Tap QR work offline immediately
    hardening_script = hardening_script.replace(
        'document.getElementById("challenge-input")',
        'document.getElementById("hardened-challenge-input")',
    )
    hardening_script = hardening_script.replace(
        'document.getElementById("response-output")',
        'document.getElementById("hardened-response-output")',
    )

    # Replace network-only QR fetch with embedded payload + optional HTTPS refresh
    old_qr_block = (
        '      // Dynamically refresh 6-Tap QR from /provisioning-qr-payload.json so it always matches the latest release\n'
        '      const qrBox = document.getElementById("provision-qr-box");\n'
        '      if (qrBox && window.DryToastQr) {\n'
        '        fetch("/provisioning-qr-payload.json", { cache: "no-store" })\n'
        '          .then(function (res) { return res.ok ? res.json() : null; })\n'
        '          .then(function (data) {\n'
        '            if (data) {\n'
        '              qrBox.innerHTML = window.DryToastQr.renderQrSvg(JSON.stringify(data), 4);\n'
        '            }\n'
        '          })\n'
        '          .catch(function () {});\n'
        '      }'
    )
    if old_qr_block not in hardening_script:
        raise ValueError("Could not find 6-Tap QR fetch block in hardening/index.html")
    new_qr_block = (
        '      // Render embedded 6-Tap QR payload immediately so this file works 100% offline\n'
        '      const EMBEDDED_PROVISIONING_PAYLOAD = ' + provisioning_json_literal + ';\n'
        '      const qrBox = document.getElementById("provision-qr-box");\n'
        '      if (qrBox && window.DryToastQr) {\n'
        '        qrBox.innerHTML = window.DryToastQr.renderQrSvg(JSON.stringify(EMBEDDED_PROVISIONING_PAYLOAD), 4);\n'
        '        if (window.location.protocol === "https:" || window.location.protocol === "http:") {\n'
        '          fetch("/provisioning-qr-payload.json", { cache: "no-store" })\n'
        '            .then(function (res) { return res.ok ? res.json() : null; })\n'
        '            .then(function (data) {\n'
        '              if (data) {\n'
        '                qrBox.innerHTML = window.DryToastQr.renderQrSvg(JSON.stringify(data), 4);\n'
        '              }\n'
        '            })\n'
        '            .catch(function () {});\n'
        '        }\n'
        '      }'
    )
    hardening_script = hardening_script.replace(old_qr_block, new_qr_block, 1)

    # Clarify WebUSB behavior when opened via file://
    old_unsupported = (
        '      if (!supported) {\n'
        '        unsupportedEl.classList.remove("hidden");\n'
        '        if (fallbackDetails) fallbackDetails.open = true;\n'
        '      }'
    )
    if old_unsupported not in hardening_script:
        raise ValueError("Could not find WebUSB unsupported block in hardening/index.html")
    new_unsupported = (
        '      if (!supported) {\n'
        '        if (window.location.protocol === "file:") {\n'
        '          unsupportedEl.innerHTML = "<strong>Direct browser USB requires HTTPS</strong> (use <code>drytoast.app/console/hardening</code> in Chrome, Edge, or Brave). The terminal ADB commands below, Settings Lock QR/codes, Disable Hardened Mode QR/codes, and 6-Tap QR all work completely offline in this file.";\n'
        '        }\n'
        '        unsupportedEl.classList.remove("hidden");\n'
        '        if (fallbackDetails) fallbackDetails.open = true;\n'
        '      }'
    )
    hardening_script = hardening_script.replace(old_unsupported, new_unsupported, 1)

    offline_extra_css = """
    .offline-pill {
      margin-left: auto;
      font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
      font-size: 0.68rem;
      letter-spacing: 0.1em;
      text-transform: uppercase;
      color: #b0b0b0;
      border: 1px solid #333333;
      background: #0c0c0c;
      border-radius: 2px;
      padding: 3px 8px;
    }
    .console-pane {
      display: none;
    }
    .console-pane.active {
      display: block;
    }
    button.mode-link {
      width: 100%;
      text-align: left;
      cursor: pointer;
      font-family: inherit;
    }
    .offline-footer {
      margin-top: 28px;
      padding-top: 16px;
      border-top: 1px solid #1f1f1f;
      font-size: 0.8rem;
      color: #7a7a7a;
      line-height: 1.45;
    }
"""

    html = f"""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <meta name="robots" content="noindex, nofollow">
  <title>Dry Toast Console (Offline Standalone)</title>
  <link rel="icon" type="image/svg+xml" href="{favicon_data_uri}">
  <style>{hardening_css}{offline_extra_css}  </style>
</head>
<body>
  <main>
    <div class="header">
      <svg class="caret" viewBox="22 25 64 56" aria-hidden="true">
        <path fill="none" stroke="#ffffff" stroke-width="6.5" stroke-linejoin="round" d="M35,77 C33.3,77 32,75.7 32,74 L32,48 C27.5,46.8 25.5,43 26.5,38.5 C27.8,32.5 36.5,29 54,29 C71.5,29 80.2,32.5 81.5,38.5 C82.5,43 80.5,46.8 76,48 L76,74 C76,75.7 74.7,77 73,77 Z"/>
      </svg>
      <span class="eyebrow">Dry Toast Console</span>
      <span class="offline-pill">Standalone Offline Copy</span>
    </div>

    <nav class="mode-switcher" role="tablist" aria-label="Console mode selector">
      <button type="button" class="mode-link active" role="tab" aria-selected="true" data-console-mode="settings">
        <span class="mode-link-title">01 · Settings Lock</span>
        <span class="mode-link-desc">Stop changes to settings &amp; profiles within Dry Toast</span>
      </button>
      <button type="button" class="mode-link" role="tab" aria-selected="false" data-console-mode="hardening">
        <span class="mode-link-title">02 · Hardened Mode</span>
        <span class="mode-link-desc">Stop disabling Dry Toast &amp; enforce OS-level app suspension</span>
      </button>
    </nav>

    <div class="console-pane active" data-console-pane="settings">
      {settings_body.strip()}
    </div>

    <div class="console-pane" data-console-pane="hardening">
      {hardening_body.strip()}
    </div>

    <footer class="offline-footer">
      Self-contained offline copy of the Dry Toast Console. Runs 100% locally in your browser with zero external scripts, servers, or accounts.
    </footer>
  </main>

  <script>{hmac_js}</script>
  <script>{qrcode_js}</script>
  <script>{webadb_js}</script>
  <script>
    (function () {{
      // Top-level standalone mode switcher (Settings Lock vs Hardened Mode)
      const modeBtns = document.querySelectorAll("[data-console-mode]");
      const modePanes = document.querySelectorAll("[data-console-pane]");
      function activateMode(mode) {{
        modeBtns.forEach(function (btn) {{
          const isMatch = btn.getAttribute("data-console-mode") === mode;
          btn.classList.toggle("active", isMatch);
          btn.setAttribute("aria-selected", isMatch ? "true" : "false");
        }});
        modePanes.forEach(function (pane) {{
          pane.classList.toggle("active", pane.getAttribute("data-console-pane") === mode);
        }});
      }}
      modeBtns.forEach(function (btn) {{
        btn.addEventListener("click", function () {{
          activateMode(btn.getAttribute("data-console-mode"));
        }});
      }});
      const hash = window.location.hash;
      if (hash === "#hardening" || hash === "#disable" || hash === "#usb" || hash === "#qr") {{
        activateMode("hardening");
      }}

      // Settings Lock Challenge-Response HMAC-SHA256 generator (domain "settings-lock")
      const settingsInput = document.getElementById("settings-challenge-input");
      const settingsOutput = document.getElementById("settings-response-output");
      async function updateSettingsCode() {{
        const cleaned = settingsInput.value.replace(/\\D/g, "").slice(0, 3);
        if (settingsInput.value !== cleaned) {{
          settingsInput.value = cleaned;
        }}
        if (cleaned.length !== 3) {{
          settingsOutput.textContent = "· · · · · ·";
          settingsOutput.classList.add("placeholder");
          return;
        }}
        const code = await window.DryToastHmac.computeUnlockCode("settings-lock", cleaned, Date.now());
        settingsOutput.textContent = code.split("").join(" ");
        settingsOutput.classList.remove("placeholder");
      }}
      settingsInput.addEventListener("input", updateSettingsCode);
      setInterval(updateSettingsCode, 15000);
    }})();
  </script>
  <script>{hardening_script}</script>
</body>
</html>
"""
    return html


def main() -> None:
    html = build()
    OUTPUT_HTML.write_text(html, encoding="utf-8")
    size_kb = OUTPUT_HTML.stat().st_size / 1024.0
    print(f"Wrote {OUTPUT_HTML.relative_to(ROOT)} ({size_kb:.1f} KB)")


if __name__ == "__main__":
    main()
