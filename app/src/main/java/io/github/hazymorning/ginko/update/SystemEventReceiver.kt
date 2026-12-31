package io.github.hazymorning.ginko.update

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hazymorning.ginko.graph
import io.github.hazymorning.ginko.widget.launchAsync

class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                RenderWorker.enqueue(context, widgetIds = null, force = true)
                val graph = context.graph
                launchAsync(graph.scope) {
                    graph.scheduler.reconcile()
                    if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) graph.forgetLeftovers()
                }
            }

            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            Intent.ACTION_PACKAGE_FULLY_REMOVED,
            -> RenderWorker.enqueue(context, widgetIds = null, force = true)

            BluetoothDevice.ACTION_ACL_CONNECTED,
            BluetoothDevice.ACTION_ACL_DISCONNECTED,
            -> {
                val connected = intent.action == BluetoothDevice.ACTION_ACL_CONNECTED
                val graph = context.graph
                launchAsync(graph.scope) { graph.bluetoothChanged(connected) }
            }
        }
    }
}
