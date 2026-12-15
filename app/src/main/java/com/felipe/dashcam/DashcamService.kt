package com.felipe.dashcam

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ConcurrentCamera
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * Servicio que graba en segundo plano (también con la pantalla apagada).
 * Graba en bucle: clips de N minutos y borra los más viejos al llenarse el espacio.
 */
class DashcamService : LifecycleService(), SensorEventListener {

    companion object {
        const val ACTION_START = "com.felipe.dashcam.START"
        const val ACTION_STOP = "com.felipe.dashcam.STOP"
        const val ACTION_SAVE = "com.felipe.dashcam.SAVE"
        private const val CHANNEL = "dashcam"
        private const val NID = 1

        @Volatile var running = false
        @Volatile var recording = false
        @Volatile var dual = false
        @Volatile var status = "Detenida"
        @Volatile var recStart = 0L
    }

    private lateinit var prefs: Prefs
    private var provider: ProcessCameraProvider? = null
    private val cams = mutableListOf<CamChannel>()
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val saved = HashSet<String>()
    private var lastImpact = 0L
    private var lockUntil = 0L
    private var wakeLock: PowerManager.WakeLock? = null
    private var sensorOn = false
    private val clock = SimpleDateFormat("HH:mm", Locale.US)

    /** Una cámara (camino o cabina) con su grabación actual. */
    inner class CamChannel(val tag: String, val vc: VideoCapture<Recorder>, val withAudio: Boolean) {
        var rec: Recording? = null
        var file: File? = null
        var locked = false
        var lastFile: File? = null
        var continueAfter = false

        @SuppressLint("MissingPermission")
        fun start() {
            if (rec != null) return
            val f = Storage.newFile(this@DashcamService, tag)
            file = f
            locked = System.currentTimeMillis() < lockUntil
            continueAfter = false
            var pending = vc.output.prepareRecording(
                this@DashcamService, FileOutputOptions.Builder(f).build()
            )
            if (withAudio && hasPerm(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()
            rec = try {
                pending.start(ContextCompat.getMainExecutor(this@DashcamService)) { e -> onEvent(this, e) }
            } catch (t: Throwable) {
                file = null
                setStatus("Error al grabar ($tag): ${t.message}")
                null
            }
        }

        fun stop(cont: Boolean) {
            continueAfter = cont
            rec?.stop()
        }
    }

    // ---------- ciclo de vida ----------

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        createChannel()
        ContextCompat.registerReceiver(
            this, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> { stopEverything(); return START_NOT_STICKY }
            ACTION_SAVE -> { if (running) lockNow("Clip guardado") ; return START_NOT_STICKY }
            else -> {
                goForeground("Iniciando cámaras…")
                if (!running) {
                    running = true
                    val future = ProcessCameraProvider.getInstance(this)
                    future.addListener({
                        try {
                            provider = future.get()
                            bindCameras()
                            startRecording()
                        } catch (t: Throwable) {
                            setStatus("No se pudo abrir la cámara: ${t.message}")
                        }
                    }, ContextCompat.getMainExecutor(this))
                } else if (!recording) {
                    startRecording()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        recording = false
        dual = false
        status = "Detenida"
        handler.removeCallbacksAndMessages(null)
        stopSensor()
        releaseWake()
        try { unregisterReceiver(battery) } catch (_: Throwable) {}
        try { provider?.unbindAll() } catch (_: Throwable) {}
        io.shutdown()
        super.onDestroy()
    }

    // ---------- cámaras ----------

    private fun supportsDual(p: ProcessCameraProvider): Boolean =
        Build.VERSION.SDK_INT >= 30 &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_CONCURRENT) &&
            p.availableConcurrentCameraInfos.isNotEmpty()

    private fun makeCapture(q: Quality): VideoCapture<Recorder> {
        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.from(q, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
            ).build()
        return VideoCapture.withOutput(recorder)
    }

    private fun bindCameras() {
        val p = provider ?: return
        p.unbindAll()
        cams.clear()
        dual = false

        if (prefs.cameraMode == 2 && supportsDual(p)) {
            try {
                val road = makeCapture(Quality.HD)
                val cabin = makeCapture(Quality.SD)
                p.bindToLifecycle(
                    listOf(
                        ConcurrentCamera.SingleCameraConfig(
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            UseCaseGroup.Builder().addUseCase(road).build(), this
                        ),
                        ConcurrentCamera.SingleCameraConfig(
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            UseCaseGroup.Builder().addUseCase(cabin).build(), this
                        )
                    )
                )
                cams += CamChannel("CAMINO", road, prefs.audio)
                cams += CamChannel("CABINA", cabin, false)
                dual = true
            } catch (t: Throwable) {
                p.unbindAll()
                cams.clear()
            }
        }
        if (!dual) {
            val cap = makeCapture(if (prefs.fullHd) Quality.FHD else Quality.HD)
            if (prefs.cameraMode == 1) {
                p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, cap)
                cams += CamChannel("CABINA", cap, prefs.audio)
            } else {
                p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, cap)
                cams += CamChannel("CAMINO", cap, prefs.audio)
            }
        }
    }

    // ---------- grabación ----------

    private val rotate = object : Runnable {
        override fun run() {
            if (!recording) return
            cams.forEach { it.stop(true) } // al terminar cada clip parte el siguiente
            handler.postDelayed(this, prefs.segmentMin * 60_000L)
        }
    }

    private fun startRecording() {
        if (recording || cams.isEmpty()) return
        recording = true
        recStart = System.currentTimeMillis()
        acquireWake()
        startSensor()
        cams.forEach { it.start() }
        handler.removeCallbacks(rotate)
        handler.postDelayed(rotate, prefs.segmentMin * 60_000L)
        setStatus(
            when {
                dual -> "Grabando camino + cabina"
                cams.first().tag == "CABINA" -> "Grabando cabina (cámara frontal)"
                else -> "Grabando camino (cámara trasera)"
            }
        )
    }

    private fun stopRecording() {
        recording = false
        recStart = 0L
        handler.removeCallbacks(rotate)
        cams.forEach { it.stop(false) }
        stopSensor()
        releaseWake()
    }

    private fun stopEverything() {
        stopRecording()
        setStatus("Deteniendo…")
        handler.postDelayed({
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }, 1500)
    }

    private fun onEvent(ch: CamChannel, e: VideoRecordEvent) {
        if (e !is VideoRecordEvent.Finalize) return
        val f = ch.file
        ch.rec = null
        ch.file = null
        if (f != null && f.exists()) {
            if (f.length() < 2048) {
                f.delete()
            } else {
                if (ch.locked) saveAsync(f)
                ch.lastFile = f
            }
        }
        if (ch.continueAfter && recording) ch.start()
        val inUse = cams.mapNotNull { it.file?.name }.toSet()
        val limit = prefs.limitGb.toLong() * 1024 * 1024 * 1024
        io.execute { Storage.enforceLimit(this, limit, inUse) }
    }

    /** Protege el clip actual, el anterior y lo que se grabe los próximos 30 s. */
    private fun lockNow(reason: String) {
        if (!recording) return
        lockUntil = System.currentTimeMillis() + 30_000
        cams.forEach { ch ->
            ch.locked = true
            ch.lastFile?.let { prev ->
                if (System.currentTimeMillis() - prev.lastModified() < 90_000) saveAsync(prev)
            }
        }
        vibrate()
        setStatus("$reason ${clock.format(Date())} · se copia a Galería > Dashcam")
    }

    private fun saveAsync(f: File) {
        if (!saved.add(f.name)) return
        io.execute { Storage.copyToGallery(this, f) }
    }

    // ---------- sensor de choques ----------

    private fun startSensor() {
        if (sensorOn) return
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            sensorOn = true
        }
    }

    private fun stopSensor() {
        if (!sensorOn) return
        (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(this)
        sensorOn = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
        val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        val now = System.currentTimeMillis()
        if (recording && g > prefs.gThreshold && now - lastImpact > 15_000) {
            lastImpact = now
            handler.post { lockNow("Impacto detectado") }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------- batería ----------
    // Graba sin pausa hasta que la detengas. Solo si la batería llega al 2 % sin cargador
    // cierra el clip correctamente, para que el último video no quede dañado al apagarse.

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
            val plugged = i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (level < 0 || scale <= 0) return
            val pct = level * 100 / scale
            if (running && recording && !plugged && pct <= 2) {
                setStatus("Batería al $pct %: grabación cerrada para no perder el último clip")
                stopEverything()
            }
        }
    }

    // ---------- utilidades ----------

    private fun hasPerm(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("WakelockTimeout")
    private fun acquireWake() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dashcam:rec").apply { acquire() }
    }

    private fun releaseWake() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Throwable) {}
        wakeLock = null
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
            v.vibrate(android.os.VibrationEffect.createOneShot(300, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Throwable) {}
    }

    private fun setStatus(s: String) {
        status = s
        if (running) {
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NID, buildNotif(s))
        }
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Grabación dashcam", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun servicePi(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, DashcamService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun buildNotif(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Dashcam Doble")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "★ Guardar clip", servicePi(ACTION_SAVE, 1))
            .addAction(0, "■ Detener", servicePi(ACTION_STOP, 2))
            .build()
    }

    private fun goForeground(text: String) {
        status = text
        val n = buildNotif(text)
        if (Build.VERSION.SDK_INT >= 30) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (prefs.audio && hasPerm(Manifest.permission.RECORD_AUDIO)) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NID, n, type)
        } else {
            startForeground(NID, n)
        }
    }
}
