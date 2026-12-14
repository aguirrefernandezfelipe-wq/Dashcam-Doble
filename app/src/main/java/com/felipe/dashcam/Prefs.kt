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

    /** Cámara a grabar: 0 = camino (trasera), 1 = cabina (frontal), 2 = ambas si el teléfono lo permite. */
    var cameraMode: Int
        get() = p.getInt("cammode", 0)
        set(v) = p.edit().putInt("cammode", v).apply()

    /** 1080p en vez de 720p (solo cuando se graba una cámara). */
    var fullHd: Boolean
        get() = p.getBoolean("fhd", false)
        set(v) = p.edit().putBoolean("fhd", v).apply()

    /** 0 = baja, 1 = media, 2 = alta. */
    var sensitivity: Int
        get() = p.getInt("sens", 1)
        set(v) = p.edit().putInt("sens", v).apply()


    /** Fuerza (en g) que cuenta como choque. */
    val gThreshold: Float
        get() = when (sensitivity) { 0 -> 3.0f; 2 -> 1.7f; else -> 2.3f }
}
