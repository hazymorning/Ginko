package io.github.hazymorning.ginko.template

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager

/**
 * Data that a template gets if its source names it, and where there is a [permission] only once the user has granted
 * that to the template. The [androidPermission] is what the app itself needs for it.
 */
enum class DataKind(
    private val names: List<String>,
    val permission: String? = null,
    val androidPermission: String? = null,
) {
    LOCATION(listOf("widget.location", "widget.weather"), TemplatePermissions.LOCATION),
    CALENDAR(listOf("widget.events"), TemplatePermissions.CALENDAR, Manifest.permission.READ_CALENDAR),
    BLUETOOTH(listOf("widget.bluetooth"), TemplatePermissions.BLUETOOTH, Manifest.permission.BLUETOOTH_CONNECT),
    VALUES(listOf("widget.values"), TemplatePermissions.VALUES),
    STORAGE(listOf("widget.storage")),
    NETWORK(listOf("widget.network")),
    SOUND(listOf("widget.sound")),
    ;

    fun isIn(source: String): Boolean = names.any(source::contains)

    fun allowedByAndroid(context: Context): Boolean = androidPermission == null ||
        context.checkSelfPermission(androidPermission) == PackageManager.PERMISSION_GRANTED
}
