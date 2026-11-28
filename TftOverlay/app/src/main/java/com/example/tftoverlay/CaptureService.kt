package com.example.tftoverlay

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.*
import android.widget.*
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.abs

class CaptureService : Service() {
    // Các vùng đọc. HUD bám theo góc màn hình nên tính theo chiều cao H (không theo chiều rộng)
    // để đúng cả trên màn hình dài. Chỉnh các số này nếu đọc sai (xem nút "Gỡ lỗi").
    private val SHOP_TOP = 0.78f      // cửa hàng: từ 78% chiều cao xuống đáy
    private val TOP_BAND = 0.18f      // vòng đấu: 18% phía trên
    private val HUD_Y0 = 0.76f        // vàng / cấp: từ 76% đến 98% chiều cao
    private val HUD_Y1 = 0.98f
    private val HUD_W = 0.20f         // bề rộng ô vàng / cấp (tính theo H)
    private val LIST_W = 0.19f        // bề rộng bảng người chơi bên phải (tính theo H)
    private val LIST_Y0 = 0.12f
    private val LIST_Y1 = 0.75f
    private val ROUND = Regex("""([1-7])\s*[-–—]\s*([1-7])""")

    private val handler = Handler(Looper.getMainLooper())
    private val ocr = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private var mp: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var capW = 0
    private var capH = 0
    private var busy = false
    private var playerName = ""

    // Trạng thái ván đấu
    private val bought = mutableSetOf<String>()
    private val seen = mutableMapOf<String, Int>()
    private var stage = 0
    private var round = 0
    private var gold = -1
    private var level = -1
    private var hp = -1
    private var gCand = -1
    private var lCand = -1
    private var hCand = -1
    private var locked: Comp? = null
    private var prevShop: List<String> = emptyList()
    private var pending: String? = null
    private var lastShop: List<String> = emptyList()
    private var lastActive = 0L
    private var lowHits = 0
    private var expanded = true
    private var debugOn = false
    private var debugText = ""

    // Giao diện nổi
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var header: TextView
    private lateinit var body: TextView
    private lateinit var dbg: TextView
    private lateinit var chips: LinearLayout
    private lateinit var chipsScroll: HorizontalScrollView

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, f: Int, id: Int): Int {
        if (intent == null) return START_NOT_STICKY
        val prefs = getSharedPreferences("tft", MODE_PRIVATE)
        playerName = prefs.getString("name", "") ?: ""
        prefs.getString("comps_json", null)?.let { j -> parseComps(j)?.let { COMPS = it } }
        val ch = NotificationChannel("tft", "TFT", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        startForeground(1, Notification.Builder(this, "tft").setContentTitle("Gia sư TFT đang chạy")
            .setSmallIcon(android.R.drawable.ic_menu_view).build())
        val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("data", Intent::class.java)!!
        else @Suppress("DEPRECATION") (intent.getParcelableExtra<Intent>("data")!!)
        mp = (getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager)
            .getMediaProjection(intent.getIntExtra("code", 0), data)
        mp!!.registerCallback(object : MediaProjection.Callback() {}, handler)
        buildOverlay()
        setupCapture()
        render()
        handler.post(loop)
        return START_NOT_STICKY
    }

    private val loop = object : Runnable {
        override fun run() {
            scan()
            val active = lastActive != 0L && SystemClock.elapsedRealtime() - lastActive < 20000
            handler.postDelayed(this, if (active) 2500L else 5000L)
        }
    }

    private fun realSize(): Pair<Int, Int> {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = w.maximumWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val m = DisplayMetrics()
            @Suppress("DEPRECATION") w.defaultDisplay.getRealMetrics(m)
            m.widthPixels to m.heightPixels
        }
    }

    // Tạo lại vùng chụp khi xoay màn hình (game chạy ngang)
    private fun setupCapture() {
        val (cw, ch) = realSize()
        if (cw == capW && ch == capH && reader != null) return
        capW = cw; capH = ch
        val old = reader
        val r = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2)
        reader = r
        val dpi = resources.displayMetrics.densityDpi
        if (vd == null) {
            vd = mp!!.createVirtualDisplay("cap", cw, ch, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler)
        } else {
            vd!!.resize(cw, ch, dpi)
            vd!!.surface = r.surface
        }
        old?.close()
    }

    private fun crop(bmp: Bitmap, x0: Int, y0: Int, x1: Int, y1: Int, scale: Int = 1): Bitmap {
        val l = x0.coerceIn(0, bmp.width - 1)
        val t = y0.coerceIn(0, bmp.height - 1)
        val r = x1.coerceIn(l + 1, bmp.width)
        val b = y1.coerceIn(t + 1, bmp.height)
        val c = Bitmap.createBitmap(bmp, l, t, r - l, b - t)
        return if (scale > 1) Bitmap.createScaledBitmap(c, c.width * scale, c.height * scale, true) else c
    }

    private fun scan() {
        if (busy) return
        setupCapture()
        val r = reader ?: return
        val img = r.acquireLatestImage() ?: return
        val bmp = try {
            val p = img.planes[0]
            val full = Bitmap.createBitmap(p.rowStride / p.pixelStride, capH, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(p.buffer)
            Bitmap.createBitmap(full, 0, 0, capW, capH)
        } finally { img.close() }
        // Che bảng nổi của chính app để không đọc nhầm chữ của nó
        if (panel.width > 0 && bmp.isMutable) {
            val loc = IntArray(2)
            panel.getLocationOnScreen(loc)
            Canvas(bmp).drawRect(
                Rect(loc[0], loc[1], loc[0] + panel.width, loc[1] + panel.height),
                Paint().apply { color = Color.BLACK })
        }
        val w = capW; val h = capH
        val side = (h * HUD_W).toInt()
        val y0 = (h * HUD_Y0).toInt(); val y1 = (h * HUD_Y1).toInt()
        val crops = listOf(
            crop(bmp, 0, 0, w, (h * TOP_BAND).toInt()),                                  // 0 vòng đấu
            crop(bmp, 0, (h * SHOP_TOP).toInt(), w, h),                                  // 1 cửa hàng
            crop(bmp, w - side, y0, w, y1, 2),                                           // 2 vàng
            crop(bmp, 0, y0, side, y1, 2),                                               // 3 cấp
            crop(bmp, w - (h * LIST_W).toInt(), (h * LIST_Y0).toInt(), w, (h * LIST_Y1).toInt()) // 4 bảng người chơi
        )
        busy = true
        val tasks = crops.map { ocr.process(InputImage.fromBitmap(it, 0)) }
        Tasks.whenAllSuccess<Text>(tasks)
            .addOnSuccessListener { res -> busy = false; onResult(res) }
            .addOnFailureListener { busy = false }
    }

    // Lấy số có chữ to nhất trong vùng (số vàng / cấp là số lớn nhất trong vòng tròn)
    private fun bigNumber(t: Text, lo: Int, hi: Int): Int? {
        var best: Int? = null
        var bestH = -1
        for (b in t.textBlocks) for (l in b.lines) for (e in l.elements) {
            val s = e.text.trim()
            if (s.isNotEmpty() && s.length <= 3 && s.all { it.isDigit() }) {
                val v = s.toInt()
                val eh = e.boundingBox?.height() ?: 0
                if (v in lo..hi && eh > bestH) { best = v; bestH = eh }
            }
        }
        return best
    }

    // Tìm dòng có tên của bạn trong bảng người chơi, lấy số máu ngay bên dưới
    private fun readHp(t: Text): Int? {
        val name = norm(playerName)
        if (name.length < 3) return null
        val lines = t.textBlocks.flatMap { it.lines }
        val own = lines.firstOrNull {
            val n = norm(it.text)
            n.length >= 3 && (name.startsWith(n) || n.startsWith(name))
        } ?: return null
        val oy = own.boundingBox?.centerY()?.toFloat() ?: return null
        val lo = oy + capH * 0.01f
        val hi = oy + capH * 0.075f
        var best: Pair<Int, Float>? = null
        for (l in lines) {
            val cy = l.boundingBox?.centerY()?.toFloat() ?: continue
            if (cy < lo || cy > hi) continue
            val v = Regex("\\d{1,3}").findAll(l.text).map { it.value.toInt() }
                .filter { it in 1..100 }.lastOrNull() ?: continue
            val d = cy - oy
            if (d < (best?.second ?: Float.MAX_VALUE)) best = v to d
        }
        return best?.first
    }

    private fun onResult(res: List<Text>) {
        val names = matchShop(res[1].text)
        val hasRound = updateRound(res[0].text)

        // Chỉ nhận số liệu khi đọc giống nhau 2 lần liên tiếp, để tránh đọc nhầm
        val oldGold = gold
        bigNumber(res[2], 0, 200)?.let { if (it == gCand) gold = it; gCand = it }
        bigNumber(res[3], 1, 10)?.let { if (it == lCand) level = it; lCand = it }
        readHp(res[4])?.let { if (it == hCand) hp = it; hCand = it }
        val dropped = oldGold >= 0 && gold in 0 until oldGold

        debugText = "vang=[${clip(res[2].text)}]→$gold  cap=[${clip(res[3].text)}]→$level\n" +
            "mau=[${clip(res[4].text)}]→$hp  vong=[${clip(res[0].text)}]→$stage-$round"

        val now = SystemClock.elapsedRealtime()
        if (names.isNotEmpty() || hasRound) lastActive = now
        if (lastActive != 0L && now - lastActive > 60000) { resetMatch(); lastActive = 0L }
        if (names.isNotEmpty()) { trackShop(names, dropped); lastShop = names }
        render()
    }

    private fun clip(s: String) = s.replace("\n", " ").take(34)

    private fun updateRound(top: String): Boolean {
        val m = ROUND.find(top) ?: return false
        val s = m.groupValues[1].toInt()
        val r = m.groupValues[2].toInt()
        val k = s * 10 + r
        val cur = stage * 10 + round
        if (stage == 0 || k >= cur) { stage = s; round = r; lowHits = 0 }
        else if (k <= 21 && cur > 30) {
            lowHits++
            if (lowHits >= 3) { resetMatch(); stage = s; round = r }
        }
        return true
    }

    // Tướng biến mất đơn lẻ khỏi cửa hàng + vàng giảm = đã mua. Không có vàng thì phải thấy mất 2 lần liên tiếp.
    private fun trackShop(names: List<String>, goldDropped: Boolean) {
        val cur = names.map { norm(it) }.distinct()
        val added = cur.filter { it !in prevShop }
        val gone = prevShop.filter { it !in cur }
        pending?.let { p -> if (added.isEmpty() && p !in cur) bought.add(p); pending = null }
        if (prevShop.isNotEmpty() && added.isEmpty() && gone.size == 1) {
            if (goldDropped) bought.add(gone[0]) else pending = gone[0]
        }
        added.forEach { seen[it] = (seen[it] ?: 0) + 1 }
        prevShop = cur
    }

    private fun resetMatch() {
        bought.clear(); seen.clear(); locked = null
        prevShop = emptyList(); pending = null; lastShop = emptyList()
        stage = 0; round = 0; lowHits = 0
        gold = -1; level = -1; hp = -1; gCand = -1; lCand = -1; hCand = -1
    }

    private fun chooseLock(ranked: List<Pair<Comp, Int>>) {
        if (bought.isEmpty() && seen.isEmpty()) return
        val best = ranked[0]
        val cur = locked
        if (cur == null) {
            val gap = best.second - ranked[1].second
            if (stage >= 4 || (stage == 3 && gap >= 8 && bought.size >= 2)) locked = best.first
        } else {
            val curScore = ranked.firstOrNull { it.first.name == cur.name }?.second ?: 0
            if (best.second - curScore >= 15) locked = best.first
        }
    }

    private fun render() {
        val now = SystemClock.elapsedRealtime()
        val active = lastActive != 0L && now - lastActive < 20000
        chips.removeAllViews()
        body.visibility = if (expanded) View.VISIBLE else View.GONE
        dbg.visibility = if (debugOn) View.VISIBLE else View.GONE
        dbg.text = debugText
        if (!active) {
            header.text = "Gia sư TFT: chưa vào trận"
            body.text = "Mở một ván đấu. App sẽ tự đọc cửa hàng, vòng, vàng, cấp và máu rồi hướng dẫn từng bước."
            chipsScroll.visibility = View.GONE
            return
        }
        val st = if (stage == 0) 2 else stage
        val rd = if (round == 0) 1 else round
        val ranked = rank(bought, seen, st)
        chooseLock(ranked)
        val lk = locked
        val plan = lk?.let { planOf(it) }
        header.text = (if (stage == 0) "Vòng ?" else "Vòng $stage-$round") +
            " • " + (lk?.name ?: "đang chọn hướng")

        val sb = StringBuilder()
        sb.append("Vàng ${if (gold >= 0) gold else "?"} • Cấp ${if (level >= 0) level else "?"} • Máu ${if (hp >= 0) hp else "?"}\n")
        if (lk != null) {
            val missing = lk.champs.filter { norm(it) !in bought }.take(5)
            sb.append("Đã chốt: ${lk.name}\n")
            if (missing.isNotEmpty()) sb.append("Còn cần: ${missing.joinToString(", ")}\n")
        } else if (bought.isEmpty() && seen.isEmpty()) {
            sb.append("Chưa có dữ liệu tướng của bạn. Hướng đang mạnh: ${ranked.take(2).joinToString(" / ") { it.first.name }}\n")
        } else {
            sb.append("Chưa chốt, giữ linh hoạt. Đang hợp: ${ranked.take(2).joinToString(" / ") { it.first.name }}\n")
        }
        val live = liveTips(st, rd, gold, level, hp, plan)
        if (live.isNotEmpty()) sb.append("\nTình hình của bạn:\n- ${live.joinToString("\n- ")}\n")
        stepNow(st, rd)?.let { sb.append("\nBây giờ: ${it.text}") }
        stepNext(st, rd)?.let { sb.append("\n\nTiếp theo (${it.s}-${it.r}): ${it.text}") }
        plan?.let { sb.append("\n\n${planTip(it)}") }
        if (stage == 0) sb.append("\n(Chưa đọc được vòng. Chạm \"Vòng +1\" để chỉnh tay.)")
        if (playerName.length < 3) sb.append("\n(Chưa nhập tên trong game nên chưa đọc được máu.)")
        body.text = sb.toString()

        val target = (lk ?: ranked[0].first).champs.map { norm(it) }.toSet()
        chipsScroll.visibility = if (expanded && lastShop.isNotEmpty()) View.VISIBLE else View.GONE
        lastShop.forEach { chips.addView(chip(it, norm(it) in target)) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun chip(name: String, good: Boolean): TextView {
        val k = norm(name)
        return TextView(this).apply {
            text = (if (k in bought) "✓ " else if (good) "★ " else "") + name
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setBackgroundColor(if (good) 0xFF0F766E.toInt() else 0xFF2A3548.toInt())
            setPadding(dp(8), dp(4), dp(8), dp(4))
            val p = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            p.rightMargin = dp(6)
            layoutParams = p
            setOnClickListener { if (!bought.add(k)) bought.remove(k); render() }
        }
    }

    private fun small(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t
        setTextColor(0xFF4FD1C5.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(0, dp(8), dp(16), 0)
        setOnClickListener { onClick() }
    }

    private fun buildOverlay() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xE610151F.toInt())
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        header = TextView(this).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
        }
        body = TextView(this).apply {
            setTextColor(0xFFDDE6F3.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(6), 0, 0)
        }
        dbg = TextView(this).apply {
            setTextColor(0xFFF0B35A.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(0, dp(6), 0, 0)
        }
        chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipsScroll = HorizontalScrollView(this).apply {
            setPadding(0, dp(6), 0, 0)
            addView(chips)
        }
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        bar.addView(small("Vòng +1") {
            stage = if (stage == 0 || stage >= 6) 2 else stage + 1
            round = 1
            lastActive = SystemClock.elapsedRealtime()
            render()
        })
        bar.addView(small("Ván mới") { resetMatch(); lastActive = SystemClock.elapsedRealtime(); render() })
        bar.addView(small("Gỡ lỗi") { debugOn = !debugOn; render() })
        bar.addView(small("Tắt") { stopSelf() })
        panel.addView(header); panel.addView(body); panel.addView(chipsScroll)
        panel.addView(dbg); panel.addView(bar)

        lp = WindowManager.LayoutParams(dp(300), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = 0; lp.y = dp(40)

        // Kéo tiêu đề để di chuyển, chạm để thu gọn / mở rộng
        header.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                        if (abs(dx) + abs(dy) > 10) moved = true
                        lp.x = sx + dx; lp.y = sy + dy
                        wm.updateViewLayout(panel, lp)
                    }
                    MotionEvent.ACTION_UP -> if (!moved) { expanded = !expanded; render() }
                }
                return true
            }
        })
        wm.addView(panel, lp)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try { wm.removeView(panel) } catch (e: Exception) {}
        vd?.release(); reader?.close(); mp?.stop()
        super.onDestroy()
    }
}
