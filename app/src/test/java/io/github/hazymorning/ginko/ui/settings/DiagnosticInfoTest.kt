package io.github.hazymorning.ginko.ui.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.sources.ReceivedValue
import io.github.hazymorning.ginko.sources.ReceivedValues
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiagnosticInfoTest {
    private fun textFor(received: ReceivedValues) =
        DiagnosticInfo.text(ApplicationProvider.getApplicationContext<Application>(), received, renders = emptyList())

    @Test
    fun `it says how many values other apps have sent, but none of them`() {
        assertThat(textFor(ReceivedValues())).contains("Values from other apps off\n")
        val text = textFor(ReceivedValues(on = true, all = mapOf("iban" to ReceivedValue("DE02", receivedAt = 0))))
        assertThat(text).contains("Values from other apps on, 1 received\n")
        assertThat(text).doesNotContain("iban")
        assertThat(text).doesNotContain("DE02")
    }
}
