package com.omgodse.notally.backup

import android.content.Context
import android.preference.PreferenceManager

/** Media selection is opt-in for unattended uploads. All backups remain AES-GCM encrypted. */
object BackupMediaPolicy {
    const val INCLUDE_AUTO_IMAGES = "notas_auto_include_images_v1"
    fun includeAutomaticImages(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(INCLUDE_AUTO_IMAGES, false)

    const val WIFI_ONLY = "notas_drive_wifi_only_v1"

    /** Por defecto, Drive solo usa redes sin tarifa (Wi-Fi): protege los datos móviles. */
    fun wifiOnly(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(WIFI_ONLY, true)

    fun setWifiOnly(context: Context, value: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean(WIFI_ONLY, value).apply()
    }

    const val ON_CHANGE = "notas_drive_on_change_v1"

    /** Subir la copia poco después de cada cambio. Apagado, quedan la copia diaria y la manual. */
    fun onChange(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(ON_CHANGE, true)

    fun setOnChange(context: Context, value: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(ON_CHANGE, value).apply()
    }

    fun setAutomaticImages(context: Context, include: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean(INCLUDE_AUTO_IMAGES, include).apply()
    }
}
