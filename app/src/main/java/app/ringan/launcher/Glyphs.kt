package app.ringan.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

object G {
    const val AIRPLANE = 1
    const val HOTSPOT = 2
    const val WIFI = 3
    const val CELL = 4
    const val BT = 5
    const val LINK = 6
    const val TOWER = 7
    const val ROT = 8
    const val MIRROR = 9
    const val MOON = 10
    const val SUN = 11
    const val SPK = 12
    const val MUTE = 13
    const val TORCH = 14
    const val QR = 15
    const val BATT = 16
    const val REC = 17
    const val CONTRAST = 18
    const val SHAZAM = 19
    const val SOUND = 20
    const val CALC = 21
    const val PREV = 22
    const val PLAY = 23
    const val NEXT = 24
    const val AIRPLAY = 25
    const val HEART = 26
    const val MUSIC = 27
    const val PAUSE = 28
    const val UPDOWN = 29
}

// Ikon garis/isi ala SF Symbols, digambar dengan Canvas (tanpa file gambar = hemat RAM)
class GlyphView(ctx: Context, kind: Int) : View(ctx) {
    var kind = kind
        set(v) {
            field = v
            invalidate()
        }
    var tint = Color.WHITE
        set(v) {
            field = v
            invalidate()
        }
    var level = 0.5f
        set(v) {
            field = v
            invalidate()
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val path2 = Path()
    private val rf = RectF()

    private fun st(w: Float) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = w
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
    }

    private fun fl() {
        p.style = Paint.Style.FILL
    }

    private fun poly(s: Float, vararg pts: Float) {
        path.reset()
        path.moveTo(pts[0] * s, pts[1] * s)
        var i = 2
        while (i < pts.size) {
            path.lineTo(pts[i] * s, pts[i + 1] * s)
            i += 2
        }
        path.close()
    }

    private fun arc(c: Canvas, s: Float, cx: Float, cy: Float, r: Float, a: Float, sw: Float) {
        rf.set((cx - r) * s, (cy - r) * s, (cx + r) * s, (cy + r) * s)
        c.drawArc(rf, a, sw, false, p)
    }

    override fun onDraw(c: Canvas) {
        val s = min(width, height).toFloat()
        if (s <= 0f) return
        c.save()
        c.translate((width - s) / 2f, (height - s) / 2f)
        p.color = tint
        p.textAlign = Paint.Align.LEFT
        val sw = s * 0.075f
        when (kind) {
            G.AIRPLANE -> {
                fl()
                poly(
                    s, .50f, .08f, .58f, .34f, .92f, .56f, .92f, .66f, .58f, .56f, .55f, .80f, .68f, .90f,
                    .68f, .95f, .50f, .90f, .32f, .95f, .32f, .90f, .45f, .80f, .42f, .56f, .08f, .66f, .08f, .56f, .42f, .34f
                )
                c.save()
                c.rotate(45f, s / 2, s / 2)
                c.scale(.8f, .8f, s / 2, s / 2)
                c.drawPath(path, p)
                c.restore()
            }
            G.HOTSPOT -> {
                st(sw * 1.3f)
                arc(c, s, .5f, .5f, .26f, 130f, 280f)
                arc(c, s, .5f, .5f, .4f, 130f, 280f)
                fl()
                c.drawCircle(.5f * s, .5f * s, .09f * s, p)
            }
            G.WIFI -> {
                st(sw * 1.25f)
                arc(c, s, .5f, .8f, .2f, 225f, 90f)
                arc(c, s, .5f, .8f, .4f, 225f, 90f)
                arc(c, s, .5f, .8f, .6f, 225f, 90f)
                fl()
                c.drawCircle(.5f * s, .8f * s, .06f * s, p)
            }
            G.CELL -> {
                fl()
                for (i in 0..3) {
                    val h = (.25f + .18f * i) * s
                    val l = (.1f + .22f * i) * s
                    rf.set(l, .85f * s - h, l + .15f * s, .85f * s)
                    c.drawRoundRect(rf, .04f * s, .04f * s, p)
                }
            }
            G.BT -> {
                st(sw * 1.3f)
                path.reset()
                path.moveTo(.3f * s, .3f * s)
                path.lineTo(.7f * s, .7f * s)
                path.lineTo(.5f * s, .88f * s)
                path.lineTo(.5f * s, .12f * s)
                path.lineTo(.7f * s, .3f * s)
                path.lineTo(.3f * s, .7f * s)
                c.drawPath(path, p)
            }
            G.LINK -> {
                st(sw * 1.3f)
                c.save()
                c.rotate(-45f, s / 2, s / 2)
                rf.set(.1f * s, .36f * s, .58f * s, .64f * s)
                c.drawRoundRect(rf, .14f * s, .14f * s, p)
                rf.set(.42f * s, .36f * s, .9f * s, .64f * s)
                c.drawRoundRect(rf, .14f * s, .14f * s, p)
                c.restore()
            }
            G.TOWER -> {
                st(sw * 1.2f)
                arc(c, s, .5f, .4f, .18f, 145f, 70f)
                arc(c, s, .5f, .4f, .18f, -35f, 70f)
                arc(c, s, .5f, .4f, .32f, 145f, 70f)
                arc(c, s, .5f, .4f, .32f, -35f, 70f)
                c.drawLine(.5f * s, .45f * s, .38f * s, .9f * s, p)
                c.drawLine(.5f * s, .45f * s, .62f * s, .9f * s, p)
                fl()
                c.drawCircle(.5f * s, .4f * s, .06f * s, p)
            }
            G.ROT -> {
                st(sw * 1.2f)
                arc(c, s, .5f, .5f, .36f, 25f, 300f)
                c.drawLine(.84f * s, .62f * s, .92f * s, .48f * s, p)
                c.drawLine(.84f * s, .62f * s, .7f * s, .72f * s, p)
                fl()
                rf.set(.4f * s, .48f * s, .6f * s, .66f * s)
                c.drawRoundRect(rf, .03f * s, .03f * s, p)
                st(sw)
                arc(c, s, .5f, .45f, .07f, 180f, 180f)
            }
            G.MIRROR -> {
                st(sw * 1.2f)
                rf.set(.12f * s, .12f * s, .68f * s, .58f * s)
                c.drawRoundRect(rf, .08f * s, .08f * s, p)
                rf.set(.32f * s, .4f * s, .88f * s, .86f * s)
                c.drawRoundRect(rf, .08f * s, .08f * s, p)
            }
            G.MOON -> {
                fl()
                path.reset()
                path.addCircle(.5f * s, .5f * s, .36f * s, Path.Direction.CW)
                path2.reset()
                path2.addCircle(.68f * s, .38f * s, .3f * s, Path.Direction.CW)
                path.op(path2, Path.Op.DIFFERENCE)
                c.drawPath(path, p)
            }
            G.SUN -> {
                fl()
                c.drawCircle(.5f * s, .5f * s, .15f * s, p)
                st(sw)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val sn = sin(a).toFloat()
                    val cs = cos(a).toFloat()
                    c.drawLine((.5f + sn * .27f) * s, (.5f - cs * .27f) * s, (.5f + sn * .39f) * s, (.5f - cs * .39f) * s, p)
                }
            }
            G.SPK, G.MUTE -> {
                fl()
                poly(s, .12f, .4f, .28f, .4f, .46f, .22f, .46f, .78f, .28f, .6f, .12f, .6f)
                c.drawPath(path, p)
                st(sw)
                if (kind == G.MUTE) {
                    c.drawLine(.2f * s, .16f * s, .84f * s, .84f * s, p)
                } else {
                    arc(c, s, .46f, .5f, .2f, -45f, 90f)
                    if (level > .5f) arc(c, s, .46f, .5f, .34f, -45f, 90f)
                }
            }
            G.TORCH -> {
                fl()
                poly(s, .34f, .08f, .66f, .08f, .6f, .3f, .4f, .3f)
                c.drawPath(path, p)
                rf.set(.4f * s, .3f * s, .6f * s, .92f * s)
                c.drawRoundRect(rf, .06f * s, .06f * s, p)
            }
            G.QR -> {
                st(sw * 1.2f)
                path.reset()
                path.moveTo(.12f * s, .3f * s); path.lineTo(.12f * s, .12f * s); path.lineTo(.3f * s, .12f * s)
                path.moveTo(.7f * s, .12f * s); path.lineTo(.88f * s, .12f * s); path.lineTo(.88f * s, .3f * s)
                path.moveTo(.12f * s, .7f * s); path.lineTo(.12f * s, .88f * s); path.lineTo(.3f * s, .88f * s)
                path.moveTo(.7f * s, .88f * s); path.lineTo(.88f * s, .88f * s); path.lineTo(.88f * s, .7f * s)
                c.drawPath(path, p)
                fl()
                rf.set(.32f * s, .32f * s, .46f * s, .46f * s); c.drawRect(rf, p)
                rf.set(.54f * s, .32f * s, .68f * s, .46f * s); c.drawRect(rf, p)
                rf.set(.32f * s, .54f * s, .46f * s, .68f * s); c.drawRect(rf, p)
                rf.set(.58f * s, .58f * s, .68f * s, .68f * s); c.drawRect(rf, p)
            }
            G.BATT -> {
                st(sw)
                rf.set(.06f * s, .3f * s, .84f * s, .7f * s)
                c.drawRoundRect(rf, .1f * s, .1f * s, p)
                fl()
                rf.set(.87f * s, .43f * s, .93f * s, .57f * s)
                c.drawRoundRect(rf, .02f * s, .02f * s, p)
                rf.set(.12f * s, .36f * s, (.12f + max(.05f, .66f * level)) * s, .64f * s)
                c.drawRoundRect(rf, .05f * s, .05f * s, p)
            }
            G.REC -> {
                st(sw * 1.4f)
                c.drawCircle(.5f * s, .5f * s, .38f * s, p)
                fl()
                c.drawCircle(.5f * s, .5f * s, .2f * s, p)
            }
            G.CONTRAST -> {
                st(sw * 1.2f)
                c.drawCircle(.5f * s, .5f * s, .38f * s, p)
                fl()
                rf.set(.12f * s, .12f * s, .88f * s, .88f * s)
                c.drawArc(rf, -90f, 180f, true, p)
            }
            G.SHAZAM -> {
                fl()
                p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
                p.textSize = s * .95f
                p.textAlign = Paint.Align.CENTER
                c.drawText("S", .5f * s, .8f * s, p)
                p.typeface = null
            }
            G.SOUND -> {
                st(sw * 1.2f)
                val hs = floatArrayOf(.1f, .3f, .2f, .34f, .14f)
                for (i in hs.indices) {
                    val x = (.1f + .13f * i) * s
                    c.drawLine(x, (.45f - hs[i]) * s, x, (.45f + hs[i]) * s, p)
                }
                c.drawCircle(.68f * s, .62f * s, .15f * s, p)
                c.drawLine(.79f * s, .73f * s, .9f * s, .84f * s, p)
            }
            G.CALC -> {
                fl()
                path.reset()
                rf.set(.2f * s, .08f * s, .8f * s, .92f * s)
                path.addRoundRect(rf, .1f * s, .1f * s, Path.Direction.CW)
                path2.reset()
                rf.set(.28f * s, .16f * s, .72f * s, .34f * s)
                path2.addRect(rf, Path.Direction.CW)
                path.op(path2, Path.Op.DIFFERENCE)
                for (ix in 0..2) {
                    for (iy in 0..2) {
                        path2.reset()
                        path2.addCircle((.34f + .16f * ix) * s, (.46f + .16f * iy) * s, .045f * s, Path.Direction.CW)
                        path.op(path2, Path.Op.DIFFERENCE)
                    }
                }
                c.drawPath(path, p)
            }
            G.PREV -> {
                fl()
                poly(s, .86f, .25f, .86f, .75f, .5f, .5f)
                c.drawPath(path, p)
                poly(s, .5f, .25f, .5f, .75f, .14f, .5f)
                c.drawPath(path, p)
            }
            G.NEXT -> {
                fl()
                poly(s, .14f, .25f, .14f, .75f, .5f, .5f)
                c.drawPath(path, p)
                poly(s, .5f, .25f, .5f, .75f, .86f, .5f)
                c.drawPath(path, p)
            }
            G.PLAY -> {
                fl()
                poly(s, .28f, .16f, .28f, .84f, .86f, .5f)
                c.drawPath(path, p)
            }
            G.PAUSE -> {
                fl()
                rf.set(.26f * s, .16f * s, .42f * s, .84f * s)
                c.drawRoundRect(rf, .04f * s, .04f * s, p)
                rf.set(.58f * s, .16f * s, .74f * s, .84f * s)
                c.drawRoundRect(rf, .04f * s, .04f * s, p)
            }
            G.AIRPLAY -> {
                st(sw * 1.1f)
                arc(c, s, .5f, .6f, .4f, 205f, 130f)
                arc(c, s, .5f, .6f, .24f, 205f, 130f)
                fl()
                poly(s, .5f, .66f, .28f, .92f, .72f, .92f)
                c.drawPath(path, p)
            }
            G.HEART -> {
                fl()
                path.reset()
                path.moveTo(.5f * s, .86f * s)
                path.cubicTo(.04f * s, .56f * s, .12f * s, .14f * s, .5f * s, .34f * s)
                path.cubicTo(.88f * s, .14f * s, .96f * s, .56f * s, .5f * s, .86f * s)
                c.drawPath(path, p)
            }
            G.MUSIC -> {
                fl()
                c.drawCircle(.36f * s, .76f * s, .13f * s, p)
                st(sw * 1.3f)
                c.drawLine(.49f * s, .76f * s, .49f * s, .2f * s, p)
                c.drawLine(.49f * s, .2f * s, .8f * s, .32f * s, p)
            }
            G.UPDOWN -> {
                st(sw * 1.2f)
                path.reset()
                path.moveTo(.3f * s, .4f * s); path.lineTo(.5f * s, .2f * s); path.lineTo(.7f * s, .4f * s)
                path.moveTo(.3f * s, .6f * s); path.lineTo(.5f * s, .8f * s); path.lineTo(.7f * s, .6f * s)
                c.drawPath(path, p)
            }
        }
        c.restore()
    }
}
