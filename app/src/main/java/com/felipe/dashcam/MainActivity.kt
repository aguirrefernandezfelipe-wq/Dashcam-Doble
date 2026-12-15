package com.felipe.dashcam

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.FrameLayout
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

    companion object {
        val BLACK = Color.parseColor("#000000")
        val CARD = Color.parseColor("#111111")
        val LINE = Color.parseColor("#262626")
        val GRAY = Color.parseColor("#8A8A8A")
        val FUCSIA = Color.parseColor("#FF1F8E")
        val AMARILLO = Color.parseColor("#FFD60A")
    }

    private lateinit var prefs: Prefs
    private lateinit var statusTv: TextView
    private lateinit var previewView: PreviewView
    private lateinit var recPanel: LinearLayout
    private lateinit var recTime: TextView
    private lateinit var recDot: TextView
    private lateinit var camChip: TextView
    private lateinit var recBtnOuter: FrameLayout
    private lateinit var recBtnInner: View
    private lateinit var recLabel: TextView
    private var pulse: ObjectAnimator? = null
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var showFront = false
    private var lastRunning: Boolean? = null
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
        window.statusBarColor = BLACK
        window.navigationBarColor = BLACK
        setContentView(buildUi())
        askPermissions()
    }

    override fun onStart() {
        super.onStart()
        lastRunning = null
        ui.post(tick)
    }

    override fun onStop() {
        ui.removeCallbacks(tick)
        super.onStop()
    }

    // ---------- estilo ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(fill: Int, radius: Int, stroke: Int = 0, strokeColor: Int = 0) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radius).toFloat()
            if (stroke > 0) setStroke(dp(stroke), strokeColor)
        }

    private fun oval(fill: Int, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        if (stroke > 0) setStroke(dp(stroke), strokeColor)
    }

    private fun pill(text: String, accent: Int, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(accent)
        textSize = 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        background = rounded(BLACK, 28, 1, if (accent == Color.WHITE) LINE else accent)
        isClickable = true
        setOnClickListener { onClick() }
    }

    // ---------- interfaz ----------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BLACK)
            setPadding(dp(20), dp(18), dp(20), dp(20))
        }

        // Encabezado: DASHCAM ●
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "DASHCAM"
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            letterSpacing = 0.18f
        })
        header.addView(View(this).apply {
            background = oval(FUCSIA)
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply { marginStart = dp(8) }
        })
        root.addView(header)

        statusTv = TextView(this).apply {
            setTextColor(GRAY)
            textSize = 13f
            setPadding(0, dp(4), 0, dp(14))
        }
        root.addView(statusTv)

        // Visor con esquinas redondeadas
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            background = rounded(CARD, 22, 1, LINE)
            clipToOutline = true
        }
        previewView = PreviewView(this)
        frame.addView(previewView)

        camChip = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            letterSpacing = 0.08f
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = rounded(Color.parseColor("#B3000000"), 20, 1, FUCSIA)
            setOnClickListener {
                showFront = !showFront
                updateChip()
                bindPreview()
            }
        }
        frame.addView(camChip, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(dp(12), dp(12), 0, 0) })
        updateChip()

        recPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        val recRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        recDot = TextView(this).apply {
            text = "●"
            setTextColor(FUCSIA)
            textSize = 22f
        }
        recRow.addView(recDot)
        recRow.addView(TextView(this).apply {
            text = "  REC"
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            letterSpacing = 0.2f
        })
        recPanel.addView(recRow)
        recTime = TextView(this).apply {
            setTextColor(AMARILLO)
            textSize = 44f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(10))
        }
        recPanel.addView(recTime)
        recPanel.addView(TextView(this).apply {
            text = "Puedes apagar la pantalla.\nSigue grabando en segundo plano."
            setTextColor(GRAY)
            textSize = 13f
            gravity = Gravity.CENTER
        })
        frame.addView(recPanel, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        root.addView(frame)

        // Botón de grabar redondo
        val recArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(18), 0, dp(6))
        }
        recBtnOuter = FrameLayout(this).apply {
            background = oval(BLACK, 3, FUCSIA)
            isClickable = true
            setOnClickListener { toggleRecording() }
        }
        recBtnInner = View(this)
        recBtnOuter.addView(recBtnInner, FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER))
        recArea.addView(recBtnOuter, LinearLayout.LayoutParams(dp(78), dp(78)))
        recLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            letterSpacing = 0.2f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(0, dp(8), 0, 0)
        }
        recArea.addView(recLabel)
        root.addView(recArea)

        // Guardar clip
        root.addView(pill("★  GUARDAR CLIP", AMARILLO) {
            if (DashcamService.recording) {
                startService(Intent(this, DashcamService::class.java).setAction(DashcamService.ACTION_SAVE))
                Toast.makeText(this, "Clip protegido en Galería > Dashcam", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Primero inicia la grabación", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(10) })

        // Grabaciones · Ajustes
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(pill("GRABACIONES", Color.WHITE) {
            startActivity(Intent(this, ClipsActivity::class.java))
        }, LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginEnd = dp(5) })
        row.addView(pill("AJUSTES", Color.WHITE) { showSettings() },
            LinearLayout.LayoutParams(0, dp(50), 1f).apply { marginStart = dp(5) })
        root.addView(row, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })
        return root
    }

    private fun updateChip() {
        camChip.text = if (showFront) "CABINA  ⇄" else "CAMINO  ⇄"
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
                " · este teléfono graba solo una cámara" else ""

        if (DashcamService.recStart > 0) {
            val t = (System.currentTimeMillis() - DashcamService.recStart) / 1000
            recTime.text = String.format("%02d:%02d:%02d", t / 3600, (t / 60) % 60, t % 60)
        } else {
            recTime.text = "--:--:--"
        }

        if (lastRunning == rec) {
            if (!rec && preview == null && hasPerm(Manifest.permission.CAMERA)) bindPreview()
            return
        }
        lastRunning = rec

        if (rec) {
            recBtnInner.background = rounded(FUCSIA, 8)
            (recBtnInner.layoutParams as FrameLayout.LayoutParams).apply { width = dp(30); height = dp(30) }
            recBtnInner.requestLayout()
            recLabel.text = "DETENER"
            previewView.visibility = View.INVISIBLE
            camChip.visibility = View.GONE
            recPanel.visibility = View.VISIBLE
            pulse = ObjectAnimator.ofFloat(recDot, "alpha", 1f, 0.15f).apply {
                duration = 700
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        } else {
            recBtnInner.background = oval(FUCSIA)
            (recBtnInner.layoutParams as FrameLayout.LayoutParams).apply { width = dp(54); height = dp(54) }
            recBtnInner.requestLayout()
            recLabel.text = "GRABAR"
            pulse?.cancel()
            recPanel.visibility = View.GONE
            previewView.visibility = View.VISIBLE
            camChip.visibility = View.VISIBLE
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

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    private fun showSettings() {
        val items = arrayOf(
            "Duración de cada clip · ${prefs.segmentMin} min",
            "Espacio máximo · ${prefs.limitGb} GB",
            "Cámara · ${camNames[prefs.cameraMode]}",
            "Calidad · ${if (prefs.fullHd) "1080p" else "720p"}",
            "Audio · ${if (prefs.audio) "Sí" else "No"}",
            "Sensibilidad a choques · ${arrayOf("Baja", "Media", "Alta")[prefs.sensitivity]}"
        )
        dialog()
            .setTitle("Ajustes")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pick("Duración de cada clip", arrayOf("1 min", "2 min", "3 min", "5 min"),
                        listOf(1, 2, 3, 5).indexOf(prefs.segmentMin)) { prefs.segmentMin = listOf(1, 2, 3, 5)[it] }
                    1 -> pick("Espacio máximo", arrayOf("2 GB", "4 GB", "6 GB", "8 GB", "12 GB", "16 GB"),
                        listOf(2, 4, 6, 8, 12, 16).indexOf(prefs.limitGb)) { prefs.limitGb = listOf(2, 4, 6, 8, 12, 16)[it] }
                    2 -> pick("Cámara a grabar", camNames, prefs.cameraMode) {
                        prefs.cameraMode = it
                        showFront = it == 1
                        updateChip()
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
        dialog()
            .setTitle(title)
            .setSingleChoiceItems(options, current) { d, which ->
                onPick(which)
                d.dismiss()
                showSettings()
            }
            .show()
    }
}
