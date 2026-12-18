package weather.sky

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first

// Network and decoding work continue during a drag. Only publishing optional
// panels waits for the current gesture (including its fling) to finish.
internal suspend fun awaitForecastIdle(scrolling: () -> Boolean) {
    if (scrolling()) snapshotFlow(scrolling).first { !it }
}

// A standalone APK can run interpreted until ART compiles it. Initialize the
// scroll mutex and delta path once off the UI thread after the first layout.
// Never mutate a displayed ScrollState or dispatch synthetic input to the view.
private val scrollPrepared = AtomicBoolean()

internal suspend fun prepareScroll() {
    withContext(Dispatchers.Default) {
        if (scrollPrepared.compareAndSet(false, true)) {
            ScrollState(0).scroll { scrollBy(1f) }
        }
    }
}

private class Viewport(val scroll: ScrollState) {
    // Content and cards move together. Record relative offsets on placement,
    // without walking to the root for every card on every scroll tick.
    var content: LayoutCoordinates? = null
}

private val LocalViewport = compositionLocalOf<Viewport?> { null }

@Composable
internal fun CardStack(
    scroll: ScrollState,
    modifier: Modifier,
    padding: PaddingValues,
    content: @Composable () -> Unit,
) {
    val viewport = remember(scroll) { Viewport(scroll) }
    CompositionLocalProvider(LocalViewport provides viewport) {
        Box(modifier) {
            Column(
                Modifier.fillMaxWidth()
                    .verticalScroll(scroll)
                    .onPlaced { viewport.content = it }
                    .padding(padding)
            ) {
                content()
            }
        }
    }
}

// Keep the original layout height and scroll range. The next card pushes the last
// line away, so reversing a drag always restores the same pixels at the same offset.
internal data class CardFold(val cut: Float, val opacity: Float, val progress: Float)

internal fun CardFold.showsTitle() = progress > 0f && opacity > 0f

private val expanded = CardFold(0f, 1f, 0f)

internal fun cardFold(top: Float, height: Float, title: Float): CardFold {
    if (top >= 0f && height > 0f) return expanded
    val hidden = (-top).coerceAtLeast(0f)
    val row = title.coerceIn(1f, height.coerceAtLeast(1f))
    val cut = min(hidden, height.coerceAtLeast(0f))
    return CardFold(
        cut,
        ((height - hidden) / row).coerceIn(0f, 1f),
        (hidden / (row * .45f)).coerceIn(0f, 1f),
    )
}

internal fun cardRadius(radius: Float, height: Float, cut: Float) =
    min(radius, (height - cut).coerceAtLeast(0f) / 2f)

private data class FoldShape(val cut: Float) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val radius = cardRadius(with(density) { 16.dp.toPx() }, size.height, cut)
        return Outline.Rounded(
            RoundRect(Rect(0f, cut, size.width, size.height), CornerRadius(radius))
        )
    }
}

// Resolve geometry only when layout changes. Past the top, the same card stays
// fully hidden for every subsequent scroll offset until the user reverses.
internal class CardGeometry(val origin: Float, val height: Float) {
    private val hidden = CardFold(height, 0f, 1f)

    fun fold(scrollTop: Float, row: Float): CardFold {
        val top = origin - scrollTop
        if (top >= 0f) return expanded
        if (top <= -height) return hidden
        return cardFold(top, height, row)
    }
}

private val fullCard = FoldShape(0f)

@Composable
internal fun FoldingSurface(
    horizontal: Dp,
    vertical: Dp,
    pinHeader: Boolean,
    heading: String?,
    controls: (@Composable () -> Unit)?,
    splash: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val viewport = LocalViewport.current
    val tint = LocalPanelColor.current
    val row =
        with(LocalDensity.current) {
            if (controls != null) 45.dp.toPx()
            else max(34.dp.toPx(), 16.sp.toPx() + vertical.toPx() * 2)
        }
    var geometry by remember(viewport) { mutableStateOf<CardGeometry?>(null) }
    val fold =
        remember(viewport, row) {
            derivedStateOf(structuralEqualityPolicy()) {
                if (viewport == null) expanded
                else geometry?.fold(viewport.scroll.value.toFloat(), row) ?: expanded
            }
        }
    val water = if (splash == null) null else remember(splash) { mutableStateOf<RenderEffect?>(null) }
    Box(Modifier.padding(bottom = 9.dp)) {
        Box(
            Modifier.fillMaxWidth()
                .onPlaced {
                    val contentCoordinates = viewport?.content
                    if (contentCoordinates != null && contentCoordinates.isAttached) {
                        val origin = contentCoordinates.localPositionOf(it, Offset.Zero).y
                        val height = it.size.height.toFloat()
                        val previous = geometry
                        if (
                            previous == null ||
                                previous.origin != origin ||
                                previous.height != height
                        )
                            geometry = CardGeometry(origin, height)
                    }
                }
                .graphicsLayer {
                    val state = fold.value
                    // Avoid allocating an offscreen texture the size of the entire
                    // forecast when only the final title row is fading out.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    renderEffect = if (state.progress < 1f) water?.value else null
                    alpha = state.opacity
                    clip = true
                    shape =
                        if (state.cut > 0f && state.opacity > 0f) FoldShape(state.cut) else fullCard
                }
                .background(tint)
        ) {
            // The daily forecast only clips its outer layer. It has no pinned title.
            val pinnedContent =
                if (!pinHeader) Modifier
                else
                    Modifier.drawWithContent {
                            val state = fold.value
                            if (state.cut <= 0f) {
                                drawContent()
                            } else {
                                val edge = state.cut + row
                                if (heading == null) {
                                    // Keep the original icon, typography and label for titled
                                    // cards.
                                    clipRect(top = state.cut, bottom = edge) {
                                        translate(top = state.cut) {
                                            this@drawWithContent.drawContent()
                                        }
                                    }
                                }
                                val bodyTop =
                                    if (heading == null) edge else state.cut + row * state.progress
                                if (bodyTop < size.height) {
                                    clipRect(top = bodyTop) { this@drawWithContent.drawContent() }
                                }
                            }
                        }
                        // Reuse one recorded layer for the pinned title and scrolling body.
                        .graphicsLayer()
            Column(
                Modifier.fillMaxWidth()
                    .then(pinnedContent)
                    .padding(horizontal = horizontal, vertical = vertical),
                content = content,
            )
            if (heading != null) {
                // Keep hidden controls out of placement. While pinned, move the layer
                // without placing the title and its controls again on every scroll tick.
                val visible =
                    remember(fold) {
                        derivedStateOf(structuralEqualityPolicy()) { fold.value.showsTitle() }
                    }
                Row(
                    Modifier.layout { measurable, constraints ->
                            val title = measurable.measure(constraints)
                            layout(title.width, title.height) {
                                if (visible.value) {
                                    title.placeRelativeWithLayer(0, 0) {
                                        val state = fold.value
                                        compositingStrategy = CompositingStrategy.ModulateAlpha
                                        translationY = state.cut.roundToInt().toFloat()
                                        alpha = state.progress
                                    }
                                }
                            }
                        }
                        .height(with(LocalDensity.current) { row.toDp() })
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        heading,
                        Modifier.weight(1f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        color = Color.White.copy(.65f),
                    )
                    controls?.invoke()
                }
            }
        }
        if (splash != null && water != null)
            CardSplash(splash, Modifier.matchParentSize(), fold, water)
    }
}
