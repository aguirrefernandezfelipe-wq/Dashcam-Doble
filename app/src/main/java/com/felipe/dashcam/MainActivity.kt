package com.felipe.dashcam

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var statusTv: TextView
    private lateinit var previewView: PreviewView
    private lateinit var recInfo: TextView
    private lateinit var mainBtn: Button
    private lateinit var camBtn: Button
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var showFront = false
    private val ui = Handler(Looper.getMainLooper())

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            if (res[Manifest.permission.CAMERA] == true || hasPerm(Manifest.permission.CAMERA)) {
                bindPreview()
            } else {
                Toast.makeText(this, "Sin permiso de cámara no se puede grabar", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        showFront = prefs.cameraMode == 1
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(buildUi())
        askPermissions()
    }

    override fun onStart() {
        super.onStart()
        ui.post(tick)
    }

    override fun onStop() {
        ui.removeCallbacks(tick)
        super.onStop()
    }

    // ---------- interfaz ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(text: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 16f
        setBackgroundColor(color)
        isAllCaps = false
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
        ).apply { topMargin = dp(8) }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0F17"))
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = "Dashcam Doble"
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        })
        statusTv = TextView(this).apply {
            setTextColor(Color.parseColor("#9CA3AF"))
            textSize = 14f
            setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(statusTv)

        val frame = android.widget.FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.BLACK)
        }
        previewView = PreviewView(this)
        frame.addView(previewView)
        recInfo = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }
        frame.addView(recInfo)
        root.addView(frame)

        camBtn = button(if (showFront) "Ver cámara del camino" else "Ver cámara de cabina", Color.parseColor("#374151")) {
            showFront = !showFront
            camBtn.text = if (showFront) "Ver cámara del camino" else "Ver cámara de cabina"
            bindPreview()
        }
        root.addView(camBtn)

        mainBtn = button("● INICIAR GRABACIÓN", Color.parseColor("#DC2626")) { toggleRecording() }
        root.addView(mainBtn)

        root.addView(button("★ Guardar clip ahora", Color.parseColor("#D97706")) {
            if (DashcamService.recording) {
                startService(Intent(this, DashcamService::class.java).setAction(DashcamService.ACTION_SAVE))
                Toast.makeText(this, "Clip protegido: queda en Galería > Dashcam", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Primero inicia la grabación", Toast.LENGTH_SHORT).show()
            }
        })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val half = { b: Button ->
            b.layoutParams = LinearLayout.LayoutParams(0, dp(52), 1f).apply {
                topMargin = dp(8); marginEnd = dp(4); marginStart = dp(4)
            }
            b
        }
        row.addView(half(button("Grabaciones", Color.parseColor("#1F2937")) {
            startActivity(Intent(this, ClipsActivity::class.java))
        }))
        row.addView(half(button("Ajustes", Color.parseColor("#1F2937")) { showSettings() }))
        root.addView(row)
        return root
    }

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1000)
        }
    }

    private fun refresh() {
        val rec = DashcamService.running
        statusTv.text = DashcamService.status +
            if (rec && !DashcamService.dual && prefs.cameraMode == 2 && DashcamService.recording)
                "\nEste teléfono no permite usar las dos cámaras a la vez: se graba solo el camino.\n" +
                    "En Ajustes puedes elegir grabar la cabina en su lugar."
            else ""
        mainBtn.text = if (rec) "■ DETENER" else "● INICIAR GRABACIÓN"
        mainBtn.setBackgroundColor(Color.parseColor(if (rec) "#374151" else "#DC2626"))
        camBtn.visibility = if (rec) View.GONE else View.VISIBLE
        if (rec) {
            previewView.visibility = View.INVISIBLE
            recInfo.visibility = View.VISIBLE
            recInfo.text = "● REC\n\nPuedes apagar la pantalla:\nsigue grabando en segundo plano.\n\n" +
                "Los clips con choque o guardados a mano\nquedan en Galería > Dashcam."
        } else {
            recInfo.visibility = View.GONE
            previewView.visibility = View.VISIBLE
            if (preview == null && hasPerm(Manifest.permission.CAMERA)) bindPreview()
        }
    }

    // ---------- vista previa (para apuntar el teléfono) ----------

    private fun bindPreview() {
        if (DashcamService.running || !hasPerm(Manifest.permission.CAMERA)) return
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (DashcamService.running) return@addListener
            val p = future.get()
            provider = p
            preview?.let { p.unbind(it) }
            val pv = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val sel = if (showFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                p.bindToLifecycle(this, sel, pv)
                preview = pv
            } catch (t: Throwable) {
                statusTv.text = "No se pudo mostrar la cámara: ${t.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun unbindPreview() {
        preview?.let { provider?.unbind(it) }
        preview = null
    }

    // ---------- grabación ----------

    private fun toggleRecording() {
        if (DashcamService.running) {
            startService(Intent(this, DashcamService::class.java).setAction(DashcamService.ACTION_STOP))
            return
        }
        if (!hasPerm(Manifest.permission.CAMERA)) { askPermissions(); return }
        unbindPreview()
        DashcamService.status = "Iniciando…"
        ContextCompat.startForegroundService(
            this, Intent(this, DashcamService::class.java).setAction(DashcamService.ACTION_START)
        )
        maybeAskBattery()
    }

    // ---------- permisos ----------

    private fun hasPerm(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun askPermissions() {
        val list = mutableListOf(Manifest.permission.CAMERA)
        if (prefs.audio) list += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        if (Build.VERSION.SDK_INT <= 28) list += Manifest.permission.WRITE_EXTERNAL_STORAGE
        val missing = list.filter { !hasPerm(it) }
        if (missing.isEmpty()) bindPreview() else permLauncher.launch(missing.toTypedArray())
    }

    /** Samsung cierra apps en segundo plano: pedir que no la optimice. */
    @SuppressLint("BatteryLife")
    private fun maybeAskBattery() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (_: Throwable) {}
    }

    // ---------- ajustes ----------

    private val camNames = arrayOf(
        "Camino (cámara trasera)",
        "Cabina (cámara frontal)",
        "Ambas (solo si el teléfono lo permite)"
    )

    private fun showSettings() {
        val items = arrayOf(
            "Duración de cada clip: ${prefs.segmentMin} min",
            "Espacio máximo: ${prefs.limitGb} GB",
            "Cámara a grabar: ${camNames[prefs.cameraMode]}",
            "Calidad: ${if (prefs.fullHd) "1080p" else "720p"}",
            "Grabar audio: ${if (prefs.audio) "Sí" else "No"}",
            "Sensibilidad a choques: ${arrayOf("Baja", "Media", "Alta")[prefs.sensitivity]}"
        )
        AlertDialog.Builder(this)
            .setTitle("Ajustes (se aplican al iniciar)")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pick("Duración de cada clip", arrayOf("1 min", "2 min", "3 min", "5 min"),
                        listOf(1, 2, 3, 5).indexOf(prefs.segmentMin)) { prefs.segmentMin = listOf(1, 2, 3, 5)[it] }
                    1 -> pick("Espacio máximo", arrayOf("2 GB", "4 GB", "6 GB", "8 GB", "12 GB", "16 GB"),
                        listOf(2, 4, 6, 8, 12, 16).indexOf(prefs.limitGb)) { prefs.limitGb = listOf(2, 4, 6, 8, 12, 16)[it] }
                    2 -> pick("Cámara a grabar", camNames, prefs.cameraMode) {
                        prefs.cameraMode = it
                        showFront = it == 1
                        camBtn.text = if (showFront) "Ver cámara del camino" else "Ver cámara de cabina"
                        bindPreview()
                    }
                    3 -> prefs.fullHd = !prefs.fullHd
                    4 -> {
                        prefs.audio = !prefs.audio
                        if (prefs.audio && !hasPerm(Manifest.permission.RECORD_AUDIO)) {
                            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                        }
                    }
                    5 -> pick("Sensibilidad a choques", arrayOf("Baja (solo golpes fuertes)", "Media", "Alta (detecta golpes suaves)"),
                        prefs.sensitivity) { prefs.sensitivity = it }
                }
                if (which in listOf(3, 4)) showSettings()
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun pick(title: String, options: Array<String>, current: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(options, current) { d, which ->
                onPick(which)
                d.dismiss()
                showSettings()
            }
            .show()
    }
}
