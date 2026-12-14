package com.felipe.dashcam

import android.content.Context

/** Ajustes guardados en el teléfono. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("dashcam", Context.MODE_PRIVATE)

    /** Minutos por clip. */
    var segmentMin: Int
        get() = p.getInt("seg", 3)
        set(v) = p.edit().putInt("seg", v).apply()

    /** Espacio máximo para la grabación en bucle (GB). */
    var limitGb: Int
        get() = p.getInt("lim", 6)
        set(v) = p.edit().putInt("lim", v).apply()

    var audio: Boolean
        get() = p.getBoolean("audio", false)
        set(v) = p.edit().putBoolean("audio", v).apply()

    /** Intentar grabar también la cabina (cámara frontal). */
    var useFront: Boolean
        get() = p.getBoolean("front", true)
        set(v) = p.edit().putBoolean("front", v).apply()

    /** 1080p en vez de 720p (solo cuando se graba una cámara). */
    var fullHd: Boolean
        get() = p.getBoolean("fhd", false)
        set(v) = p.edit().putBoolean("fhd", v).apply()

    /** 0 = baja, 1 = media, 2 = alta. */
    var sensitivity: Int
        get() = p.getInt("sens", 1)
        set(v) = p.edit().putInt("sens", v).apply()

    /** Pausar al desconectar el cargador y seguir al conectarlo. */
    var chargerAuto: Boolean
        get() = p.getBoolean("charger", true)
        set(v) = p.edit().putBoolean("charger", v).apply()

    /** Fuerza (en g) que cuenta como choque. */
    val gThreshold: Float
        get() = when (sensitivity) { 0 -> 3.0f; 2 -> 1.7f; else -> 2.3f }
}
