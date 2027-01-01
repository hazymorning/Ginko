package io.github.hazymorning.ginko.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.widget.launchAsync

/** Takes values from other apps, such as Tasker. Each extra is one: its key is the name. */
class ValuesReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val sent = sentWith(intent)
        val graph = context.graph
        launchAsync(graph.scope) { graph.valuesChanged(graph.receivedValues.receive(sent)) }
    }

    companion object {
        const val ACTION = "io.github.hazymorning.ginko.SET_VALUES"

        internal fun sentWith(intent: Intent): Map<String, String> = try {
            val extras = intent.extras ?: Bundle()
            extras.keySet().mapNotNull { name -> textOf(extras, name)?.let { name to it } }.toMap()
        } catch (_: RuntimeException) {
            // Before Android 13, one extra of a class that only the sender knows makes all of them unreadable.
            emptyMap()
        }

        /** Empty for nothing, which deletes the value, and null for what is no text, number or yes and no. */
        @Suppress("DEPRECATION")
        private fun textOf(extras: Bundle, name: String): String? {
            val value =
                try {
                    extras.get(name)
                } catch (_: RuntimeException) {
                    return null
                }
            return when (value) {
                null -> ""
                is Float, is Double -> withoutExponent(value.toString())
                is CharSequence, is Number, is Boolean, is Char -> value.toString()
                else -> null
            }
        }

        /** 0.0001, not 1.0E-4: senders such as Tasker make numbers of what people typed. */
        private fun withoutExponent(number: String): String =
            if ('E' in number) number.toBigDecimal().stripTrailingZeros().toPlainString() else number
    }
}
