package xyz.nextalone.nagram.helper

import androidx.core.content.edit
import org.telegram.messenger.UserConfig
import xyz.nextalone.nagram.NaConfig
import xyz.nextalone.nagram.ToggleResult
import java.util.concurrent.ConcurrentHashMap

object BookmarksHelper {
    const val KEY_PREFIX = "nax_bookmarks_"
    private const val LEGACY_KEY_PREFIX = "nax_bookmarks_v1_"
    private const val CURRENT_KEY_PREFIX = "nax_bookmarks_v2_"
    const val MAX_PER_CHAT: Int = 30

    private val EMPTY = IntArray(0)

    private class OwnerBookmarks(val ownerId: Long, val prefix: String) {
        val dialogs = ConcurrentHashMap<Long, IntArray>()
    }

    private val owners = ConcurrentHashMap<Int, OwnerBookmarks>()

    private fun getOwnerId(accountId: Int): Long {
        val userId = UserConfig.getInstance(accountId).getClientUserId()
        return if (userId != 0L) userId else accountId.toLong()
    }

    private fun owner(accountId: Int): OwnerBookmarks {
        val ownerId = getOwnerId(accountId)
        val current = owners[accountId]
        if (current != null && current.ownerId == ownerId) {
            return current
        }
        return loadOwner(accountId, ownerId)
    }

    @Synchronized
    private fun loadOwner(accountId: Int, ownerId: Long): OwnerBookmarks {
        val existing = owners[accountId]
        if (existing != null && existing.ownerId == ownerId) {
            return existing
        }
        val legacyPrefix = LEGACY_KEY_PREFIX + accountId + "_"
        val currentPrefix = CURRENT_KEY_PREFIX + ownerId + "_"
        val result = OwnerBookmarks(ownerId, currentPrefix)
        val prefs = NaConfig.getPreferences()
        val snapshot = prefs.all
        val legacyKeys = ArrayList<String>()
        for ((key, value) in snapshot) {
            if (key.startsWith(currentPrefix)) {
                val dialogId = key.substring(currentPrefix.length).toLongOrNull() ?: continue
                val ids = parseIds(value as? String)
                if (ids.isNotEmpty()) {
                    result.dialogs[dialogId] = ids
                }
            } else if (key.startsWith(legacyPrefix)) {
                legacyKeys.add(key)
            }
        }
        if (legacyKeys.isNotEmpty()) {
            prefs.edit {
                for (oldKey in legacyKeys) {
                    val dialogPart = oldKey.substring(legacyPrefix.length)
                    if (dialogPart.isEmpty()) {
                        remove(oldKey)
                        continue
                    }
                    val newKey = currentPrefix + dialogPart
                    val dialogId = dialogPart.toLongOrNull()
                    val currentIds = if (dialogId != null) {
                        result.dialogs[dialogId] ?: EMPTY
                    } else {
                        parseIds(snapshot[newKey] as? String)
                    }
                    val merged = mergeIds(parseIds(snapshot[oldKey] as? String), currentIds)
                    if (merged.isEmpty()) {
                        remove(newKey)
                        if (dialogId != null) {
                            result.dialogs.remove(dialogId)
                        }
                    } else {
                        putString(newKey, merged.joinToString(","))
                        if (dialogId != null) {
                            result.dialogs[dialogId] = merged.toIntArray()
                        }
                    }
                    remove(oldKey)
                }
            }
        }
        owners[accountId] = result
        return result
    }

    private fun mergeIds(legacy: IntArray, current: IntArray): List<Int> {
        if (legacy.isEmpty()) {
            return current.toList()
        }
        if (current.isEmpty()) {
            return legacy.toList()
        }
        val set = LinkedHashSet<Int>(legacy.size + current.size)
        for (id in legacy) {
            if (id != 0) {
                set.add(id)
            }
        }
        for (id in current) {
            if (id == 0) {
                continue
            }
            set.remove(id)
            set.add(id)
        }
        val merged = set.toList()
        return if (merged.size <= MAX_PER_CHAT) merged else merged.takeLast(MAX_PER_CHAT)
    }

    private fun parseIds(raw: String?): IntArray {
        if (raw.isNullOrBlank()) {
            return EMPTY
        }
        val result = ArrayList<Int>(MAX_PER_CHAT)
        val seen = HashSet<Int>(MAX_PER_CHAT)
        for (part in raw.split(',')) {
            val id = part.trim().toIntOrNull() ?: continue
            if (id == 0) continue
            if (seen.add(id)) {
                result.add(id)
            }
        }
        val ids = if (result.size <= MAX_PER_CHAT) {
            result
        } else {
            ArrayList(result.takeLast(MAX_PER_CHAT))
        }
        return ids.toIntArray()
    }

    private fun getIds(owner: OwnerBookmarks, dialogId: Long): IntArray {
        return owner.dialogs[dialogId] ?: EMPTY
    }

    private fun normalizeMessageIds(messageIds: IntArray): List<Int> {
        if (messageIds.isEmpty()) {
            return emptyList()
        }
        val result = ArrayList<Int>(messageIds.size)
        val seen = HashSet<Int>(messageIds.size)
        for (id in messageIds) {
            if (id == 0) {
                continue
            }
            if (seen.add(id)) {
                result.add(id)
            }
        }
        return result
    }

    @JvmStatic
    fun isBookmarked(accountId: Int, dialogId: Long, messageId: Int): Boolean {
        if (!NaConfig.showAddToBookmark.Bool() || messageId == 0) {
            return false
        }
        val ids = getIds(owner(accountId), dialogId)
        for (id in ids) {
            if (id == messageId) {
                return true
            }
        }
        return false
    }

    @JvmStatic
    fun getBookmarkedMessageIds(accountId: Int, dialogId: Long): IntArray {
        return getIds(owner(accountId), dialogId).clone()
    }

    @JvmStatic
    fun areAllBookmarked(accountId: Int, dialogId: Long, messageIds: IntArray): Boolean {
        if (!NaConfig.showAddToBookmark.Bool()) {
            return false
        }
        val ids = normalizeMessageIds(messageIds)
        if (ids.isEmpty()) {
            return false
        }
        val current = getIds(owner(accountId), dialogId)
        if (current.isEmpty()) {
            return false
        }
        val currentSet = current.toHashSet()
        for (id in ids) {
            if (!currentSet.contains(id)) {
                return false
            }
        }
        return true
    }

    @JvmStatic
    fun clearAllBookmarks(accountId: Int) {
        val ownerId = getOwnerId(accountId)
        val legacyPrefix = LEGACY_KEY_PREFIX + accountId + "_"
        val currentPrefix = CURRENT_KEY_PREFIX + ownerId + "_"
        NaConfig.getPreferences().edit {
            for (key in NaConfig.getPreferences().all.keys) {
                if (key.startsWith(currentPrefix) || key.startsWith(legacyPrefix)) {
                    remove(key)
                }
            }
        }
        owners.remove(accountId)
    }

    @JvmStatic
    fun getBookmarkedDialogsCounts(accountId: Int): Map<Long, Int> {
        val owner = owner(accountId)
        val prefix = owner.prefix
        val prefs = NaConfig.getPreferences()
        val result = LinkedHashMap<Long, Int>()
        for (key in prefs.all.keys) {
            if (!key.startsWith(prefix)) {
                continue
            }
            val dialogId = key.substring(prefix.length).toLongOrNull() ?: continue
            val ids = getIds(owner, dialogId)
            if (ids.isNotEmpty()) {
                result[dialogId] = ids.size
            }
        }
        return result
    }

    @JvmStatic
    fun toggleBookmarks(accountId: Int, dialogId: Long, messageIds: IntArray): ToggleResult {
        val ids = normalizeMessageIds(messageIds)
        if (ids.isEmpty()) {
            return ToggleResult.REMOVED
        }
        val owner = owner(accountId)
        val current = getIds(owner, dialogId).toMutableList()
        val currentSet = current.toHashSet()
        val allBookmarked = ids.all { currentSet.contains(it) }
        if (allBookmarked) {
            val removed = current.removeAll(ids.toSet())
            if (removed) {
                persist(owner, dialogId, current)
            }
            return ToggleResult.REMOVED
        }
        var missingCount = 0
        for (id in ids) {
            if (!currentSet.contains(id)) {
                missingCount++
            }
        }
        if (current.size + missingCount > MAX_PER_CHAT) {
            return ToggleResult.LIMIT_REACHED
        }
        for (id in ids) {
            if (currentSet.add(id)) {
                current.add(id)
            }
        }
        persist(owner, dialogId, current)
        return ToggleResult.ADDED
    }

    @JvmStatic
    fun removeBookmark(accountId: Int, dialogId: Long, messageId: Int): Boolean {
        return removeBookmarks(accountId, dialogId, intArrayOf(messageId))
    }

    @JvmStatic
    fun removeBookmarks(accountId: Int, dialogId: Long, messageIds: IntArray): Boolean {
        val ids = normalizeMessageIds(messageIds)
        if (ids.isEmpty()) {
            return false
        }
        val owner = owner(accountId)
        val current = getIds(owner, dialogId).toMutableList()
        val removed = current.removeAll(ids.toSet())
        if (removed) {
            persist(owner, dialogId, current)
        }
        return removed
    }

    private fun persist(owner: OwnerBookmarks, dialogId: Long, ids: List<Int>) {
        val key = owner.prefix + dialogId
        if (ids.isEmpty()) {
            NaConfig.getPreferences().edit { remove(key) }
            owner.dialogs.remove(dialogId)
            return
        }
        val normalized = ids.distinct().takeLast(MAX_PER_CHAT)
        NaConfig.getPreferences().edit { putString(key, normalized.joinToString(",")) }
        owner.dialogs[dialogId] = normalized.toIntArray()
    }
}
