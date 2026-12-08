#!/usr/bin/env node
/**
 * Verifies:
 * 1. `site/console/hmac.js` pure-JS HMAC-SHA256 matches Node's native OpenSSL
 *    `crypto.createHmac("sha256", ...)` and Web Crypto `crypto.subtle` across
 *    diverse domains, timestamps, and 3-digit challenges.
 * 2. `site/console/drytoast-console.html` is 100% self-contained (zero external
 *    scripts/stylesheets/favicon URLs, zero relative `/console` nav links),
 *    contains all expected panes/IDs/embedded assets, and has valid JS syntax
 *    in every inline `<script>` block.
 */

import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import vm from "node:vm";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const require = createRequire(import.meta.url);
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const rootDir = path.resolve(__dirname, "..");

const SECRET = "drytoast-v1-shared-totp-key-9f4b2c8e1d7a6053c8b4e2f1a9d07635";
const hmacMod = require(path.join(rootDir, "site/console/hmac.js"));

function referenceCode(domain, challenge, epochMillis) {
  const bucket = Math.floor(epochMillis / 300000);
  const msg = `${bucket}:${domain}:${challenge}`;
  const digest = crypto.createHmac("sha256", SECRET).update(msg, "utf8").digest();
  const uint31 = digest.readUInt32BE(0) & 0x7fffffff;
  return String(uint31 % 1000000).padStart(6, "0");
}

// 1. Verify pure-JS HMAC-SHA256 & async Web Crypto path across 60+ vectors
const domains = ["settings-lock", "hardened-disable"];
const timestamps = [
  0,
  299999,
  300000,
  1700000000000,
  1765196400000,
  1796731898630,
  2000000000000,
];
const challenges = ["000", "007", "123", "456", "789", "999"];

let checked = 0;
for (const domain of domains) {
  for (const ts of timestamps) {
    for (const challenge of challenges) {
      const expected = referenceCode(domain, challenge, ts);
      const syncActual = hmacMod.computeUnlockCodeSync(domain, challenge, ts);
      const asyncActual = await hmacMod.computeUnlockCode(domain, challenge, ts);
      assert.equal(syncActual, expected, `sync mismatch for ${domain}:${challenge}@${ts}`);
      assert.equal(asyncActual, expected, `async mismatch for ${domain}:${challenge}@${ts}`);
      assert.match(syncActual, /^\d{6}$/);
      checked++;
    }
  }
}
console.log(`PASS: ${checked} HMAC-SHA256 challenge vectors matched OpenSSL + Web Crypto + pure-JS.`);

// 2. Verify standalone offline HTML invariants
const offlinePath = path.join(rootDir, "site/console/drytoast-console.html");
assert.ok(fs.existsSync(offlinePath), "site/console/drytoast-console.html must exist");
const html = fs.readFileSync(offlinePath, "utf8");

assert.ok(!/<script[^>]+src=/i.test(html), "Offline console must not contain external <script src=...>");
assert.ok(!/<link[^>]+rel="stylesheet"/i.test(html), "Offline console must not contain external stylesheets");
assert.ok(!/href="\/favicon\.svg"/i.test(html), "Offline console must inline favicon as data URI");
assert.ok(!/href="\/console/i.test(html), "Offline console must not contain /console navigation links");

for (const requiredId of [
  'data-console-pane="settings"',
  'data-console-pane="hardening"',
  'id="settings-challenge-input"',
  'id="settings-response-output"',
  'id="hardened-challenge-input"',
  'id="hardened-response-output"',
  'id="provision-qr-box"',
  "EMBEDDED_PROVISIONING_PAYLOAD",
  "PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME",
  "DryToastHmac",
  "DryToastQr",
  "DryToastWebAdb",
]) {
  assert.ok(html.includes(requiredId), `Offline console missing required token: ${requiredId}`);
}

// 3. Syntax-check every inline <script> block in the generated HTML
const scriptBlocks = [...html.matchAll(/<script>([\s\S]*?)<\/script>/g)];
assert.ok(scriptBlocks.length >= 5, `Expected >= 5 inline script blocks, got ${scriptBlocks.length}`);
scriptBlocks.forEach((match, idx) => {
  try {
    new vm.Script(match[1], { filename: `drytoast-console.html#script-${idx}` });
  } catch (err) {
    assert.fail(`Syntax error in inline script #${idx}: ${err.message}`);
  }
});
console.log(`PASS: site/console/drytoast-console.html passed all offline self-containment & ${scriptBlocks.length} JS syntax checks.`);
