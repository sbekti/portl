package com.bekti.portl.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.dataStoreFile
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Everything saved to `app-data.json`. The single writer, so updates cannot race. */
class Vault(context: Context) {
    private val store: DataStore<AppData> = DataStoreFactory.create(
        serializer = AppDataSerializer,
        produceFile = { context.dataStoreFile("app-data.json") }
    )
    private val loadFailure = MutableStateFlow(false)

    /** True after a read failed. Updates still fail rather than overwrite unreadable data. */
    val unreadable: StateFlow<Boolean> = loadFailure.asStateFlow()

    /**
     * Saved data. A read failure emits the empty default once so the UI can show an error
     * instead of crashing; writes keep failing, so the bad file is never overwritten.
     */
    val data: Flow<AppData> = store.data
        .onEach { loadFailure.value = false }
        .catch { error ->
            if (error is CancellationException) throw error
            loadFailure.value = true
            emit(AppData())
        }

    suspend fun saveProfile(profile: Profile?) {
        store.updateData { it.copy(server = profile) }
    }

    suspend fun updateRouting(change: (Routing) -> Routing) {
        store.updateData { it.copy(routing = change(it.routing)) }
    }
}

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Reads and writes [AppData]. A newer version is refused, not overwritten. */
internal object AppDataSerializer : Serializer<AppData> {
    override val defaultValue = AppData()

    override suspend fun readFrom(input: InputStream): AppData {
        val data = try {
            // Development builds omitted the default v1 version and stored multiple profiles.
            val document = json.parseToJsonElement(input.readBytes().decodeToString())
            if ("version" !in document.jsonObject) return defaultValue
            json.decodeFromJsonElement(AppData.serializer(), document)
        } catch (failure: SerializationException) {
            throw CorruptionException("Unreadable app data", failure)
        }
        if (data.version > AppData.VERSION) {
            throw CorruptionException("App data version ${data.version} is newer than ${AppData.VERSION}")
        }
        return if (data.version == AppData.VERSION) data else defaultValue
    }

    override suspend fun writeTo(t: AppData, output: OutputStream) {
        output.write(json.encodeToString(AppData.serializer(), t).encodeToByteArray())
    }
}
