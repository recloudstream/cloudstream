package com.mihon.common.preference

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe, reactive, file-backed [PreferenceStore] for JVM desktop platforms.
 * Values are persisted atomically to a UTF-8 properties file.
 */
class JvmPreferenceStore(
    private val file: File? = null,
) : PreferenceStore {

    private val lock = Any()
    private val data = ConcurrentHashMap<String, String>()
    private val keyChanges = MutableSharedFlow<String>(extraBufferCapacity = 64)

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        val target = file ?: return
        if (!target.exists()) return
        runCatching {
            val props = Properties()
            target.bufferedReader(Charsets.UTF_8).use { props.load(it) }
            synchronized(lock) {
                props.stringPropertyNames().forEach { key ->
                    data[key] = props.getProperty(key)
                }
            }
        }
    }

    private fun saveToDiskLocked() {
        val target = file ?: return
        runCatching {
            val parent = target.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val props = Properties()
            data.entries.sortedBy { it.key }.forEach { (k, v) ->
                props.setProperty(k, v)
            }
            val temp = File(parent ?: target.absoluteFile.parentFile, "${target.name}.tmp")
            temp.bufferedWriter(Charsets.UTF_8).use { props.store(it, "CloudStream Desktop Preferences") }
            try {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        }
    }

    private fun writeRaw(key: String, encoded: String?) {
        synchronized(lock) {
            if (encoded == null) {
                data.remove(key)
            } else {
                data[key] = encoded
            }
            saveToDiskLocked()
        }
        keyChanges.tryEmit(key)
    }

    private fun readRaw(key: String): String? = data[key]

    override fun getString(key: String, defaultValue: String): PreferenceData<String> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = { readRaw(key) },
            writer = { writeRaw(key, it) },
        )

    override fun getLong(key: String, defaultValue: Long): PreferenceData<Long> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = { readRaw(key)?.toLongOrNull() },
            writer = { writeRaw(key, it?.toString()) },
        )

    override fun getInt(key: String, defaultValue: Int): PreferenceData<Int> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = { readRaw(key)?.toIntOrNull() },
            writer = { writeRaw(key, it?.toString()) },
        )

    override fun getFloat(key: String, defaultValue: Float): PreferenceData<Float> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = { readRaw(key)?.toFloatOrNull() },
            writer = { writeRaw(key, it?.toString()) },
        )

    override fun getBoolean(key: String, defaultValue: Boolean): PreferenceData<Boolean> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = { readRaw(key)?.toBooleanStrictOrNull() },
            writer = { writeRaw(key, it?.toString()) },
        )

    override fun getStringSet(
        key: String,
        defaultValue: Set<String>,
    ): PreferenceData<Set<String>> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = { readRaw(key)?.let(::decodeStringSet) },
            writer = { writeRaw(key, it?.let(::encodeStringSet)) },
        )

    override fun <T> getObjectFromString(
        key: String,
        defaultValue: T,
        serializer: (T) -> String,
        deserializer: (String) -> T,
    ): PreferenceData<T> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = {
                readRaw(key)?.let { value ->
                    runCatching { deserializer(value) }.getOrNull()
                }
            },
            writer = { writeRaw(key, it?.let(serializer)) },
        )

    override fun <T> getObjectFromInt(
        key: String,
        defaultValue: T,
        serializer: (T) -> Int,
        deserializer: (Int) -> T,
    ): PreferenceData<T> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = {
                readRaw(key)?.toIntOrNull()?.let { value ->
                    runCatching { deserializer(value) }.getOrNull()
                }
            },
            writer = { writeRaw(key, it?.let { v -> serializer(v).toString() }) },
        )

    override fun <T> getObjectSetFromStringSet(
        key: String,
        defaultValue: Set<T>,
        serializer: (T) -> String,
        deserializer: (String) -> T?,
    ): PreferenceData<Set<T>> =
        JvmPreference(
            key = key,
            defaultValue = defaultValue,
            reader = {
                readRaw(key)?.let { raw ->
                    decodeStringSet(raw).mapNotNull { entry ->
                        runCatching { deserializer(entry) }.getOrNull()
                    }.toSet()
                }
            },
            writer = { set ->
                writeRaw(key, set?.map(serializer)?.toSet()?.let(::encodeStringSet))
            },
        )

    override fun getAll(): Map<String, *> = data.toMap()

    fun clearAll() {
        val keys: List<String>
        synchronized(lock) {
            keys = data.keys.toList()
            data.clear()
            saveToDiskLocked()
        }
        keys.forEach { keyChanges.tryEmit(it) }
    }

    private inner class JvmPreference<T>(
        private val key: String,
        private val defaultValue: T,
        private val reader: () -> T?,
        private val writer: (T?) -> Unit,
    ) : PreferenceData<T> {
        override fun key(): String = key

        override fun get(): T = reader() ?: defaultValue

        override fun set(value: T) {
            writer(value)
        }

        override fun isSet(): Boolean = readRaw(key) != null

        override fun delete() {
            writer(null)
        }

        override fun defaultValue(): T = defaultValue

        override fun changes(): Flow<T> =
            keyChanges
                .filter { it == key }
                .map { get() }
                .onStart { emit(get()) }

        override fun stateIn(scope: CoroutineScope): StateFlow<T> =
            changes().stateIn(scope, SharingStarted.Eagerly, get())
    }

    companion object {
        private val encoder = Base64.getUrlEncoder().withoutPadding()
        private val decoder = Base64.getUrlDecoder()

        internal fun encodeStringSet(values: Set<String>): String {
            if (values.isEmpty()) return ""
            return values.joinToString(",") { value ->
                encoder.encodeToString(value.toByteArray(Charsets.UTF_8))
            }
        }

        internal fun decodeStringSet(encoded: String): Set<String> {
            if (encoded.isEmpty()) return emptySet()
            return encoded.split(",")
                .filter { it.isNotEmpty() }
                .mapNotNull { token ->
                    runCatching {
                        String(decoder.decode(token), Charsets.UTF_8)
                    }.getOrNull()
                }
                .toSet()
        }
    }
}
