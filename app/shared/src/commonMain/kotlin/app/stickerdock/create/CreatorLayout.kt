package app.stickerdock.create

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import app.stickerdock.ui.ScreenWidth

// How the create screens of both phones use the room they have: upright the picture is above its controls, sideways it
// stands beside them. CreatorScreensTest opens them at phone and tablet sizes.

/** Picture and controls side by side: wider would leave them far apart on a large tablet. */
private val SideBySideWidth = 1000.dp

/** True when the picture stands beside its controls: a phone or tablet held sideways. */
@Composable
private fun isSideBySide(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return size.width > size.height && with(LocalDensity.current) { size.width.toDp() } >= 560.dp
}

/** The square picture area: the room it is given, but never so tall that the controls are pushed off the screen. */
@Composable
fun Modifier.previewSquare(): Modifier {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val side = (if (isSideBySide()) height - 120.dp else height / 2).coerceAtLeast(160.dp)
    return sizeIn(maxWidth = side, maxHeight = side).aspectRatio(1f).clip(RoundedCornerShape(20.dp))
}

/** A create screen under its [topBar]. Everything scrolls together; sideways only the controls do. */
@Composable
fun CreatorLayout(topBar: @Composable () -> Unit, picture: @Composable () -> Unit, controls: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (isSideBySide()) Column(Modifier.widthIn(max = SideBySideWidth)) {
            topBar()
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.weight(1f).padding(bottom = 16.dp), contentAlignment = Alignment.TopCenter) { picture() }
                Column(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = controls)
            }
        } else Column(Modifier.widthIn(max = ScreenWidth)) {
            topBar()
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { picture() }
                controls()
            }
        }
    }
}

/**
 * The touch-up editor. The picture never scrolls, because a scroll would fight the brush; the [tools] do when they need
 * to, and the [buttons] stay in sight.
 */
@Composable
fun TouchUpLayout(words: @Composable ColumnScope.() -> Unit, picture: @Composable () -> Unit,
                  tools: @Composable ColumnScope.() -> Unit, buttons: @Composable () -> Unit) {
    val gap = Arrangement.spacedBy(12.dp)
    val tight = Arrangement.spacedBy(8.dp)
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        if (isSideBySide()) Row(Modifier.widthIn(max = SideBySideWidth).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) { picture() }
            Column(Modifier.weight(1.1f).fillMaxHeight(), verticalArrangement = gap) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = tight) { words(); tools() }
                buttons()
            }
        } else Column(Modifier.widthIn(max = ScreenWidth).fillMaxHeight(), verticalArrangement = gap) {
            words()
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { picture() }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = tight, content = tools)
            buttons()
        }
    }
}
