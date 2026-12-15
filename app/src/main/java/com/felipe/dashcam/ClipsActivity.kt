package com.felipe.dashcam

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors

/** Lista de clips del bucle (los más nuevos arriba). Tocar = ver, mantener = guardar/borrar. */
class ClipsActivity : ComponentActivity() {

    private lateinit var list: ListView
    private var files: List<File> = emptyList()
    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(pad, pad, pad, pad)
        }
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        root.addView(TextView(this).apply {
            text = "GRABACIONES"
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.NORMAL)
            letterSpacing = 0.18f
        })
        root.addView(TextView(this).apply {
            text = "Toca para ver · mantén presionado para guardar o borrar"
            setTextColor(MainActivity.GRAY)
            textSize = 13f
            setPadding(0, pad / 4, 0, pad)
        })
        list = ListView(this).apply {
            divider = android.graphics.drawable.ColorDrawable(MainActivity.LINE)
            dividerHeight = 1
        }
        root.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        list.setOnItemClickListener { _, _, pos, _ -> play(files[pos]) }
        list.setOnItemLongClickListener { _, _, pos, _ -> options(files[pos]); true }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun load() {
        files = Storage.loopFiles(this)
        val labels = files.map { f ->
            val mb = f.length() / (1024 * 1024)
            val cam = if (f.name.contains("CABINA")) "Cabina" else "Camino"
            val date = f.name.removePrefix("DASH_").substringBefore("_${if (cam == "Cabina") "CABINA" else "CAMINO"}")
                .replace('_', ' ').replaceFirst(Regex("(\\d{2})-(\\d{2})-(\\d{2})$"), "$1:$2:$3")
            "$cam · $date · $mb MB"
        }
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup) =
                super.getView(position, convertView, parent).also {
                    val tv = it as TextView
                    val label = labels[position]
                    val cut = label.indexOf(" · ")
                    val span = android.text.SpannableString(label)
                    if (cut > 0) span.setSpan(
                        android.text.style.ForegroundColorSpan(
                            if (label.startsWith("Cabina")) MainActivity.AMARILLO else MainActivity.FUCSIA
                        ), 0, cut, 0
                    )
                    tv.text = span
                    tv.setTextColor(Color.WHITE)
                    tv.textSize = 15f
                }
        }
        if (files.isEmpty()) Toast.makeText(this, "Aún no hay grabaciones", Toast.LENGTH_SHORT).show()
    }

    private fun play(f: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (t: Throwable) {
            Toast.makeText(this, "No hay reproductor de video", Toast.LENGTH_SHORT).show()
        }
    }

    private fun options(f: File) {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(f.name)
            .setItems(arrayOf("Guardar en Galería", "Compartir", "Borrar")) { _, which ->
                when (which) {
                    0 -> io.execute {
                        val ok = Storage.copyToGallery(this, f)
                        runOnUiThread {
                            Toast.makeText(this, if (ok) "Guardado en Galería > Dashcam" else "No se pudo guardar",
                                Toast.LENGTH_SHORT).show()
                        }
                    }
                    1 -> {
                        val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                        startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("video/mp4")
                                .putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Compartir clip"))
                    }
                    2 -> { f.delete(); load() }
                }
            }
            .show()
    }
}
