package com.example.eightballaim

import android.app.Activity
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.*

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val table = AimTableView(this)
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 16, 24, 16)
            setBackgroundColor(Color.argb(230, 25, 32, 44))
        }
        fun toggle(label: String, on: Boolean, change: (Boolean) -> Unit) =
            menu.addView(Switch(this).apply {
                text = label; setTextColor(Color.WHITE); isChecked = on
                setOnCheckedChangeListener { _, v -> change(v); table.invalidate() }
            })
        fun button(label: String, click: () -> Unit) =
            Button(this).apply { text = label; setOnClickListener { click() } }

        toggle("Auto play", false) { table.autoPlay = it }
        toggle("Garis bantu", true) { table.guide = it }
        toggle("Pocket besar", false) { table.setBigPocket(it) }
        toggle("Animasi cepat", false) { table.fast = it }
        menu.addView(TextView(this).apply { text = "Kekuatan manual"; setTextColor(Color.WHITE) })
        menu.addView(SeekBar(this).apply {
            max = 100; progress = 60
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) {
                    table.power = 0.1f + 0.9f * v / 100f
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
        menu.addView(button("AI tembak sekali") { table.aiShot() })
        menu.addView(button("Rack baru") { table.newRack() })

        val scroll = ScrollView(this).apply { addView(menu); visibility = View.GONE }
        val bar = LinearLayout(this).apply {
            addView(button("MENU") {
                scroll.visibility = if (scroll.visibility == View.GONE) View.VISIBLE else View.GONE
            })
            addView(button("TEMBAK") { table.manualShot() })
        }
        val d = resources.displayMetrics.density
        setContentView(FrameLayout(this).apply {
            addView(table)
            addView(scroll, FrameLayout.LayoutParams((240 * d).toInt(), -2, Gravity.END).apply {
                topMargin = (52 * d).toInt()
            })
            addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.TOP))
        })
    }
}

class AimTableView(context: Context) : View(context) {
    private var table = Table.rack()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private var aimX = TABLE_W * 0.7f
    private var aimY = TABLE_H / 2
    private var draggingCue = false
    private var thinking = false
    private var shot: ShotResult? = null
    private var legal = setOf<Int>()
    private var game = 0
    private var status = "Geser untuk membidik, lalu TEMBAK"
    private var scale = 1f
    private var originX = 0f
    private var originY = 0f

    var guide = true
    var fast = false
    var power = 0.64f
    var autoPlay = false
        set(v) { field = v; if (v) aiShot() }

    private val idle get() = shot == null && !thinking

    fun setBigPocket(on: Boolean) { table.pocketScale = if (on) 1.4f else 1f }

    fun newRack() {
        game++
        table = Table.rack().also { it.pocketScale = table.pocketScale }
        shot = null; thinking = false
        status = "Rack baru"
        invalidate()
        if (autoPlay) postDelayed({ aiShot() }, 500)
    }

    fun manualShot() {
        if (idle) shoot(Shot(atan2(aimY - table.cue.y, aimX - table.cue.x), MAX_SPEED * power))
    }

    fun aiShot() {
        if (!idle) return
        thinking = true
        status = "AI berpikir..."
        invalidate()
        val snapshot = table.copy()
        val id = game
        thread {
            val s = AutoPlay.best(snapshot)
            post {
                if (id != game) return@post
                thinking = false
                aimX = table.cue.x + cos(s.angle) * 300f
                aimY = table.cue.y + sin(s.angle) * 300f
                status = "AI menembak"
                invalidate()
                val ready = game
                postDelayed({ if (ready == game && idle) shoot(s) }, 400)
            }
        }
    }

    private fun shoot(s: Shot) {
        legal = table.targets().map { it.id }.toSet()
        shot = ShotResult()
        table.strike(s)
        invalidate()
    }

    private fun finish(r: ShotResult) {
        shot = null
        val eight = 8 in r.potted
        if (eight) {
            status = if (8 in legal && 0 !in r.potted) "Rack selesai!" else "Bola 8 masuk terlalu cepat"
            val id = game
            postDelayed({ if (id == game) newRack() }, 1500)
            return
        }
        if (0 in r.potted) { table.respawnCue(); status = "Foul: bola putih masuk" }
        else status = if (r.potted.isEmpty()) "Tidak ada bola masuk" else "Masuk: ${r.potted.joinToString()}"
        if (autoPlay) { val id = game; postDelayed({ if (id == game && autoPlay) aiShot() }, 300) }
    }

    private fun sx(x: Float) = originX + x * scale
    private fun sy(y: Float) = originY + y * scale

    override fun onDraw(c: Canvas) {
        shot?.let { r ->
            val pockets = table.pockets()
            var n = if (fast) 32 else 8
            while (n-- > 0 && table.moving()) table.step(r, pockets)
            if (table.moving()) postInvalidateOnAnimation() else finish(r)
        }
        c.drawColor(Color.rgb(15, 20, 27))
        scale = min((width - 60 * d) / TABLE_W, (height - 110 * d) / TABLE_H)
        originX = (width - TABLE_W * scale) / 2
        originY = 62 * d

        p.style = Paint.Style.FILL
        p.color = Color.WHITE; p.textSize = 16 * d
        c.drawText("8 BALL AIM", 16 * d, 26 * d, p)
        p.textSize = 12 * d
        c.drawText(status, 16 * d, 44 * d, p)
        val rim = 16 * d
        p.color = Color.rgb(92, 49, 27)
        c.drawRoundRect(originX - rim, originY - rim, sx(TABLE_W) + rim, sy(TABLE_H) + rim, rim, rim, p)
        p.color = Color.rgb(20, 112, 76)
        c.drawRect(originX, originY, sx(TABLE_W), sy(TABLE_H), p)
        p.color = Color.BLACK
        table.pockets().forEach { c.drawCircle(sx(it.x), sy(it.y), it.capture * scale, p) }

        val colors = intArrayOf(Color.YELLOW, Color.BLUE, Color.RED, Color.rgb(110, 40, 140),
            Color.rgb(240, 130, 20), Color.rgb(20, 150, 60), Color.rgb(130, 30, 40))
        for (b in table.balls) {
            if (b.potted) continue
            p.color = when (b.id) { 0 -> Color.WHITE; 8 -> Color.BLACK; else -> colors[(b.id - 1) % 8] }
            c.drawCircle(sx(b.x), sy(b.y), BALL_R * scale, p)
            if (b.id > 8) {
                p.color = Color.WHITE
                c.drawCircle(sx(b.x), sy(b.y), BALL_R * scale * 0.6f, p)
            }
            if (b.id != 0) {
                p.color = if (b.id > 8) Color.BLACK else Color.WHITE
                p.textSize = BALL_R * scale; p.textAlign = Paint.Align.CENTER
                c.drawText("${b.id}", sx(b.x), sy(b.y) + BALL_R * scale * 0.35f, p)
                p.textAlign = Paint.Align.LEFT
            }
        }
        if (guide && shot == null) drawGuide(c)
    }

    /** Garis ke titik kontak pertama (bola atau bantalan), plus arah pantulan. */
    private fun drawGuide(c: Canvas) {
        val cue = table.cue
        val len = hypot(aimX - cue.x, aimY - cue.y)
        if (len < 1f) return
        val ux = (aimX - cue.x) / len
        val uy = (aimY - cue.y) / len
        var t = Float.MAX_VALUE
        if (ux > 0) t = min(t, (TABLE_W - BALL_R - cue.x) / ux) else if (ux < 0) t = min(t, (BALL_R - cue.x) / ux)
        if (uy > 0) t = min(t, (TABLE_H - BALL_R - cue.y) / uy) else if (uy < 0) t = min(t, (BALL_R - cue.y) / uy)
        var hit: Ball? = null
        for (b in table.balls.drop(1)) {
            if (b.potted) continue
            val along = (b.x - cue.x) * ux + (b.y - cue.y) * uy
            val off = abs((b.x - cue.x) * uy - (b.y - cue.y) * ux)
            if (along <= 0f || off >= 2 * BALL_R) continue
            val at = along - sqrt(4 * BALL_R * BALL_R - off * off)
            if (at < t) { t = at; hit = b }
        }
        val gx = cue.x + ux * t
        val gy = cue.y + uy * t
        p.strokeWidth = 2 * d; p.style = Paint.Style.STROKE
        p.color = Color.YELLOW
        c.drawLine(sx(cue.x), sy(cue.y), sx(gx), sy(gy), p)
        c.drawCircle(sx(gx), sy(gy), BALL_R * scale, p)
        p.color = Color.MAGENTA
        val b = hit
        if (b != null) {
            val nx = (b.x - gx) / (2 * BALL_R)
            val ny = (b.y - gy) / (2 * BALL_R)
            c.drawLine(sx(b.x), sy(b.y), sx(b.x + nx * 250f), sy(b.y + ny * 250f), p)
        } else {
            val side = gx <= BALL_R + 1f || gx >= TABLE_W - BALL_R - 1f
            val vx = if (side) -ux else ux
            val vy = if (side) uy else -uy
            c.drawLine(sx(gx), sy(gy), sx(gx + vx * 200f), sy(gy + vy * 200f), p)
        }
        p.style = Paint.Style.FILL
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!idle || autoPlay) return true
        val x = (e.x - originX) / scale
        val y = (e.y - originY) / scale
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                draggingCue = hypot(x - table.cue.x, y - table.cue.y) * scale < 34 * d
                if (!draggingCue) { aimX = x; aimY = y }
            }
            MotionEvent.ACTION_MOVE ->
                if (draggingCue) {
                    val nx = x.coerceIn(BALL_R, TABLE_W - BALL_R)
                    val ny = y.coerceIn(BALL_R, TABLE_H - BALL_R)
                    if (table.balls.drop(1).none { !it.potted && hypot(it.x - nx, it.y - ny) < 2 * BALL_R }) {
                        table.cue.x = nx; table.cue.y = ny
                    }
                } else { aimX = x; aimY = y }
            MotionEvent.ACTION_UP -> draggingCue = false
        }
        invalidate()
        return true
    }
}
