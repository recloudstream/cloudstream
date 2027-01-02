package com.lagradost.cloudstream3.syncproviders.google

import android.content.SharedPreferences
import com.lagradost.cloudstream3.mapper
import com.lagradost.cloudstream3.utils.BackupUtils
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncManagerStringSetTest {

    @Test
    fun `round-trip preserves StringSet preferences through JSON shard`() {
        val expectedSet = setOf("en", "ja", "es")
        val emptySet = emptySet<String>()
        val sourceData = mapOf<String, Any>(
            "string_set_key" to expectedSet,
            "empty_set_key" to emptySet,
            "string_key" to "hello",
            "bool_key" to true,
            "int_key" to 42,
        )

        val serialized = mapper.writeValueAsString(SyncManager.Shard(1, sourceData))
        val parsed = SyncManager.parseShard(serialized)
        val prefs = InMemorySharedPreferences()

        SyncManager.applyShardToPrefs(prefs, parsed, isDataStore = false)

        assertEquals(expectedSet, prefs.getStringSet("string_set_key", null))
        assertEquals(emptySet, prefs.getStringSet("empty_set_key", null))
        assertEquals("hello", prefs.getString("string_key", null))
        assertEquals(true, prefs.getBoolean("bool_key", false))
        assertEquals(42, prefs.getInt("int_key", -1))
    }

    @Test
    fun `legacy backup migration preserves StringSet preferences`() {
        val expectedSet = setOf("provider_a", "provider_b")
        val backup = BackupUtils.BackupFile(
            datastore = BackupUtils.BackupVars(
                bool = null,
                int = null,
                string = null,
                float = null,
                long = null,
                stringSet = null,
            ),
            settings = BackupUtils.BackupVars(
                bool = null,
                int = null,
                string = null,
                float = null,
                long = null,
                stringSet = mapOf(
                    "legacy_set" to expectedSet,
                    "legacy_null_set" to null,
                )
            )
        )

        val (_, settingsShard) = SyncUtils.convertLegacyToShards(backup)
        val prefs = InMemorySharedPreferences()

        SyncManager.applyShardToPrefs(prefs, settingsShard, isDataStore = false)

        assertEquals(expectedSet, prefs.getStringSet("legacy_set", null))
        assertEquals(emptySet<String>(), prefs.getStringSet("legacy_null_set", null))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()

        override fun getString(key: String?, defValue: String?): String? =
            if (data.containsKey(key)) data[key] as String? else defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            if (data.containsKey(key)) (data[key] as Set<String>?)?.toMutableSet() else defValues

        override fun getInt(key: String?, defValue: Int): Int =
            if (data.containsKey(key)) data[key] as Int else defValue

        override fun getLong(key: String?, defValue: Long): Long =
            if (data.containsKey(key)) data[key] as Long else defValue

        override fun getFloat(key: String?, defValue: Float): Float =
            if (data.containsKey(key)) data[key] as Float else defValue

        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            if (data.containsKey(key)) data[key] as Boolean else defValue

        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply {
                if (key != null) pending[key] = values?.toSet()
            }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }

        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }
}
