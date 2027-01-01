package io.github.hazymorning.ginko.data

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.settings.Settings
import io.github.hazymorning.ginko.sources.ReceivedValue
import io.github.hazymorning.ginko.sources.ReceivedValues
import io.github.hazymorning.ginko.template.TemplateCatalog
import io.github.hazymorning.ginko.widget.WidgetCatalog
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Files as released versions wrote them; add cases, never edit these. */
class StoredDataTest {
    @Test
    fun `templates json reads with few fields and with all of them`() {
        val minimal = """{"templates":[{"id":"a","name":"Clock","updatedAt":1764115200000}]}"""
        val full =
            """{"templates":[{"id":"b","name":"Smart Home","sourceUrl":"https://example.com/home.html",""" +
                """"updatedAt":1764374400000,"builtIn":"templates/home.html","builtInHash":"ab12",""" +
                """"permissions":["home-assistant","ha-action:light.toggle@light.kitchen"]}],""" +
                """"installedBuiltIns":["templates/home.html"]}"""
        assertThat(
            ForwardCompatibleJson.decodeFromString(TemplateCatalog.serializer(), minimal).templates.single().name,
        )
            .isEqualTo("Clock")
        val catalog = ForwardCompatibleJson.decodeFromString(TemplateCatalog.serializer(), full)
        assertThat(catalog.templates.single().permissions).contains("ha-action:light.toggle@light.kitchen")
        assertThat(catalog.installedBuiltIns).containsExactly("templates/home.html")
    }

    @Test
    fun `widgets json reads with few fields and with all of them`() {
        val minimal = """{"widgets":{"12":{"templateId":"a"}}}"""
        val full = """{"widgets":{"12":{"templateId":"a","renderedHash":"ff00","periodic":true}}}"""
        assertThat(
            ForwardCompatibleJson.decodeFromString(WidgetCatalog.serializer(), minimal).widgets.getValue(12).templateId,
        )
            .isEqualTo("a")
        assertThat(
            ForwardCompatibleJson.decodeFromString(WidgetCatalog.serializer(), full).widgets.getValue(12).periodic,
        ).isTrue()
    }

    @Test
    fun `settings json reads with few fields and with all of them`() {
        val minimal = """{"liveUpdates":false}"""
        val full =
            """{"liveUpdates":true,"homeAssistant":{"url":"http://192.168.1.10:8123/","encryptedToken":"x",""" +
                """"userName":"Ada"},"place":{"name":"Berlin","latitude":52.52,"longitude":13.41,"region":"Berlin"}}"""
        assertThat(
            ForwardCompatibleJson.decodeFromString(Settings.serializer(), minimal),
        ).isEqualTo(Settings(liveUpdates = false))
        assertThat(ForwardCompatibleJson.decodeFromString(Settings.serializer(), full).place?.name).isEqualTo("Berlin")
    }

    @Test
    fun `values json reads with few fields and with all of them`() {
        val minimal = """{"on":true}"""
        val full = """{"on":true,"all":{"test":{"text":"21.5 °C","receivedAt":1764115200000,"cut":true}}}"""
        assertThat(ForwardCompatibleJson.decodeFromString(ReceivedValues.serializer(), minimal))
            .isEqualTo(ReceivedValues(on = true))
        assertThat(ForwardCompatibleJson.decodeFromString(ReceivedValues.serializer(), full).all)
            .containsExactly("test", ReceivedValue("21.5 °C", 1_764_115_200_000, cut = true))
    }

    @Test
    fun `an unreadable file is kept aside and the store goes on with its default`() = runTest {
        val directory = Files.createTempDirectory("store").toFile()
        val file = directory.resolve("settings.json").apply { writeText("""{"liveUpdates":"not a boolean"}""") }
        val store = jsonDataStore(file, Settings.serializer(), Settings())
        assertThat(store.data.first()).isEqualTo(Settings())
        assertThat(directory.resolve("settings.json.unreadable").readText()).contains("not a boolean")
        directory.deleteRecursively()
    }
}
