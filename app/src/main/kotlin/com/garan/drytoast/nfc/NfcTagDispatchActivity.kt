package com.garan.drytoast.nfc

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import androidx.core.content.IntentCompat
import com.garan.drytoast.DryToastAppContainer
import com.garan.drytoast.core.model.NfcTagEntry

/**
 * Zero-UI (`Theme.NoDisplay`) activity registered for `android.nfc.action.NDEF_DISCOVERED`
 * (`drytoast://tag`).
 *
 * When a provisioned Dry Toast NFC tag is tapped anywhere in the OS (on the home screen or while
 * another app is open), Android routes the tag intent here without needing `enableReaderMode()`
 * on `MainActivity`—preserving Google Wallet Host Card Emulation (HCE) and standard NDEF URL/key
 * tag discovery on the home screen.
 */
class NfcTagDispatchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        finish()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleIntent(intent)
        finish()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val container = DryToastAppContainer.from(this)
        val readerSource = container.nfcReaderSource
        val tag: Tag? = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java)
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val rawUid: String? = when {
            tag?.id != null && tag.id.isNotEmpty() -> NfcTagEntry.formatUidBytes(tag.id)
            isDebuggable -> intent.getStringExtra(EXTRA_TEST_TAG_UID)
            else -> null
        }
        if (!rawUid.isNullOrBlank()) {
            if (readerSource.hasActiveRegistrationListener || readerSource.hasActiveScanCollectors) {
                readerSource.dispatchScannedUid(rawUid)
            } else {
                container.processBackgroundNfcTagScan(rawUid)
            }
        }
    }

    companion object {
        const val EXTRA_TEST_TAG_UID = "com.garan.drytoast.extra.TEST_TAG_UID"
    }
}
