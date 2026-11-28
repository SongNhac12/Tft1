package com.example.tftoverlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {
    private val projection = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK && r.data != null) {
            val i = Intent(this, CaptureService::class.java)
                .putExtra("code", r.resultCode).putExtra("data", r.data)
            startForegroundService(i)
        }
    }

    private fun fetch(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: Exception) { null }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        val prefs = getSharedPreferences("tft", MODE_PRIVATE)
        prefs.getString("comps_json", null)?.let { j -> parseComps(j)?.let { COMPS = it } }
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val l1 = TextView(this).apply { text = "Tên trong game (phần trước dấu #), dùng để đọc máu của bạn:" }
        val name = EditText(this).apply {
            setText(prefs.getString("name", ""))
            hint = "vd: TenCuaBan"
        }
        val l2 = TextView(this).apply { text = "\nLink danh sách đội hình (tùy chọn, để cập nhật mà không cần build lại):" }
        val url = EditText(this).apply {
            setText(prefs.getString("url", ""))
            hint = "https://gist.githubusercontent.com/.../raw/comps.json"
        }
        val status = TextView(this).apply { text = "\nĐang dùng ${COMPS.size} đội hình." }
        val btn = Button(this).apply { text = "Bắt đầu" }
        root.addView(l1); root.addView(name); root.addView(l2); root.addView(url)
        root.addView(status); root.addView(btn)
        setContentView(root)

        fun go() {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")))
            } else {
                val m = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection.launch(m.createScreenCaptureIntent())
            }
        }

        btn.setOnClickListener {
            val link = url.text.toString().trim()
            prefs.edit().putString("name", name.text.toString().trim()).putString("url", link).apply()
            if (link.isNotEmpty()) {
                status.text = "\nĐang tải danh sách đội hình..."
                Thread {
                    val txt = fetch(link)
                    val parsed = txt?.let { parseComps(it) }
                    if (txt != null && parsed != null) {
                        prefs.edit().putString("comps_json", txt).apply()
                        COMPS = parsed
                    }
                    runOnUiThread {
                        status.text = if (parsed != null) "\nĐã cập nhật ${parsed.size} đội hình từ link."
                        else "\nKhông tải được link, dùng danh sách đã lưu (${COMPS.size} đội hình)."
                        go()
                    }
                }.start()
            } else go()
        }
    }
}
