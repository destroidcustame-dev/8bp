package com.example.eightballaim

import kotlin.math.*

const val TABLE_W = 2000f
const val TABLE_H = 1000f
const val BALL_R = 22f
const val MAX_SPEED = 5000f
private const val DT = 1f / 480f
private const val FRICTION = 900f

class Ball(val id: Int, var x: Float, var y: Float) {
    var vx = 0f
    var vy = 0f
    var potted = false
    fun copy() = Ball(id, x, y).also { it.vx = vx; it.vy = vy; it.potted = potted }
}

class Pocket(val x: Float, val y: Float, val capture: Float)

class ShotResult {
    var firstHit = -1
    val potted = mutableListOf<Int>()
}

data class Shot(val angle: Float, val speed: Float)

/** Meja milik aplikasi ini: fisika deterministik, jadi hasil simulasi AI sama dengan hasil tembakan. */
class Table(val balls: MutableList<Ball>, var pocketScale: Float = 1f) {
    val cue get() = balls[0]

    fun pockets() = listOf(
        Pocket(0f, 0f, 48f), Pocket(TABLE_W / 2, 0f, 42f), Pocket(TABLE_W, 0f, 48f),
        Pocket(0f, TABLE_H, 48f), Pocket(TABLE_W / 2, TABLE_H, 42f), Pocket(TABLE_W, TABLE_H, 48f)
    ).map { Pocket(it.x, it.y, it.capture * pocketScale) }

    fun copy() = Table(balls.map { it.copy() }.toMutableList(), pocketScale)
    fun moving() = balls.any { !it.potted && (it.vx != 0f || it.vy != 0f) }

    fun strike(s: Shot) {
        cue.vx = cos(s.angle) * s.speed
        cue.vy = sin(s.angle) * s.speed
    }

    fun step(out: ShotResult, pockets: List<Pocket>) {
        for (b in balls) {
            if (b.potted || (b.vx == 0f && b.vy == 0f)) continue
            b.x += b.vx * DT
            b.y += b.vy * DT
            val v = hypot(b.vx, b.vy)
            val k = if (v <= FRICTION * DT) 0f else (v - FRICTION * DT) / v
            b.vx *= k
            b.vy *= k
            if (pockets.any { hypot(b.x - it.x, b.y - it.y) < it.capture }) {
                b.potted = true; b.vx = 0f; b.vy = 0f
                out.potted.add(b.id)
                continue
            }
            if (b.x < BALL_R) { b.x = BALL_R; b.vx = abs(b.vx) * 0.8f }
            if (b.x > TABLE_W - BALL_R) { b.x = TABLE_W - BALL_R; b.vx = -abs(b.vx) * 0.8f }
            if (b.y < BALL_R) { b.y = BALL_R; b.vy = abs(b.vy) * 0.8f }
            if (b.y > TABLE_H - BALL_R) { b.y = TABLE_H - BALL_R; b.vy = -abs(b.vy) * 0.8f }
        }
        for (i in balls.indices) {
            val a = balls[i]
            if (a.potted) continue
            for (j in i + 1 until balls.size) {
                val b = balls[j]
                if (b.potted) continue
                val dx = b.x - a.x
                val dy = b.y - a.y
                val d2 = dx * dx + dy * dy
                if (d2 >= 4 * BALL_R * BALL_R || d2 == 0f) continue
                val d = sqrt(d2)
                val nx = dx / d
                val ny = dy / d
                val push = (2 * BALL_R - d) / 2
                a.x -= nx * push; a.y -= ny * push
                b.x += nx * push; b.y += ny * push
                val rel = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny
                if (rel <= 0f) continue
                val imp = rel * 0.98f
                a.vx -= imp * nx; a.vy -= imp * ny
                b.vx += imp * nx; b.vy += imp * ny
                if (i == 0 && out.firstHit < 0) out.firstHit = b.id
            }
        }
    }

    fun run(s: Shot): ShotResult {
        val out = ShotResult()
        val p = pockets()
        strike(s)
        var n = 0
        while (moving() && n++ < 480 * 12) step(out, p)
        return out
    }

    /** Bola yang sah disasar: 8 baru boleh setelah yang lain habis. */
    fun targets(): List<Ball> {
        val rest = balls.filter { it.id != 0 && it.id != 8 && !it.potted }
        return rest.ifEmpty { balls.filter { it.id == 8 && !it.potted } }
    }

    fun respawnCue() {
        cue.potted = false
        cue.vx = 0f; cue.vy = 0f
        cue.y = TABLE_H / 2
        cue.x = TABLE_W * 0.25f
        while (balls.drop(1).any { !it.potted && hypot(it.x - cue.x, it.y - cue.y) < 2 * BALL_R }) {
            cue.x += BALL_R
            if (cue.x > TABLE_W - BALL_R) { cue.x = BALL_R; cue.y = (cue.y + 2 * BALL_R) % (TABLE_H - BALL_R) + BALL_R }
        }
    }

    companion object {
        fun rack(): Table {
            val balls = mutableListOf(Ball(0, TABLE_W * 0.25f, TABLE_H / 2))
            val order = intArrayOf(1, 9, 2, 10, 8, 3, 11, 4, 12, 5, 13, 6, 14, 7, 15)
            var k = 0
            for (col in 0 until 5) for (row in 0..col) {
                balls.add(Ball(order[k++], TABLE_W * 0.70f + col * BALL_R * 1.75f,
                    TABLE_H / 2 + (row - col / 2f) * BALL_R * 2.02f))
            }
            return Table(balls)
        }
    }
}

object AutoPlay {
    /** Kandidat "ghost ball" tiap bola x pocket, lalu tiap kandidat disimulasikan penuh. */
    fun best(table: Table): Shot {
        val cue = table.cue
        val angles = mutableListOf<Float>()
        for (t in table.targets()) for (p in table.pockets()) {
            val tx = p.x - t.x
            val ty = p.y - t.y
            val td = hypot(tx, ty)
            val gx = t.x - tx / td * 2 * BALL_R
            val gy = t.y - ty / td * 2 * BALL_R
            val cx = gx - cue.x
            val cy = gy - cue.y
            if (cx * tx + cy * ty <= 0f) continue // potongan lebih dari 90 derajat
            val a = atan2(cy, cx)
            for (off in floatArrayOf(0f, -0.006f, 0.006f)) angles.add(a + off)
        }
        var best = Shot(0f, MAX_SPEED)
        var bestScore = -Float.MAX_VALUE
        fun tryShot(s: Shot) {
            val score = score(table, s)
            if (score > bestScore) { bestScore = score; best = s }
        }
        for (a in angles) for (v in floatArrayOf(1600f, 2800f, 4200f)) tryShot(Shot(a, v))
        // Tidak ada bola masuk: sapu semua arah.
        if (bestScore < 100f) for (i in 0 until 180) {
            val a = (i * 2 * PI / 180).toFloat()
            tryShot(Shot(a, 2200f)); tryShot(Shot(a, MAX_SPEED))
        }
        return best
    }

    fun score(table: Table, s: Shot): Float {
        val sim = table.copy()
        val legal = sim.targets().map { it.id }.toSet()
        val r = sim.run(s)
        var score = 0f
        if (0 in r.potted) score -= 1000f
        if (r.firstHit !in legal) score -= 500f
        if (8 in r.potted && 8 !in legal) score -= 5000f
        score += r.potted.count { it in legal } * 200f
        score += r.potted.count { it != 0 && it != 8 && it !in legal } * 100f
        val near = sim.targets().minOfOrNull { hypot(it.x - sim.cue.x, it.y - sim.cue.y) } ?: 0f
        return score - near / 100f
    }
}
