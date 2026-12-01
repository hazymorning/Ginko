package io.github.hazymorning.ginko.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** How the stores write JSON: unknown fields are skipped, so a newer file still reads. */
internal val StoreJson = Json { ignoreUnknownKeys = true }

/** A DataStore holding one JSON document in the app's files directory. */
fun <T> jsonDataStore(context: Context, fileName: String, serializer: KSerializer<T>, defaultValue: T): DataStore<T> =
    jsonDataStore(File(context.filesDir, "datastore/$fileName"), serializer, defaultValue)

/**
 * A DataStore holding one JSON document in [file]. A document that cannot be read (for example
 * after a change of its fields that old files do not match) is kept beside it as
 * `<name>.unreadable` and replaced by [defaultValue], so the app keeps working.
 */
internal fun <T> jsonDataStore(file: File, serializer: KSerializer<T>, defaultValue: T): DataStore<T> =
    DataStoreFactory.create(
        serializer = JsonSerializer(serializer, defaultValue),
        corruptionHandler =
            ReplaceFileCorruptionHandler {
                file.copyTo(File(file.parentFile, "${file.name}.unreadable"), overwrite = true)
                defaultValue
            },
        produceFile = { file },
    )

private class JsonSerializer<T>(private val serializer: KSerializer<T>, override val defaultValue: T) : Serializer<T> {
    override suspend fun readFrom(input: InputStream): T = try {
        StoreJson.decodeFromString(serializer, input.readBytes().decodeToString())
    } catch (error: SerializationException) {
        throw CorruptionException("Unreadable data store file", error)
    }

    override suspend fun writeTo(t: T, output: OutputStream) {
        output.write(StoreJson.encodeToString(serializer, t).encodeToByteArray())
    }
}
