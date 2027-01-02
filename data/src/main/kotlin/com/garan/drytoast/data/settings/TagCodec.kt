package com.garan.drytoast.data.settings

import com.garan.drytoast.core.model.BarcodeSymbology
import com.garan.drytoast.core.model.BarcodeTagHasher
import com.garan.drytoast.core.model.DayOfWeek
import com.garan.drytoast.core.model.NfcTagEntry
import com.garan.drytoast.core.model.NfcTrigger
import com.garan.drytoast.core.model.NfcTriggerMode
import com.garan.drytoast.core.model.ProfileTrigger
import com.garan.drytoast.core.model.RegisteredTag
import com.garan.drytoast.core.model.TimeOfDay
import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON wire-format encoder/decoder for unified physical `Tag` triggers (`"type": "NFC"` for full
 * `v0.1`–`v0.8.5` backward compatibility) and salted `PBKDF2-HMAC-SHA256` [RegisteredTag.Barcode]
 * verifiers.
 */
internal object TagCodec {

    fun serializeBarcodeTag(tag: RegisteredTag.Barcode): JSONObject = JSONObject().apply {
        put("id", tag.id)
        put("symbology", tag.symbology.name)
        put("saltBase64", tag.saltBase64)
        put("verifierHashBase64", tag.verifierHashBase64)
        put("maskedTail", tag.maskedTail)
        put("label", tag.label)
        put("kdfIterations", tag.kdfIterations)
    }

    fun deserializeBarcodeTag(obj: JSONObject?): RegisteredTag.Barcode? {
        if (obj == null) return null
        val id = obj.optString("id", "").trim()
        val symbology = runCatching {
            BarcodeSymbology.valueOf(obj.optString("symbology", ""))
        }.getOrNull() ?: return null
        val saltBase64 = obj.optString("saltBase64", "").trim()
        val verifierHashBase64 = obj.optString("verifierHashBase64", "").trim()
        if (id.isEmpty() || saltBase64.isEmpty() || verifierHashBase64.isEmpty()) return null
        val kdfIterations = if (obj.has("kdfIterations") && !obj.isNull("kdfIterations")) {
            val rawIter = obj.opt("kdfIterations")
            if (rawIter is Number) rawIter.toInt() else return null
        } else {
            BarcodeTagHasher.DEFAULT_ITERATIONS
        }
        return runCatching {
            RegisteredTag.Barcode(
                id = id,
                symbology = symbology,
                saltBase64 = saltBase64,
                verifierHashBase64 = verifierHashBase64,
                maskedTail = obj.optString("maskedTail", "").trim(),
                label = obj.optString("label", "").trim(),
                kdfIterations = kdfIterations,
            )
        }.getOrNull()?.takeIf(BarcodeTagHasher::isValidBase64Verifier)
    }

    fun serializeBarcodeTagString(tag: RegisteredTag.Barcode?): String =
        tag?.let(::serializeBarcodeTag)?.toString().orEmpty()

    fun deserializeBarcodeTagString(raw: String?): RegisteredTag.Barcode? {
        if (raw.isNullOrBlank()) return null
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        return deserializeBarcodeTag(obj)
    }

    fun serializeNfcTrigger(nfc: NfcTrigger, triggerObj: JSONObject) {
        triggerObj.put("type", "NFC")
        triggerObj.put("mode", nfc.mode.name)
        triggerObj.put("durationMinutes", nfc.durationMinutes)
        if (nfc.maxDailyUses != null) {
            triggerObj.put("maxDailyUses", nfc.maxDailyUses)
        }
        val autoLockDaysArray = JSONArray()
        nfc.autoLockDays.forEach { autoLockDaysArray.put(it.name) }
        triggerObj.put("autoLockDays", autoLockDaysArray)
        triggerObj.put("autoLockHour", nfc.autoLockTime.hour)
        triggerObj.put("autoLockMinute", nfc.autoLockTime.minute)
        val endTime = nfc.autoLockEndTime
        if (endTime != null) {
            triggerObj.put("autoLockEndHour", endTime.hour)
            triggerObj.put("autoLockEndMinute", endTime.minute)
            triggerObj.put("autoLockSafetyMinutes", nfc.autoLockNominalMinutes)
            triggerObj.put("autoLockTagOnly", false)
        } else {
            triggerObj.put("autoLockTagOnly", true)
        }
        triggerObj.put("lockSettingsWhileActive", nfc.lockSettingsWhileActive)

        val tagsArray = JSONArray()
        for (tag in nfc.tags) {
            val tagObj = JSONObject()
            tagObj.put("uid", tag.normalizedUid)
            tagObj.put("label", tag.label)
            tagsArray.put(tagObj)
        }
        triggerObj.put("tags", tagsArray)

        if (nfc.barcodeTags.isNotEmpty()) {
            val barcodeArray = JSONArray()
            for (bc in nfc.barcodeTags) {
                barcodeArray.put(serializeBarcodeTag(bc))
            }
            triggerObj.put("barcodeTags", barcodeArray)
        }
    }

    fun deserializeNfcTrigger(triggerObj: JSONObject): ProfileTrigger.Nfc {
        val mode = runCatching {
            NfcTriggerMode.valueOf(triggerObj.optString("mode", NfcTriggerMode.TOGGLE_ON_TAP.name))
        }.getOrDefault(NfcTriggerMode.TOGGLE_ON_TAP)
        val durationMinutes = triggerObj.optInt("durationMinutes", NfcTrigger.DEFAULT_DURATION_MINUTES)
            .coerceIn(NfcTrigger.MIN_DURATION_MINUTES, NfcTrigger.MAX_DURATION_MINUTES)
        val maxDailyUses = if (triggerObj.has("maxDailyUses") && !triggerObj.isNull("maxDailyUses")) {
            triggerObj.optInt("maxDailyUses", 0)
                .takeIf { it >= NfcTrigger.MIN_DAILY_USES }
                ?.coerceIn(NfcTrigger.MIN_DAILY_USES, NfcTrigger.MAX_DAILY_USES)
        } else {
            null
        }
        val tags = ArrayList<NfcTagEntry>()
        val tagsArray = triggerObj.optJSONArray("tags")
        if (tagsArray != null) {
            for (t in 0 until tagsArray.length()) {
                val tagObj = tagsArray.optJSONObject(t)
                if (tagObj != null) {
                    val normalized = NfcTagEntry.normalizeUid(tagObj.optString("uid", ""))
                    if (normalized.isNotBlank()) {
                        tags.add(NfcTagEntry(uid = normalized, label = tagObj.optString("label", "")))
                    }
                }
            }
        }
        val barcodeTags = ArrayList<RegisteredTag.Barcode>()
        val barcodeArray = triggerObj.optJSONArray("barcodeTags")
        if (barcodeArray != null) {
            for (b in 0 until barcodeArray.length()) {
                deserializeBarcodeTag(barcodeArray.optJSONObject(b))?.let(barcodeTags::add)
            }
        }
        val autoLockDays = if (triggerObj.has("autoLockDays")) {
            val arr = triggerObj.optJSONArray("autoLockDays")
            val set = LinkedHashSet<DayOfWeek>()
            if (arr != null) {
                for (d in 0 until arr.length()) {
                    runCatching { DayOfWeek.valueOf(arr.getString(d)) }.getOrNull()?.let { set.add(it) }
                }
            }
            set
        } else {
            NfcTrigger.DEFAULT_AUTO_LOCK_DAYS
        }
        val autoLockTime = TimeOfDay(
            triggerObj.optInt("autoLockHour", NfcTrigger.DEFAULT_AUTO_LOCK_TIME.hour).coerceIn(0, 23),
            triggerObj.optInt("autoLockMinute", NfcTrigger.DEFAULT_AUTO_LOCK_TIME.minute).coerceIn(0, 59),
        )
        val autoLockEndTime = when {
            triggerObj.optBoolean("autoLockTagOnly", false) -> null
            triggerObj.has("autoLockEndHour") && !triggerObj.isNull("autoLockEndHour") -> {
                val candidate = TimeOfDay(
                    triggerObj.optInt("autoLockEndHour", 17).coerceIn(0, 23),
                    triggerObj.optInt("autoLockEndMinute", 0).coerceIn(0, 59),
                )
                if (candidate == autoLockTime) NfcTrigger.defaultAutoLockEndTime(autoLockTime) else candidate
            }
            triggerObj.has("autoLockSafetyMinutes") && !triggerObj.isNull("autoLockSafetyMinutes") -> {
                val legacyMinutes = triggerObj.optInt(
                    "autoLockSafetyMinutes",
                    NfcTrigger.DEFAULT_AUTO_LOCK_SAFETY_MINUTES,
                ).coerceIn(
                    NfcTrigger.MIN_AUTO_LOCK_SAFETY_MINUTES,
                    NfcTrigger.MAX_AUTO_LOCK_SAFETY_MINUTES,
                )
                NfcTrigger.endTimeFromLegacySafetyMinutes(autoLockTime, legacyMinutes)
            }
            else -> NfcTrigger.defaultAutoLockEndTime(autoLockTime)
        }
        val lockSettingsWhileActive = if (triggerObj.has("lockSettingsWhileActive")) {
            triggerObj.optBoolean("lockSettingsWhileActive", mode == NfcTriggerMode.AUTO_LOCK)
        } else {
            mode == NfcTriggerMode.AUTO_LOCK
        }
        return ProfileTrigger.Nfc(
            NfcTrigger(
                tags = tags,
                barcodeTags = barcodeTags,
                mode = mode,
                durationMinutes = durationMinutes,
                maxDailyUses = maxDailyUses,
                autoLockDays = autoLockDays,
                autoLockTime = autoLockTime,
                autoLockEndTime = autoLockEndTime,
                lockSettingsWhileActive = lockSettingsWhileActive,
            ),
        )
    }
}
