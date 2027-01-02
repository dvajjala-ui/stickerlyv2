package app.stickerdock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import app.stickerdock.host.Prefs
import kotlin.random.Random

internal object ProfileAvatars {
    private const val KEY = "profile_avatar_choice"
    private const val COUNT = 16

    fun current(prefs: Prefs): Int =
        prefs.getString(KEY)?.toIntOrNull()?.takeIf { it in 0 until COUNT }
            ?: Random.nextInt(COUNT).also { prefs.putString(KEY, it.toString()) }

    fun next(prefs: Prefs, previous: Int): Int =
        ((previous + 1) % COUNT).also { prefs.putString(KEY, it.toString()) }
}

private val avatarBackgrounds = listOf(Color(0xFFF3DB80), Color(0xFFFFAE96), Color(0xFFBDE4CA), Color(0xFFC5CDFF))
private val avatarFaces = listOf(Color(0xFFF7D7A6), Color(0xFFDF9A67), Color(0xFFBA7654), Color(0xFF925432))
private val avatarInk = Color(0xFF442826)

/** Four hand-drawn expressions in four palettes, with no photo or download needed. */
@Composable
internal fun DefaultAvatar(index: Int, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val palette = index % avatarBackgrounds.size
        val expression = index / avatarBackgrounds.size
        fun p(x: Float, y: Float) = Offset(size.width * x, size.height * y)
        fun dot(color: Color, radius: Float, x: Float, y: Float) = drawCircle(color, size.minDimension * radius, p(x, y))
        val line = size.minDimension * .035f

        drawRect(avatarBackgrounds[palette])
        dot(avatarFaces[palette], .32f, .5f, .53f)
        dot(avatarFaces[palette], .075f, .19f, .53f)
        dot(avatarFaces[palette], .075f, .81f, .53f)
        drawArc(avatarInk, 192f, 154f, useCenter = true, topLeft = p(.18f, .18f),
            size = Size(size.width * .64f, size.height * .39f))
        dot(Color(0xFFB54448), .035f, .5f, .42f)
        dot(Color(0xFFBC6260), .048f, .29f, .59f)
        dot(Color(0xFFBC6260), .048f, .71f, .59f)
        for (eye in listOf(.38f, .62f)) {
            if (expression == 1 || (expression == 2 && eye > .5f)) {
                drawLine(avatarInk, p(eye - .035f, .53f), p(eye + .035f, .53f), line, StrokeCap.Round)
            } else {
                dot(avatarInk, .032f, eye, .52f)
            }
        }
        if (expression == 3) {
            dot(avatarInk, .052f, .5f, .68f)
        } else {
            drawArc(avatarInk, 15f, 150f, useCenter = false, topLeft = p(.41f, .58f),
                size = Size(size.width * .18f, size.height * .16f), style = Stroke(line, cap = StrokeCap.Round))
        }
    }
}
