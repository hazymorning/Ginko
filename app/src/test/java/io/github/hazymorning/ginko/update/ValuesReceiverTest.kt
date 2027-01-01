package io.github.hazymorning.ginko.update

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.text.SpannedString
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.runWithClockRunning
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ValuesReceiverTest {
    private val application = ApplicationProvider.getApplicationContext<Application>()
    private val received = application.graph.receivedValues

    private fun textsOf(fill: Bundle.() -> Unit): Map<String, String> =
        ValuesReceiver.sentWith(Intent(ValuesReceiver.ACTION).putExtras(Bundle().apply(fill)))

    private fun send(vararg values: Pair<String, String>) {
        val intent = Intent(ValuesReceiver.ACTION).setPackage(application.packageName)
        values.forEach { (name, text) -> intent.putExtra(name, text) }
        application.sendBroadcast(intent)
    }

    private fun waitFor(name: String, text: String) = runWithClockRunning {
        received.values.first { it.all[name]?.text == text }.all.mapValues { it.value.text }
    }

    @Test
    fun `texts, numbers and yes or no arrive as text`() {
        val texts =
            textsOf {
                putString("text", "21,5 °C")
                putCharSequence("styled", SpannedString("Hello"))
                putInt("int", -7)
                putLong("long", 1_764_115_200_000)
                putFloat("float", 21.5f)
                putFloat("small float", 0.0001f)
                putDouble("whole double", 3.0)
                putDouble("large double", 12_345_678_900.0)
                putDouble("no number", Double.NaN)
                putBoolean("boolean", true)
                putChar("char", 'x')
            }
        assertThat(texts).containsExactly(
            "text", "21,5 °C",
            "styled", "Hello",
            "int", "-7",
            "long", "1764115200000",
            "float", "21.5",
            "small float", "0.0001",
            "whole double", "3.0",
            "large double", "12345678900",
            "no number", "NaN",
            "boolean", "true",
            "char", "x",
        )
    }

    @Test
    fun `nothing deletes a value, and what is no text is left out`() {
        val texts =
            textsOf {
                putString("nothing", null)
                putString("empty", "")
                putIntArray("numbers", intArrayOf(1, 2))
                putBundle("more", Bundle())
            }
        assertThat(texts).containsExactly("nothing", "", "empty", "")
        assertThat(ValuesReceiver.sentWith(Intent(ValuesReceiver.ACTION))).isEmpty()
    }

    @Test
    fun `an extra that only its sender can read does not get in the way`() {
        val parcel = Parcel.obtain()
        Intent(ValuesReceiver.ACTION).putExtra("own", OwnClass()).putExtra("test", "1").writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val delivered = Intent.CREATOR.createFromParcel(parcel)
        parcel.recycle()
        delivered.setExtrasClassLoader(ClassLoader.getSystemClassLoader().parent)
        assertThat(ValuesReceiver.sentWith(delivered)).containsExactly("test", "1")
    }

    @Test
    fun `broadcasts bring values, in the order they are sent`() {
        runWithClockRunning { received.turnOn() }
        send("Test" to "1", "other" to "2")
        for (count in 2..5) send("test" to "$count")
        assertThat(waitFor("test", "5")).containsExactly("test", "5", "other", "2")
        send("other" to "")
        send("last" to "1")
        assertThat(waitFor("last", "1")).containsExactly("test", "5", "last", "1")
    }

    private class OwnClass : Parcelable {
        override fun describeContents() = 0

        override fun writeToParcel(parcel: Parcel, flags: Int) = Unit

        companion object {
            @JvmField
            val CREATOR =
                object : Parcelable.Creator<OwnClass> {
                    override fun createFromParcel(parcel: Parcel) = OwnClass()

                    override fun newArray(size: Int) = arrayOfNulls<OwnClass>(size)
                }
        }
    }
}
