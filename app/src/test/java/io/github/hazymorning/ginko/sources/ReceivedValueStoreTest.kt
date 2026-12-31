package io.github.hazymorning.ginko.sources

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReceivedValueStoreTest {
    private val directory = Files.createTempDirectory("values").toFile()
    private val context =
        object : ContextWrapper(ApplicationProvider.getApplicationContext()) {
            override fun getApplicationContext(): Context = this

            override fun getFilesDir() = directory
        }
    private var now = 1_764_115_200_000
    private val store = ReceivedValueStore(context) { now }
    private val file = directory.resolve("datastore/values.json")

    @After
    fun deleteFiles() {
        directory.deleteRecursively()
    }

    private suspend fun texts() = store.current().all.mapValues { it.value.text }

    @Test
    fun `nothing is kept until it is turned on, nor after it is turned off`() = runTest {
        assertThat(store.receive(mapOf("test" to "1"))).isEmpty()
        assertThat(store.current()).isEqualTo(ReceivedValues())
        store.turnOn()
        assertThat(store.receive(mapOf("test" to "1", "other" to "2"))).containsExactly("test", "other")
        assertThat(texts()).containsExactly("test", "1", "other", "2")

        assertThat(store.turnOff()).containsExactly("test", "other")
        assertThat(store.current()).isEqualTo(ReceivedValues())
        assertThat(file.readText()).doesNotContain("test")
    }

    @Test
    fun `turning it on again keeps what is there`() = runTest {
        store.turnOn()
        store.receive(mapOf("test" to "1"))
        store.turnOn()
        assertThat(texts()).containsExactly("test", "1")
    }

    @Test
    fun `a value replaces the one of the same name, and only a new text counts as a change`() = runTest {
        store.turnOn()
        store.receive(mapOf("Living Room" to "21"))
        assertThat(store.receive(mapOf("living_room" to "21"))).isEmpty()
        assertThat(store.receive(mapOf("living-room" to "22", "!" to "no name"))).containsExactly("living_room")
        assertThat(texts()).containsExactly("living_room", "22")
    }

    @Test
    fun `an empty text deletes a value`() = runTest {
        store.turnOn()
        store.receive(mapOf("test" to "1", "other" to "2"))
        assertThat(store.receive(mapOf("test" to "", "unknown" to ""))).containsExactly("test")
        assertThat(texts()).containsExactly("other", "2")
    }

    @Test
    fun `the time is that of the last minute it came in, so that the same again writes nothing`() = runTest {
        store.turnOn()
        store.receive(mapOf("test" to "1"))
        val written = file.lastModified()
        val minute = now
        now += 59_000
        store.receive(mapOf("test" to "1"))
        assertThat(store.current().all.getValue("test").receivedAt).isEqualTo(minute)
        assertThat(file.lastModified()).isEqualTo(written)
        now += 1_000
        assertThat(store.receive(mapOf("test" to "1"))).isEmpty()
        assertThat(store.current().all.getValue("test").receivedAt).isEqualTo(minute + 60_000)
    }

    @Test
    fun `there is room for so many values, and those there go on changing`() = runTest {
        store.turnOn()
        val many = (1..ReceivedValues.MAX_COUNT).associate { "value $it" to "1" }
        store.receive(many)
        assertThat(store.current().full).isTrue()
        assertThat(store.receive(mapOf("one more" to "1", "value 1" to "2"))).containsExactly("value_1")
        assertThat(store.receive(mapOf("one more" to "1", "value 2" to ""))).containsExactly("value_2", "one_more")
        assertThat(store.current().all).hasSize(ReceivedValues.MAX_COUNT)
    }

    @Test
    fun `a text that is too long is cut, between two characters`() = runTest {
        store.turnOn()
        val longest = "a".repeat(ReceivedValues.MAX_LENGTH)
        val almost = "a".repeat(ReceivedValues.MAX_LENGTH - 1)
        store.receive(mapOf("fits" to longest, "cut" to "${longest}b", "emoji" to "$almost😀"))
        val all = store.current().all
        assertThat(all.mapValues { it.value.cut }).containsExactly("fits", false, "cut", true, "emoji", true)
        assertThat(all.getValue("cut").text).isEqualTo(longest)
        assertThat(all.getValue("emoji").text).isEqualTo(almost)
    }

    @Test
    fun `lines end the same way everywhere`() = runTest {
        store.turnOn()
        store.receive(mapOf("lines" to "1\r\n2\r3\n4"))
        assertThat(texts()).containsExactly("lines", "1\n2\n3\n4")
    }

    @Test
    fun `a deletion can be taken back, except where a value has come again since`() = runTest {
        store.turnOn()
        store.receive(mapOf("a" to "1", "b" to "2", "c" to "3"))
        val before = store.current().all
        assertThat(store.delete(setOf("a", "b"))).containsExactly("a", "b")
        store.receive(mapOf("b" to "new"))
        assertThat(store.restore(before - "c")).containsExactly("a")
        assertThat(texts()).containsExactly("a", "1", "b", "new", "c", "3")

        store.turnOff()
        assertThat(store.restore(before)).isEmpty()
        assertThat(store.current()).isEqualTo(ReceivedValues())
    }
}
