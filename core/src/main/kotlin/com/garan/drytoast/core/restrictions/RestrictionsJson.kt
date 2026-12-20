package com.garan.drytoast.core.restrictions

import com.garan.drytoast.core.model.RestrictionOverride
import com.garan.drytoast.core.model.RestrictionValue
import com.garan.drytoast.core.model.SavedUrlList
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Single shared JSON serializer/deserializer for Managed App Restrictions and [SavedUrlList]s,
 * preventing wire-format drift between `ConfigBackupCodec` (strict mode) and DataStore storage
 * (lenient mode).
 *
 * - **Strict mode** (`strict = true`): throws [IllegalArgumentException] on any malformed JSON,
 *   blank/duplicate ID, dangling list reference, denylisted package/key/URL, invalid `UrlListRefs`
 *   key, `blockAll` on `URLAllowlist`, or aggregate cap overflow.
 * - **Lenient mode** (`strict = false`): drops invalid or over-cap entries silently and never
 *   throws, guaranteeing corrupt storage can never brick launcher settings.
 */
object RestrictionsJson {

    /**
     * Hard ceiling for lenient decoding of legacy over-cap blobs (written before #354 enforced
     * write-side byte caps). Anything larger is treated as corruption and dropped.
     */
    private const val MAX_LENIENT_DECODE_BYTES = 16 * 1024 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    private val urlListSerializer = ListSerializer(SavedUrlListDto.serializer())
    private val baseRestrictionsSerializer = MapSerializer(
        String.serializer(),
        MapSerializer(String.serializer(), RestrictionValueDto.serializer()),
    )
    private val profileRestrictionsSerializer = MapSerializer(
        String.serializer(),
        MapSerializer(String.serializer(), RestrictionOverrideDto.serializer()),
    )

    fun encodeUrlLists(lists: List<SavedUrlList>): String {
        if (lists.isEmpty()) return ""
        val dtos = lists.map { SavedUrlListDto(id = it.id, name = it.name, entries = it.entries) }
        return json.encodeToString(urlListSerializer, dtos)
    }

    fun decodeUrlLists(raw: String, strict: Boolean): List<SavedUrlList> {
        if (raw.isBlank()) return emptyList()
        val rawBytes = raw.toByteArray(Charsets.UTF_8).size
        if (rawBytes > AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES) {
            if (strict) {
                throw IllegalArgumentException(
                    "savedUrlLists exceeds ${AppRestrictionLimits.MAX_SERIALIZED_URL_LISTS_BYTES} bytes.",
                )
            }
            // Lenient: decode and tail-truncate per item instead of wiping the whole blob (#354 P0).
            if (rawBytes > MAX_LENIENT_DECODE_BYTES) return emptyList()
        }
        val dtos = try {
            json.decodeFromString(urlListSerializer, raw)
        } catch (e: Exception) {
            if (strict) throw IllegalArgumentException("Malformed savedUrlLists JSON: ${e.message}", e)
            return emptyList()
        }
        return RestrictionByteBudget.fitUrlLists(validateAndNormalizeUrlLists(dtos, strict = strict))
    }

    fun encodeBaseRestrictions(restrictions: Map<String, Map<String, RestrictionValue>>): String {
        if (restrictions.isEmpty()) return ""
        val dtos = restrictions.entries.associate { (pkg, keys) ->
            pkg to keys.entries.associate { (k, v) -> k to v.toDto() }
        }
        return json.encodeToString(baseRestrictionsSerializer, dtos)
    }

    fun decodeBaseRestrictions(
        raw: String,
        knownUrlListIds: Set<String>,
        strict: Boolean,
    ): Map<String, Map<String, RestrictionValue>> {
        if (raw.isBlank()) return emptyMap()
        val rawBytes = raw.toByteArray(Charsets.UTF_8).size
        if (rawBytes > AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES) {
            if (strict) {
                throw IllegalArgumentException(
                    "base appRestrictions exceeds ${AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES} bytes.",
                )
            }
            // Lenient: decode and tail-truncate per item instead of wiping the whole blob (#354 P0).
            if (rawBytes > MAX_LENIENT_DECODE_BYTES) return emptyMap()
        }
        val dtos = try {
            json.decodeFromString(baseRestrictionsSerializer, raw)
        } catch (e: Exception) {
            if (strict) throw IllegalArgumentException("Malformed base appRestrictions JSON: ${e.message}", e)
            return emptyMap()
        }
        return RestrictionByteBudget.fitBaseRestrictions(
            validateBaseRestrictions(dtos, knownUrlListIds, strict = strict),
        )
    }

    fun encodeProfileRestrictions(restrictions: Map<String, Map<String, RestrictionOverride>>): String {
        if (restrictions.isEmpty()) return ""
        val dtos = restrictions.entries.associate { (pkg, keys) ->
            pkg to keys.entries.associate { (k, override) -> k to override.toDto() }
        }
        return json.encodeToString(profileRestrictionsSerializer, dtos)
    }

    fun decodeProfileRestrictions(
        raw: String,
        knownUrlListIds: Set<String>,
        strict: Boolean,
    ): Map<String, Map<String, RestrictionOverride>> {
        if (raw.isBlank()) return emptyMap()
        val rawBytes = raw.toByteArray(Charsets.UTF_8).size
        if (rawBytes > AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES) {
            if (strict) {
                throw IllegalArgumentException(
                    "profile appRestrictions exceeds ${AppRestrictionLimits.MAX_SERIALIZED_RESTRICTIONS_BYTES} bytes.",
                )
            }
            // Lenient: decode and tail-truncate per item instead of wiping the whole blob (#354 P0).
            if (rawBytes > MAX_LENIENT_DECODE_BYTES) return emptyMap()
        }
        val dtos = try {
            json.decodeFromString(profileRestrictionsSerializer, raw)
        } catch (e: Exception) {
            if (strict) throw IllegalArgumentException("Malformed profile appRestrictions JSON: ${e.message}", e)
            return emptyMap()
        }
        return RestrictionByteBudget.fitProfileRestrictions(
            validateProfileRestrictions(dtos, knownUrlListIds, strict = strict),
        )
    }

    private fun validateAndNormalizeUrlLists(dtos: List<SavedUrlListDto>, strict: Boolean): List<SavedUrlList> {
        if (strict && dtos.size > AppRestrictionLimits.MAX_URL_LISTS) {
            throw IllegalArgumentException(
                "savedUrlLists count (${dtos.size}) exceeds cap ${AppRestrictionLimits.MAX_URL_LISTS}.",
            )
        }
        val seenIds = hashSetOf<String>()
        val result = ArrayList<SavedUrlList>()
        var totalEntries = 0

        for (dto in dtos) {
            if (result.size >= AppRestrictionLimits.MAX_URL_LISTS) break
            val id = dto.id.trim()
            val name = dto.name.trim()
            if (id.isEmpty() || id.length > AppRestrictionLimits.MAX_ID_CHARS) {
                if (strict) throw IllegalArgumentException("Invalid savedUrlList id '$id'.")
                continue
            }
            if (name.isEmpty() || name.length > AppRestrictionLimits.MAX_NAME_CHARS) {
                if (strict) throw IllegalArgumentException("Invalid savedUrlList name for '$id'.")
                continue
            }
            if (!seenIds.add(id)) {
                if (strict) throw IllegalArgumentException("Duplicate savedUrlList id '$id'.")
                continue
            }
            if (strict && dto.entries.size > AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST) {
                throw IllegalArgumentException(
                    "savedUrlList '$id' exceeds ${AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST} entries.",
                )
            }

            val seenEntries = LinkedHashSet<String>()
            val cleanedEntries = ArrayList<String>()
            for (rawEntry in dto.entries) {
                val entry = rawEntry.trim()
                if (entry.isEmpty() || entry.length > AppRestrictionLimits.MAX_URL_ENTRY_CHARS) {
                    if (strict) throw IllegalArgumentException("Invalid URL entry in savedUrlList '$id'.")
                    continue
                }
                if (AppRestrictionDenylist.isUrlEntryDenylisted(entry)) {
                    if (strict) throw IllegalArgumentException("Denylisted URL entry '$entry' in '$id'.")
                    continue
                }
                if (!seenEntries.add(entry)) continue
                if (cleanedEntries.size >= AppRestrictionLimits.MAX_ENTRIES_PER_URL_LIST) break
                if (totalEntries >= AppRestrictionLimits.MAX_TOTAL_URL_ENTRIES) {
                    if (strict) {
                        throw IllegalArgumentException(
                            "Total URL entries across all lists exceeds ${AppRestrictionLimits.MAX_TOTAL_URL_ENTRIES}.",
                        )
                    }
                    break
                }
                cleanedEntries.add(entry)
                totalEntries++
            }
            result.add(SavedUrlList(id = id, name = name, entries = cleanedEntries))
        }
        return result
    }

    private fun validateBaseRestrictions(
        dtos: Map<String, Map<String, RestrictionValueDto>>,
        knownUrlListIds: Set<String>,
        strict: Boolean,
    ): Map<String, Map<String, RestrictionValue>> {
        if (strict && dtos.size > AppRestrictionLimits.MAX_PACKAGES_PER_SCOPE) {
            throw IllegalArgumentException(
                "Base restrictions package count (${dtos.size}) exceeds cap ${AppRestrictionLimits.MAX_PACKAGES_PER_SCOPE}.",
            )
        }
        val result = LinkedHashMap<String, Map<String, RestrictionValue>>()
        for ((pkg, keyMap) in dtos) {
            if (result.size >= AppRestrictionLimits.MAX_PACKAGES_PER_SCOPE) break
            if (!AppRestrictionDenylist.isPackageAllowed(pkg)) {
                if (strict) throw IllegalArgumentException("Invalid or denylisted package '$pkg'.")
                continue
            }
            if (strict && keyMap.size > AppRestrictionLimits.MAX_KEYS_PER_PACKAGE) {
                throw IllegalArgumentException(
                    "Package '$pkg' restriction key count exceeds cap ${AppRestrictionLimits.MAX_KEYS_PER_PACKAGE}.",
                )
            }
            val cleanedKeys = LinkedHashMap<String, RestrictionValue>()
            for ((key, valDto) in keyMap) {
                if (cleanedKeys.size >= AppRestrictionLimits.MAX_KEYS_PER_PACKAGE) break
                if (!AppRestrictionDenylist.isKeyAllowed(key)) {
                    if (strict) throw IllegalArgumentException("Invalid or denylisted restriction key '$key'.")
                    continue
                }
                val domainVal = valDto.toDomain(key = key, knownUrlListIds = knownUrlListIds, strict = strict)
                    ?: continue
                cleanedKeys[key] = domainVal
            }
            if (cleanedKeys.isNotEmpty()) {
                result[pkg] = cleanedKeys
            }
        }
        return result
    }

    private fun validateProfileRestrictions(
        dtos: Map<String, Map<String, RestrictionOverrideDto>>,
        knownUrlListIds: Set<String>,
        strict: Boolean,
    ): Map<String, Map<String, RestrictionOverride>> {
        if (strict && dtos.size > AppRestrictionLimits.MAX_PACKAGES_PER_SCOPE) {
            throw IllegalArgumentException(
                "Profile restrictions package count (${dtos.size}) exceeds cap ${AppRestrictionLimits.MAX_PACKAGES_PER_SCOPE}.",
            )
        }
        val result = LinkedHashMap<String, Map<String, RestrictionOverride>>()
        for ((pkg, keyMap) in dtos) {
            if (result.size >= AppRestrictionLimits.MAX_PACKAGES_PER_SCOPE) break
            if (!AppRestrictionDenylist.isPackageAllowed(pkg)) {
                if (strict) throw IllegalArgumentException("Invalid or denylisted package '$pkg'.")
                continue
            }
            if (strict && keyMap.size > AppRestrictionLimits.MAX_KEYS_PER_PACKAGE) {
                throw IllegalArgumentException(
                    "Package '$pkg' restriction key count exceeds cap ${AppRestrictionLimits.MAX_KEYS_PER_PACKAGE}.",
                )
            }
            val cleanedKeys = LinkedHashMap<String, RestrictionOverride>()
            for ((key, overrideDto) in keyMap) {
                if (cleanedKeys.size >= AppRestrictionLimits.MAX_KEYS_PER_PACKAGE) break
                if (!AppRestrictionDenylist.isKeyAllowed(key)) {
                    if (strict) throw IllegalArgumentException("Invalid or denylisted restriction key '$key'.")
                    continue
                }
                val domainOverride = overrideDto.toDomain(
                    key = key,
                    knownUrlListIds = knownUrlListIds,
                    strict = strict,
                ) ?: continue
                cleanedKeys[key] = domainOverride
            }
            if (cleanedKeys.isNotEmpty()) {
                result[pkg] = cleanedKeys
            }
        }
        return result
    }

    private fun RestrictionValue.toDto(): RestrictionValueDto = when (this) {
        is RestrictionValue.Bool -> RestrictionValueDto(type = "BOOL", boolVal = value)
        is RestrictionValue.IntVal -> RestrictionValueDto(type = "INT", intVal = value)
        is RestrictionValue.Str -> RestrictionValueDto(type = "STR", strVal = value)
        is RestrictionValue.Choice -> RestrictionValueDto(type = "CHOICE", strVal = value)
        is RestrictionValue.StrList -> RestrictionValueDto(type = "STR_LIST", strListVal = values)
        is RestrictionValue.UrlListRefs -> RestrictionValueDto(
            type = "URL_LIST_REFS",
            listIds = listIds,
            blockAll = blockAll,
        )
    }

    private fun RestrictionOverride.toDto(): RestrictionOverrideDto = when (this) {
        is RestrictionOverride.Set -> RestrictionOverrideDto(mode = "SET", value = value.toDto())
        is RestrictionOverride.Clear -> RestrictionOverrideDto(mode = "CLEAR")
    }

    private fun RestrictionValueDto.toDomain(
        key: String,
        knownUrlListIds: Set<String>,
        strict: Boolean,
    ): RestrictionValue? {
        if (AppRestrictionDenylist.isUrlListKey(key) && type.uppercase() != "URL_LIST_REFS") {
            if (strict) {
                throw IllegalArgumentException(
                    "Restriction '$key' requires URL_LIST_REFS, not '$type'.",
                )
            }
            return null
        }
        return when (type.uppercase()) {
            "BOOL" -> {
                val v = boolVal ?: if (strict) {
                    throw IllegalArgumentException("BOOL restriction '$key' missing boolVal.")
                } else {
                    return null
                }
                RestrictionValue.Bool(v)
            }
            "INT" -> {
                val v = intVal ?: if (strict) {
                    throw IllegalArgumentException("INT restriction '$key' missing intVal.")
                } else {
                    return null
                }
                RestrictionValue.IntVal(v)
            }
            "STR" -> {
                val v = strVal ?: if (strict) {
                    throw IllegalArgumentException("STR restriction '$key' missing strVal.")
                } else {
                    return null
                }
                if (v.length > AppRestrictionLimits.MAX_STRING_VALUE_CHARS) {
                    if (strict) throw IllegalArgumentException("STR restriction '$key' exceeds max length.")
                    RestrictionValue.Str(v.take(AppRestrictionLimits.MAX_STRING_VALUE_CHARS))
                } else {
                    RestrictionValue.Str(v)
                }
            }
            "CHOICE" -> {
                val v = strVal ?: if (strict) {
                    throw IllegalArgumentException("CHOICE restriction '$key' missing strVal.")
                } else {
                    return null
                }
                if (v.length > AppRestrictionLimits.MAX_STRING_VALUE_CHARS) {
                    if (strict) throw IllegalArgumentException("CHOICE restriction '$key' exceeds max length.")
                    RestrictionValue.Choice(v.take(AppRestrictionLimits.MAX_STRING_VALUE_CHARS))
                } else {
                    RestrictionValue.Choice(v)
                }
            }
            "STR_LIST" -> {
                val rawList = strListVal ?: if (strict) {
                    throw IllegalArgumentException("STR_LIST restriction '$key' missing strListVal.")
                } else {
                    return null
                }
                if (strict && rawList.size > AppRestrictionLimits.MAX_STR_LIST_ITEMS) {
                    throw IllegalArgumentException("STR_LIST restriction '$key' exceeds max items.")
                }
                val cleaned = rawList.take(AppRestrictionLimits.MAX_STR_LIST_ITEMS).map { item ->
                    if (strict && item.length > AppRestrictionLimits.MAX_STRING_VALUE_CHARS) {
                        throw IllegalArgumentException("STR_LIST item in '$key' exceeds max length.")
                    }
                    item.take(AppRestrictionLimits.MAX_STRING_VALUE_CHARS)
                }
                RestrictionValue.StrList(cleaned)
            }
            "URL_LIST_REFS" -> {
                if (!AppRestrictionDenylist.isUrlListKey(key)) {
                    if (strict) {
                        throw IllegalArgumentException(
                            "URL_LIST_REFS is only valid for URLBlocklist/URLAllowlist, not '$key'.",
                        )
                    }
                    return null
                }
                val effectiveBlockAll = blockAll == true
                if (effectiveBlockAll && key == AppRestrictionDenylist.URL_ALLOWLIST_KEY) {
                    if (strict) throw IllegalArgumentException("blockAll is not permitted on URLAllowlist.")
                    return null
                }
                val rawIds = listIds.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                val resolvedIds = ArrayList<String>()
                for (id in rawIds) {
                    if (id !in knownUrlListIds) {
                        if (strict) {
                            throw IllegalArgumentException("Restriction '$key' references unknown URL list '$id'.")
                        }
                        continue
                    }
                    resolvedIds.add(id)
                }
                if (resolvedIds.isEmpty() && !effectiveBlockAll) {
                    if (strict) {
                        throw IllegalArgumentException(
                            "URL_LIST_REFS '$key' must reference at least one list or enable blockAll.",
                        )
                    }
                    return null
                }
                RestrictionValue.UrlListRefs(listIds = resolvedIds, blockAll = effectiveBlockAll)
            }
            else -> {
                if (strict) throw IllegalArgumentException("Unknown restriction value type '$type' for '$key'.")
                null
            }
        }
    }

    private fun RestrictionOverrideDto.toDomain(
        key: String,
        knownUrlListIds: Set<String>,
        strict: Boolean,
    ): RestrictionOverride? = when (mode.uppercase()) {
        "CLEAR" -> RestrictionOverride.Clear
        "SET" -> {
            val dto = value ?: if (strict) {
                throw IllegalArgumentException("SET override for '$key' missing value.")
            } else {
                return null
            }
            dto.toDomain(key = key, knownUrlListIds = knownUrlListIds, strict = strict)
                ?.let { RestrictionOverride.Set(it) }
        }
        else -> {
            if (strict) throw IllegalArgumentException("Unknown restriction override mode '$mode' for '$key'.")
            null
        }
    }

    @Serializable
    private data class SavedUrlListDto(
        val id: String = "",
        val name: String = "",
        val entries: List<String> = emptyList(),
    )

    @Serializable
    private data class RestrictionValueDto(
        val type: String = "",
        val boolVal: Boolean? = null,
        val intVal: Int? = null,
        val strVal: String? = null,
        val strListVal: List<String>? = null,
        val listIds: List<String>? = null,
        val blockAll: Boolean? = null,
    )

    @Serializable
    private data class RestrictionOverrideDto(val mode: String = "", val value: RestrictionValueDto? = null)
}
