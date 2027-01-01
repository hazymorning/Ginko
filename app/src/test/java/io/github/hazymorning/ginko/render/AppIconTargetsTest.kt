package io.github.hazymorning.ginko.render

import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.ha.HaDocument
import io.github.hazymorning.ginko.sources.Battery
import org.junit.Test

class AppIconTargetsTest {
    @Test
    fun `apps named as tap actions or icon addresses get icons`() {
        val document =
            """
            <div data-action="app:com.whatsapp" aria-label="WhatsApp"></div>
            <div data-action='app:@browser'></div>
            <img src="/app-icon/org.mozilla.firefox?tint=1b1c18" alt="">
            <img src=/app-icon/@phone>
            """.trimIndent()
        assertThat(AppIconTargets.of(document))
            .containsExactly("com.whatsapp", "@browser", "org.mozilla.firefox", "@phone")
    }

    @Test
    fun `a name counts only as a whole`() {
        val document = """<div data-action="app:com.example.mail"></div><img src="/app-icon/@phone2">"""
        assertThat(AppIconTargets.of(document)).containsExactly("com.example.mail", "@phone2")
    }

    @Test
    fun `names a script puts together are not in the document`() {
        val document =
            """
            <script>
              // Icons come from /app-icon/…?tint=.
              for (const name of ['com.example.bank', 'com.example.chat']) fetch('/app-icon/' + name);
              const open = 'app:' + 'com.example.mail';
            </script>
            """.trimIndent()
        assertThat(AppIconTargets.of(document)).isEmpty()
    }

    @Test
    fun `a template gets the icons its script makes of its tap actions`() {
        val template =
            """
            <div class="app" data-action="app:@phone" aria-label="Phone"></div>
            <div class="app" data-action="app:@messages" aria-label="Messages"></div>
            <div class="app" data-action="app:@camera" aria-label="Camera"></div>
            <div class="app" data-action="app:@browser" aria-label="Browser"></div>
            <script>
              const target = action.startsWith('app:') ? action.slice(4).trim() : '';
              image.src = '/app-icon/' + target + '?tint=' + tint;
            </script>
            """.trimIndent()
        val device =
            DeviceData(
                now = "2026-11-26T12:00:00Z",
                locale = "en-US",
                hourCycle = "h12",
                battery = Battery(level = 50),
                nextAlarm = null,
            )
        val request = RenderRequest(HaDocument(template), WidgetSize(250f, 110f), dark = false, async = false)
        val document = PageDocument.compose(request, device, emptyMap(), 1)
        assertThat(AppIconTargets.of(document)).containsExactly("@phone", "@messages", "@camera", "@browser")
    }
}
