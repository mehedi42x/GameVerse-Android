package com.gameverse.app.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gameverse.app.data.model.Game
import com.gameverse.app.ui.theme.GvColors
import com.gameverse.app.ui.theme.GvShapes
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Shared GameVerse design components on the brand tokens
 * (GameVerse-Brand colours in Theme.kt): radial-glow background,
 * gradient buttons with soft glow and NO press scaling, shape
 * tokens from GvShapes (chips 8 / buttons 10 / cards 16 /
 * sheets 20 / dialogs 24), and the unified rounded filled/outlined
 * vector icon set below (never emoji/glyph icons). Bundled assets
 * remain only as the unknown-icon fallback, logo/coin art, and the
 * approved HUD PNGs in assets/hud (untouched by this file).
 */

/** Radial-glow navy background, same stops as the Capacitor body. */
@Composable
fun GvBackground(content: @Composable () -> Unit) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(GvColors.Bg)
                .background(
                    Brush.radialGradient(
                        colors = listOf(GvColors.Glow, Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(900f, -120f),
                        radius = 900f,
                    ),
                )
                .background(
                    Brush.radialGradient(
                        colors = listOf(GvColors.Glow, Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(-120f, 700f),
                        radius = 760f,
                    ),
                ),
    ) {
        content()
    }
}

/** Decodes a bundled asset (logo.webp, icons/home.png, ...) once. */
@android.annotation.SuppressLint("ProduceStateDoesNotAssignValue")
@Composable
fun rememberAssetBitmap(path: String): ImageBitmap? {
    // value assigned below; lint detector misses it after withContext
    val context = LocalContext.current
    return produceState<ImageBitmap?>(initialValue = null, path) {
        val decoded =
            withContext(Dispatchers.IO) {
                runCatching {
                    context.assets.open(path).use { input ->
                        BitmapFactory.decodeStream(input)?.asImageBitmap()
                    }
                }.getOrNull()
            }
        value = decoded
    }.value
}

@Composable
fun AssetImage(
    path: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val bitmap = rememberAssetBitmap(path)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else {
        Spacer(modifier = modifier)
    }
}

/**
 * Unified rounded vector icon set for app UI (owner spec): every app
 * icon is a 24x24 [ImageVector] drawn from one geometry in two
 * variants — [GvIconStyle.Filled] (solid silhouette, selected state)
 * and [GvIconStyle.Outlined] (1.8dp round-cap stroke, unselected
 * state) — so bottom nav, menu rows and top bars share one language.
 *
 * [GvIcon] keeps its original name-based API: known names render the
 * vector, unknown names fall back to the bundled asset
 * `brand/icons/<name>.png` exactly as before. A `-filled` /
 * `-outlined` name suffix forces that variant.
 *
 * HUD pose/mic/speaker/settings/chat PNGs are NOT part of this set
 * and are never vectorized or replaced here: gameplay HUD art stays
 * in assets/hud, untouched. ("settings"/"chat" below are the app-UI
 * glyphs only; the HUD buttons keep their approved PNGs.)
 */
enum class GvIconStyle { Filled, Outlined }

/** Icon sizing tokens: 24dp glyph, 48dp minimum touch target. */
object GvIconSizes {
    val Icon = 24.dp
    val TouchTarget = 48.dp
    val NavIcon = 24.dp
    val MenuBox = 44.dp
}

@Composable
fun GvIcon(
    name: String,
    size: Dp = GvIconSizes.Icon,
    modifier: Modifier = Modifier,
    style: GvIconStyle = GvIconStyle.Filled,
    tint: Color = Color.Unspecified,
    contentDescription: String? = null,
) {
    val (normalized, suffixStyle) = gvNormalizeIconName(name)
    val vector = gvIconVector(normalized, suffixStyle ?: style)
    if (vector != null) {
        Icon(
            imageVector = vector,
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            tint = if (tint == Color.Unspecified) GvColors.Text else tint,
        )
    } else {
        // Unknown name: bundled-asset fallback, as before.
        AssetImage(
            path = "brand/icons/$normalized.png",
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit,
        )
    }
}

/** Vector-direct overload for callers that already hold an [ImageVector]. */
@Composable
fun GvIcon(
    vector: ImageVector,
    size: Dp = GvIconSizes.Icon,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    contentDescription: String? = null,
) {
    Icon(
        imageVector = vector,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        tint = if (tint == Color.Unspecified) GvColors.Text else tint,
    )
}

/**
 * 48dp touch-target wrapper around a 24dp glyph (or any content):
 * the visual stays small, the tap area meets the 48dp minimum.
 */
@Composable
fun GvIconTouchTarget(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentDescription: String? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .size(GvIconSizes.TouchTarget)
                .clickable(
                    enabled = enabled,
                    onClickLabel = contentDescription,
                    role = Role.Button,
                ) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Bottom-nav selected indicator: soft brand glow pill behind the
 * glyph. Glow only — never scales (owner button rule).
 */
@Composable
fun GvNavIndicator(
    selected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            modifier
                .width(56.dp)
                .height(32.dp)
                .then(
                    if (selected) {
                        Modifier.shadow(
                            12.dp,
                            GvShapes.NavIndicator,
                            ambientColor = GvColors.Purple,
                            spotColor = GvColors.Purple,
                        )
                    } else {
                        Modifier
                    },
                )
                .clip(GvShapes.NavIndicator)
                .background(
                    if (selected) {
                        Brush.horizontalGradient(
                            listOf(
                                GvColors.Purple.copy(alpha = 0.30f),
                                GvColors.Violet.copy(alpha = 0.20f),
                            ),
                        )
                    } else {
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, Color.Transparent),
                        )
                    },
                )
                .then(
                    if (selected) {
                        Modifier.border(
                            1.dp,
                            GvColors.Violet.copy(alpha = 0.45f),
                            GvShapes.NavIndicator,
                        )
                    } else {
                        Modifier
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

/**
 * Bottom-nav-ready icon: filled glyph + glow indicator when
 * [selected], outlined glyph in nav-muted when not. 24dp glyph;
 * the nav item itself should provide the 48dp+ touch target
 * (e.g. via [GvIconTouchTarget] or a full-height nav column).
 */
@Composable
fun GvBottomNavIcon(
    name: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    GvNavIndicator(selected = selected, modifier = modifier) {
        GvIcon(
            name = name,
            size = GvIconSizes.NavIcon,
            style = if (selected) GvIconStyle.Filled else GvIconStyle.Outlined,
            tint =
                when {
                    selected && GvColors.isDark -> Color.White
                    selected -> GvColors.Purple
                    else -> GvColors.NavMuted
                },
            contentDescription = contentDescription,
        )
    }
}

/** Bottom-nav label colour paired with [GvBottomNavIcon]. */
@Composable
fun gvBottomNavLabelColor(selected: Boolean): Color = if (selected) GvColors.Text else GvColors.NavMuted

/**
 * Menu/settings row icon box: 44dp rounded box, soft purple glow,
 * 24dp vector glyph. Used by [GvRow]; public for other menu rows.
 */
@Composable
fun GvMenuIconBox(
    icon: String,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    val boxShape = RoundedCornerShape(12.dp)
    Box(
        modifier =
            modifier
                .size(GvIconSizes.MenuBox)
                .shadow(
                    10.dp,
                    boxShape,
                    ambientColor = GvColors.Purple.copy(alpha = 0.55f),
                    spotColor = GvColors.Purple.copy(alpha = 0.55f),
                )
                .clip(boxShape)
                .background(
                    Brush.linearGradient(listOf(GvColors.Glow, GvColors.Card2)),
                )
                .border(1.dp, GvColors.Violet.copy(alpha = 0.35f), boxShape),
        contentAlignment = Alignment.Center,
    ) {
        GvIcon(
            name = icon,
            size = GvIconSizes.Icon,
            style = GvIconStyle.Filled,
            tint = if (tint == Color.Unspecified) GvColors.Violet else tint,
        )
    }
}

/** "home", "Home_Filled", "chevron right" -> ("home"/"chevron-right", style?). */
private fun gvNormalizeIconName(name: String): Pair<String, GvIconStyle?> {
    var normalized =
        name.trim().lowercase()
            .replace('_', '-').replace(' ', '-')
    var style: GvIconStyle? = null
    when {
        normalized.endsWith("-filled") -> {
            style = GvIconStyle.Filled
            normalized = normalized.dropLast("-filled".length)
        }
        normalized.endsWith("-outlined") -> {
            style = GvIconStyle.Outlined
            normalized = normalized.dropLast("-outlined".length)
        }
        normalized.endsWith("-outline") -> {
            style = GvIconStyle.Outlined
            normalized = normalized.dropLast("-outline".length)
        }
    }
    return normalized to style
}

private val gvIconAliases =
    mapOf(
        "games" to "controller", "gamepad" to "controller",
        "discover" to "compass", "explore" to "compass",
        "user" to "profile", "account" to "profile", "person" to "profile",
        "users" to "friends", "people" to "friends",
        "notifications" to "bell", "notification" to "bell",
        "inventory" to "bag", "logout" to "leave", "sign-out" to "leave",
        "security" to "shield", "privacy" to "lock",
        "appearance" to "moon", "dark-mode" to "moon", "light-mode" to "sun",
        "about" to "info", "support" to "help",
        "favorites" to "heart", "favourites" to "heart", "favorite" to "heart",
        "rating" to "star", "coins" to "coin", "shop" to "store",
        "message" to "chat", "messages" to "chat",
        "cog" to "settings", "gear" to "settings",
        "forward" to "chevron-right", "next" to "chevron-right",
    )

private val gvVectorCache = mutableMapOf<Pair<String, GvIconStyle>, ImageVector>()

/**
 * The vector for [name] in [style], or null when the name has no
 * vector (caller falls back to the bundled asset). HUD names
 * (mic, speaker, sit, jump, run, lie, joystick, exit) deliberately
 * have no vector here.
 */
fun gvIconVector(
    name: String,
    style: GvIconStyle
): ImageVector? {
    val (normalized, suffixStyle) = gvNormalizeIconName(name)
    val canonical = gvIconAliases[normalized] ?: normalized
    val specs = gvIconSpecs[canonical] ?: return null
    val effectiveStyle = suffixStyle ?: style
    return gvVectorCache.getOrPut(canonical to effectiveStyle) {
        gvBuildVector(canonical, effectiveStyle == GvIconStyle.Filled, specs)
    }
}

/** How one sub-path renders in the filled vs outlined variant. */
private enum class GvPathMode {
    /** Solid when filled, round stroke outline when outlined. */
    SILHOUETTE,

    /** Stroke in both; thicker (2.5dp) when filled. */
    STROKE,

    /** Solid in both (dots). */
    FILL,

    /** Detail stroke, outlined variant only (interior detail). */
    OUTLINE_STROKE,

    /** Detail fill, outlined variant only (interior dots/pupil). */
    OUTLINE_FILL,
}

private class GvPathSpec(
    val mode: GvPathMode,
    val draw: PathBuilder.() -> Unit,
)

private fun sil(draw: PathBuilder.() -> Unit) = GvPathSpec(GvPathMode.SILHOUETTE, draw)

private fun stroke(draw: PathBuilder.() -> Unit) = GvPathSpec(GvPathMode.STROKE, draw)

private fun fill(draw: PathBuilder.() -> Unit) = GvPathSpec(GvPathMode.FILL, draw)

private fun outlineStroke(draw: PathBuilder.() -> Unit) = GvPathSpec(GvPathMode.OUTLINE_STROKE, draw)

private fun circleSpec(
    cx: Float,
    cy: Float,
    r: Float,
    mode: GvPathMode,
) = GvPathSpec(mode) {
    moveTo(cx + r, cy)
    arcTo(r, r, 0f, true, true, cx - r, cy)
    arcTo(r, r, 0f, true, true, cx + r, cy)
    close()
}

private fun roundedRectSpec(
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    r: Float,
    mode: GvPathMode = GvPathMode.SILHOUETTE,
) = GvPathSpec(mode) {
    moveTo(x + r, y)
    lineTo(x + w - r, y)
    quadTo(x + w, y, x + w, y + r)
    lineTo(x + w, y + h - r)
    quadTo(x + w, y + h, x + w - r, y + h)
    lineTo(x + r, y + h)
    quadTo(x, y + h, x, y + h - r)
    lineTo(x, y + r)
    quadTo(x, y, x + r, y)
    close()
}

private fun gvBuildVector(
    name: String,
    filled: Boolean,
    specs: List<GvPathSpec>,
): ImageVector {
    val ink = SolidColor(Color.Black) // recoloured by Icon tint
    val builder =
        ImageVector.Builder(
            name = "gv-$name-${if (filled) "filled" else "outlined"}",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
    for (spec in specs) {
        when (spec.mode) {
            GvPathMode.SILHOUETTE ->
                if (filled) {
                    builder.path(
                        fill = ink,
                        stroke = ink,
                        strokeLineWidth = 1.4f,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    ) { spec.draw(this) }
                } else {
                    builder.path(
                        stroke = ink,
                        strokeLineWidth = 1.8f,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    ) { spec.draw(this) }
                }
            GvPathMode.STROKE ->
                builder.path(
                    stroke = ink,
                    strokeLineWidth = if (filled) 2.5f else 1.8f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                ) { spec.draw(this) }
            GvPathMode.FILL -> builder.path(fill = ink) { spec.draw(this) }
            GvPathMode.OUTLINE_STROKE ->
                if (!filled) {
                    builder.path(
                        stroke = ink,
                        strokeLineWidth = 1.8f,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    ) { spec.draw(this) }
                }
            GvPathMode.OUTLINE_FILL ->
                if (!filled) {
                    builder.path(fill = ink) { spec.draw(this) }
                }
        }
    }
    return builder.build()
}

/**
 * Icon geometries on a 24x24 grid, rounded joins/caps throughout.
 * One geometry per name; filled/outlined differ only in rendering
 * (see [GvPathMode]), never in shape, so nav selection does not
 * make the glyph jump.
 */
private val gvIconSpecs: Map<String, List<GvPathSpec>> =
    mapOf(
        "home" to
            listOf(
                sil {
                    moveTo(4f, 11f)
                    lineTo(12f, 4f)
                    lineTo(20f, 11f)
                    lineTo(20f, 20f)
                    lineTo(14.5f, 20f)
                    lineTo(14.5f, 14.5f)
                    lineTo(9.5f, 14.5f)
                    lineTo(9.5f, 20f)
                    lineTo(4f, 20f)
                    close()
                }
            ),
        "compass" to
            listOf(
                circleSpec(12f, 12f, 8.5f, GvPathMode.STROKE),
                sil {
                    moveTo(15.8f, 8.2f)
                    lineTo(13.4f, 13.4f)
                    lineTo(8.2f, 15.8f)
                    lineTo(10.6f, 10.6f)
                    close()
                },
            ),
        "controller" to
            listOf(
                sil {
                    moveTo(6.5f, 7.5f)
                    lineTo(17.5f, 7.5f)
                    curveTo(19.5f, 7.5f, 21f, 9.5f, 21.3f, 12.5f)
                    lineTo(21.6f, 15.5f)
                    curveTo(21.8f, 17.8f, 19.4f, 19.2f, 17.6f, 17.9f)
                    lineTo(16f, 16.8f)
                    lineTo(8f, 16.8f)
                    lineTo(6.4f, 17.9f)
                    curveTo(4.6f, 19.2f, 2.2f, 17.8f, 2.4f, 15.5f)
                    lineTo(2.7f, 12.5f)
                    curveTo(3f, 9.5f, 4.5f, 7.5f, 6.5f, 7.5f)
                    close()
                },
                outlineStroke {
                    moveTo(7.5f, 10.5f)
                    lineTo(7.5f, 14.5f)
                    moveTo(5.5f, 12.5f)
                    lineTo(9.5f, 12.5f)
                },
                circleSpec(16f, 11f, 1.1f, GvPathMode.OUTLINE_FILL),
                circleSpec(18.3f, 13.3f, 1.1f, GvPathMode.OUTLINE_FILL),
            ),
        "friends" to
            listOf(
                circleSpec(9.5f, 8.8f, 3.4f, GvPathMode.SILHOUETTE),
                sil {
                    moveTo(3.5f, 20.5f)
                    curveTo(3.5f, 16.8f, 6.2f, 14.8f, 9.5f, 14.8f)
                    curveTo(12.8f, 14.8f, 15.5f, 16.8f, 15.5f, 20.5f)
                    close()
                },
                circleSpec(16.8f, 9.8f, 2.7f, GvPathMode.SILHOUETTE),
                sil {
                    moveTo(15.5f, 20.5f)
                    curveTo(15.5f, 17.2f, 17.4f, 15.4f, 19f, 15.4f)
                    curveTo(20.2f, 15.4f, 21f, 16.8f, 21f, 20.5f)
                    close()
                },
            ),
        "profile" to
            listOf(
                circleSpec(12f, 8.2f, 3.8f, GvPathMode.SILHOUETTE),
                sil {
                    moveTo(4.5f, 20.5f)
                    curveTo(4.5f, 16.2f, 7.8f, 14.2f, 12f, 14.2f)
                    curveTo(16.2f, 14.2f, 19.5f, 16.2f, 19.5f, 20.5f)
                    close()
                },
            ),
        "settings" to
            listOf(
                stroke {
                    moveTo(12f, 3.2f)
                    lineTo(12f, 6.6f)
                    moveTo(12f, 17.4f)
                    lineTo(12f, 20.8f)
                    moveTo(3.2f, 12f)
                    lineTo(6.6f, 12f)
                    moveTo(17.4f, 12f)
                    lineTo(20.8f, 12f)
                    moveTo(5.8f, 5.8f)
                    lineTo(8.2f, 8.2f)
                    moveTo(15.8f, 15.8f)
                    lineTo(18.2f, 18.2f)
                    moveTo(18.2f, 5.8f)
                    lineTo(15.8f, 8.2f)
                    moveTo(8.2f, 15.8f)
                    lineTo(5.8f, 18.2f)
                },
                circleSpec(12f, 12f, 3.1f, GvPathMode.SILHOUETTE),
            ),
        "chat" to
            listOf(
                roundedRectSpec(3.5f, 4.5f, 17f, 12f, 4f),
                sil {
                    moveTo(8f, 15.8f)
                    lineTo(8f, 20.5f)
                    lineTo(13f, 16.3f)
                    close()
                },
                circleSpec(8.5f, 10.5f, 1.15f, GvPathMode.OUTLINE_FILL),
                circleSpec(12f, 10.5f, 1.15f, GvPathMode.OUTLINE_FILL),
                circleSpec(15.5f, 10.5f, 1.15f, GvPathMode.OUTLINE_FILL),
            ),
        "trophy" to
            listOf(
                sil {
                    moveTo(7f, 4f)
                    lineTo(17f, 4f)
                    lineTo(17f, 9f)
                    curveTo(17f, 12.5f, 14.8f, 14.5f, 12f, 14.5f)
                    curveTo(9.2f, 14.5f, 7f, 12.5f, 7f, 9f)
                    close()
                },
                stroke {
                    moveTo(7f, 5.5f)
                    lineTo(4.5f, 5.5f)
                    curveTo(4.5f, 9f, 5.8f, 10.8f, 8f, 11.2f)
                    moveTo(17f, 5.5f)
                    lineTo(19.5f, 5.5f)
                    curveTo(19.5f, 9f, 18.2f, 10.8f, 16f, 11.2f)
                },
                roundedRectSpec(10.8f, 14.2f, 2.4f, 3.8f, 1f),
                roundedRectSpec(7.5f, 18.2f, 9f, 2.3f, 1.1f),
            ),
        "bag" to
            listOf(
                sil {
                    moveTo(5.5f, 8f)
                    lineTo(18.5f, 8f)
                    lineTo(19.3f, 20.5f)
                    lineTo(4.7f, 20.5f)
                    close()
                },
                stroke {
                    moveTo(9f, 10.8f)
                    lineTo(9f, 7.5f)
                    curveTo(9f, 5f, 10.3f, 3.8f, 12f, 3.8f)
                    curveTo(13.7f, 3.8f, 15f, 5f, 15f, 7.5f)
                    lineTo(15f, 10.8f)
                },
            ),
        "back" to
            listOf(
                stroke {
                    moveTo(14.5f, 5f)
                    lineTo(7.5f, 12f)
                    lineTo(14.5f, 19f)
                }
            ),
        "chevron-left" to
            listOf(
                stroke {
                    moveTo(14.5f, 5f)
                    lineTo(7.5f, 12f)
                    lineTo(14.5f, 19f)
                }
            ),
        "chevron-right" to
            listOf(
                stroke {
                    moveTo(9.5f, 5f)
                    lineTo(16.5f, 12f)
                    lineTo(9.5f, 19f)
                }
            ),
        "chevron-down" to
            listOf(
                stroke {
                    moveTo(5f, 9.5f)
                    lineTo(12f, 16.5f)
                    lineTo(19f, 9.5f)
                }
            ),
        "chevron-up" to
            listOf(
                stroke {
                    moveTo(5f, 14.5f)
                    lineTo(12f, 7.5f)
                    lineTo(19f, 14.5f)
                }
            ),
        "arrow-left" to
            listOf(
                stroke {
                    moveTo(20f, 12f)
                    lineTo(5f, 12f)
                    moveTo(11f, 5.5f)
                    lineTo(4.5f, 12f)
                    lineTo(11f, 18.5f)
                }
            ),
        "arrow-right" to
            listOf(
                stroke {
                    moveTo(4f, 12f)
                    lineTo(19f, 12f)
                    moveTo(13f, 5.5f)
                    lineTo(19.5f, 12f)
                    lineTo(13f, 18.5f)
                }
            ),
        "leave" to
            listOf(
                stroke {
                    moveTo(14f, 4f)
                    lineTo(7f, 4f)
                    curveTo(5.9f, 4f, 5f, 4.9f, 5f, 6f)
                    lineTo(5f, 18f)
                    curveTo(5f, 19.1f, 5.9f, 20f, 7f, 20f)
                    lineTo(14f, 20f)
                    moveTo(11f, 12f)
                    lineTo(20.5f, 12f)
                    moveTo(16.5f, 7.5f)
                    lineTo(21f, 12f)
                    lineTo(16.5f, 16.5f)
                }
            ),
        "coin" to
            listOf(
                circleSpec(12f, 12f, 8.5f, GvPathMode.STROKE),
                circleSpec(12f, 12f, 5.8f, GvPathMode.OUTLINE_STROKE),
                sil {
                    moveTo(12f, 8.3f)
                    lineTo(14.2f, 12f)
                    lineTo(12f, 15.7f)
                    lineTo(9.8f, 12f)
                    close()
                },
            ),
        "store" to
            listOf(
                sil {
                    moveTo(4f, 10f)
                    lineTo(5.5f, 4.8f)
                    lineTo(18.5f, 4.8f)
                    lineTo(20f, 10f)
                    close()
                },
                stroke {
                    moveTo(5.5f, 10.5f)
                    lineTo(5.5f, 20f)
                    lineTo(18.5f, 20f)
                    lineTo(18.5f, 10.5f)
                },
                roundedRectSpec(10f, 14f, 4f, 6f, 1.5f),
            ),
        "search" to
            listOf(
                circleSpec(10.5f, 10.5f, 6.5f, GvPathMode.STROKE),
                stroke {
                    moveTo(15.5f, 15.5f)
                    lineTo(20.5f, 20.5f)
                },
            ),
        "bell" to
            listOf(
                sil {
                    moveTo(12f, 3.5f)
                    curveTo(8.8f, 3.5f, 6.5f, 6f, 6.5f, 9.5f)
                    lineTo(6.5f, 14f)
                    lineTo(4.8f, 17.5f)
                    lineTo(19.2f, 17.5f)
                    lineTo(17.5f, 14f)
                    lineTo(17.5f, 9.5f)
                    curveTo(17.5f, 6f, 15.2f, 3.5f, 12f, 3.5f)
                    close()
                },
                circleSpec(12f, 19.8f, 1.6f, GvPathMode.SILHOUETTE),
            ),
        "wallet" to
            listOf(
                roundedRectSpec(3.5f, 6f, 17f, 13f, 3f),
                outlineStroke {
                    moveTo(14f, 11f)
                    lineTo(20.5f, 11f)
                    lineTo(20.5f, 15.5f)
                    lineTo(14f, 15.5f)
                    curveTo(12.6f, 15.5f, 12.6f, 11f, 14f, 11f)
                },
                circleSpec(17.2f, 13.2f, 1.1f, GvPathMode.OUTLINE_FILL),
            ),
        "play" to
            listOf(
                sil {
                    moveTo(8f, 5.5f)
                    lineTo(19f, 12f)
                    lineTo(8f, 18.5f)
                    close()
                }
            ),
        "pause" to
            listOf(
                roundedRectSpec(6.5f, 5f, 3.8f, 14f, 1.6f),
                roundedRectSpec(13.7f, 5f, 3.8f, 14f, 1.6f),
            ),
        "plus" to
            listOf(
                stroke {
                    moveTo(12f, 5f)
                    lineTo(12f, 19f)
                    moveTo(5f, 12f)
                    lineTo(19f, 12f)
                }
            ),
        "check" to
            listOf(
                stroke {
                    moveTo(5f, 12.5f)
                    lineTo(10f, 17.5f)
                    lineTo(19f, 6.5f)
                }
            ),
        "close" to
            listOf(
                stroke {
                    moveTo(6f, 6f)
                    lineTo(18f, 18f)
                    moveTo(18f, 6f)
                    lineTo(6f, 18f)
                }
            ),
        "heart" to
            listOf(
                sil {
                    moveTo(12f, 20.5f)
                    curveTo(7f, 16.5f, 4f, 13.3f, 4f, 9.8f)
                    curveTo(4f, 7f, 6f, 5f, 8.5f, 5f)
                    curveTo(10f, 5f, 11.3f, 5.8f, 12f, 7f)
                    curveTo(12.7f, 5.8f, 14f, 5f, 15.5f, 5f)
                    curveTo(18f, 5f, 20f, 7f, 20f, 9.8f)
                    curveTo(20f, 13.3f, 17f, 16.5f, 12f, 20.5f)
                    close()
                }
            ),
        "star" to
            listOf(
                sil {
                    moveTo(12f, 3.5f)
                    lineTo(14.7f, 9f)
                    lineTo(20.5f, 9.7f)
                    lineTo(16.2f, 13.7f)
                    lineTo(17.4f, 19.5f)
                    lineTo(12f, 16.6f)
                    lineTo(6.6f, 19.5f)
                    lineTo(7.8f, 13.7f)
                    lineTo(3.5f, 9.7f)
                    lineTo(9.3f, 9f)
                    close()
                }
            ),
        "shield" to
            listOf(
                sil {
                    moveTo(12f, 3.5f)
                    lineTo(19f, 6f)
                    lineTo(19f, 11f)
                    curveTo(19f, 16f, 16f, 19.2f, 12f, 20.8f)
                    curveTo(8f, 19.2f, 5f, 16f, 5f, 11f)
                    lineTo(5f, 6f)
                    close()
                },
                outlineStroke {
                    moveTo(8.8f, 12f)
                    lineTo(11.2f, 14.4f)
                    lineTo(15.4f, 9.6f)
                },
            ),
        "lock" to
            listOf(
                roundedRectSpec(5.5f, 10.5f, 13f, 9.5f, 2.5f),
                stroke {
                    moveTo(8.5f, 10.5f)
                    lineTo(8.5f, 8f)
                    curveTo(8.5f, 5.8f, 10f, 4.2f, 12f, 4.2f)
                    curveTo(14f, 4.2f, 15.5f, 5.8f, 15.5f, 8f)
                    lineTo(15.5f, 10.5f)
                },
                circleSpec(12f, 15.2f, 1.6f, GvPathMode.OUTLINE_FILL),
            ),
        "help" to
            listOf(
                circleSpec(12f, 12f, 8.5f, GvPathMode.STROKE),
                stroke {
                    moveTo(9.5f, 9.3f)
                    curveTo(9.5f, 7.6f, 10.6f, 6.5f, 12.2f, 6.5f)
                    curveTo(13.8f, 6.5f, 14.8f, 7.6f, 14.8f, 9f)
                    curveTo(14.8f, 11f, 12.2f, 11.3f, 12.2f, 13.5f)
                },
                circleSpec(12.2f, 16.8f, 1.2f, GvPathMode.FILL),
            ),
        "info" to
            listOf(
                circleSpec(12f, 12f, 8.5f, GvPathMode.STROKE),
                stroke {
                    moveTo(12f, 11f)
                    lineTo(12f, 16.5f)
                },
                circleSpec(12f, 7.8f, 1.2f, GvPathMode.FILL),
            ),
        "moon" to
            listOf(
                sil {
                    moveTo(19.5f, 15.5f)
                    curveTo(17.8f, 17.8f, 15.2f, 19f, 12.4f, 19f)
                    curveTo(7.6f, 19f, 4f, 15.2f, 4f, 10.6f)
                    curveTo(4f, 6.8f, 6.4f, 3.8f, 9.9f, 3f)
                    curveTo(8.7f, 4.7f, 8.2f, 6.6f, 8.6f, 8.7f)
                    curveTo(9.3f, 12.4f, 12.6f, 15f, 16.4f, 15.4f)
                    curveTo(17.5f, 15.5f, 18.6f, 15.5f, 19.5f, 15.5f)
                    close()
                }
            ),
        "sun" to
            listOf(
                circleSpec(12f, 12f, 4.2f, GvPathMode.SILHOUETTE),
                stroke {
                    moveTo(12f, 3f)
                    lineTo(12f, 5.2f)
                    moveTo(12f, 18.8f)
                    lineTo(12f, 21f)
                    moveTo(3f, 12f)
                    lineTo(5.2f, 12f)
                    moveTo(18.8f, 12f)
                    lineTo(21f, 12f)
                    moveTo(5.6f, 5.6f)
                    lineTo(7.2f, 7.2f)
                    moveTo(16.8f, 16.8f)
                    lineTo(18.4f, 18.4f)
                    moveTo(18.4f, 5.6f)
                    lineTo(16.8f, 7.2f)
                    moveTo(7.2f, 16.8f)
                    lineTo(5.6f, 18.4f)
                },
            ),
        "edit" to
            listOf(
                sil {
                    moveTo(4f, 20f)
                    lineTo(5.2f, 15.8f)
                    lineTo(15.9f, 5.1f)
                    curveTo(16.7f, 4.3f, 18f, 4.3f, 18.8f, 5.1f)
                    lineTo(19.9f, 6.2f)
                    curveTo(20.7f, 7f, 20.7f, 8.3f, 19.9f, 9.1f)
                    lineTo(9.2f, 19.8f)
                    close()
                }
            ),
        "share" to
            listOf(
                stroke {
                    moveTo(8.3f, 10.8f)
                    lineTo(15.2f, 6.7f)
                    moveTo(8.3f, 13.2f)
                    lineTo(15.2f, 17.3f)
                },
                circleSpec(6f, 12f, 2.6f, GvPathMode.SILHOUETTE),
                circleSpec(17.5f, 5.5f, 2.6f, GvPathMode.SILHOUETTE),
                circleSpec(17.5f, 18.5f, 2.6f, GvPathMode.SILHOUETTE),
            ),
        "download" to
            listOf(
                stroke {
                    moveTo(12f, 4f)
                    lineTo(12f, 15f)
                    moveTo(7f, 10.5f)
                    lineTo(12f, 15.5f)
                    lineTo(17f, 10.5f)
                    moveTo(5f, 20f)
                    lineTo(19f, 20f)
                }
            ),
        "upload" to
            listOf(
                stroke {
                    moveTo(12f, 15f)
                    lineTo(12f, 4f)
                    moveTo(7f, 8.5f)
                    lineTo(12f, 3.5f)
                    lineTo(17f, 8.5f)
                    moveTo(5f, 20f)
                    lineTo(19f, 20f)
                }
            ),
        "mail" to
            listOf(
                roundedRectSpec(3.5f, 6f, 17f, 12.5f, 2.5f),
                outlineStroke {
                    moveTo(4.5f, 7.5f)
                    lineTo(12f, 13f)
                    lineTo(19.5f, 7.5f)
                },
            ),
        "eye" to
            listOf(
                sil {
                    moveTo(2.8f, 12f)
                    curveTo(5f, 7.8f, 8.3f, 5.5f, 12f, 5.5f)
                    curveTo(15.7f, 5.5f, 19f, 7.8f, 21.2f, 12f)
                    curveTo(19f, 16.2f, 15.7f, 18.5f, 12f, 18.5f)
                    curveTo(8.3f, 18.5f, 5f, 16.2f, 2.8f, 12f)
                    close()
                },
                circleSpec(12f, 12f, 2.6f, GvPathMode.OUTLINE_FILL),
            ),
        "calendar" to
            listOf(
                roundedRectSpec(4f, 5.5f, 16f, 15f, 2.5f),
                stroke {
                    moveTo(8f, 3.5f)
                    lineTo(8f, 7f)
                    moveTo(16f, 3.5f)
                    lineTo(16f, 7f)
                },
                outlineStroke {
                    moveTo(4f, 10f)
                    lineTo(20f, 10f)
                },
                circleSpec(8f, 14f, 1.1f, GvPathMode.OUTLINE_FILL),
                circleSpec(12f, 14f, 1.1f, GvPathMode.OUTLINE_FILL),
                circleSpec(16f, 14f, 1.1f, GvPathMode.OUTLINE_FILL),
                circleSpec(8f, 17.5f, 1.1f, GvPathMode.OUTLINE_FILL),
                circleSpec(12f, 17.5f, 1.1f, GvPathMode.OUTLINE_FILL),
            ),
        "grid" to
            listOf(
                roundedRectSpec(4f, 4f, 7f, 7f, 2f),
                roundedRectSpec(13f, 4f, 7f, 7f, 2f),
                roundedRectSpec(4f, 13f, 7f, 7f, 2f),
                roundedRectSpec(13f, 13f, 7f, 7f, 2f),
            ),
        "menu" to
            listOf(
                stroke {
                    moveTo(5f, 7f)
                    lineTo(19f, 7f)
                    moveTo(5f, 12f)
                    lineTo(19f, 12f)
                    moveTo(5f, 17f)
                    lineTo(19f, 17f)
                }
            ),
        "filter" to
            listOf(
                sil {
                    moveTo(4.5f, 5f)
                    lineTo(19.5f, 5f)
                    lineTo(14f, 12.5f)
                    lineTo(14f, 19f)
                    lineTo(10f, 17f)
                    lineTo(10f, 12.5f)
                    close()
                }
            ),
        "clock" to
            listOf(
                circleSpec(12f, 12f, 8.5f, GvPathMode.STROKE),
                stroke {
                    moveTo(12f, 7.5f)
                    lineTo(12f, 12f)
                    lineTo(15.5f, 14f)
                },
            ),
        "refresh" to
            listOf(
                stroke {
                    moveTo(19f, 9f)
                    curveTo(17.5f, 6f, 15f, 4.5f, 12f, 4.5f)
                    curveTo(7.9f, 4.5f, 4.5f, 7.9f, 4.5f, 12f)
                    curveTo(4.5f, 16.1f, 7.9f, 19.5f, 12f, 19.5f)
                    curveTo(15f, 19.5f, 17.5f, 18f, 19f, 15.5f)
                    moveTo(19.5f, 4.8f)
                    lineTo(19.5f, 9.5f)
                    lineTo(14.8f, 9.5f)
                }
            ),
        "gift" to
            listOf(
                roundedRectSpec(3.8f, 7f, 16.4f, 3.4f, 1.2f),
                roundedRectSpec(5.5f, 10.4f, 13f, 10f, 1.5f),
                circleSpec(9f, 5f, 2.2f, GvPathMode.STROKE),
                circleSpec(15f, 5f, 2.2f, GvPathMode.STROKE),
                outlineStroke {
                    moveTo(12f, 7f)
                    lineTo(12f, 20.4f)
                },
            ),
    )

/** Remote thumbnail (game thumbnail_url) with in-memory cache. */
private val remoteCache = mutableMapOf<String, ImageBitmap>()

@Composable
fun RemoteImage(
    url: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallback: (@Composable () -> Unit)? = null,
) {
    var bitmap by remember(url) { mutableStateOf(remoteCache[url]) }
    LaunchedEffect(url) {
        if (bitmap == null) {
            val loaded =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val connection = URL(url).openConnection() as HttpURLConnection
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000
                        connection.inputStream.use { input ->
                            BitmapFactory.decodeStream(input)?.asImageBitmap()
                        }
                    }.getOrNull()
                }
            if (loaded != null) {
                remoteCache[url] = loaded
                bitmap = loaded
            }
        }
    }
    val current = bitmap
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale,
        )
    } else if (fallback != null) {
        // Loading or failed: never leave a blank gradient hero.
        Box(modifier = modifier, contentAlignment = Alignment.Center) { fallback() }
    } else {
        Spacer(modifier = modifier)
    }
}

/** Logo image with the purple glow + rounded corners of .logoImg. */
@Composable
fun LogoImage(
    size: Dp = 150.dp,
    corner: Dp = 38.dp,
    modifier: Modifier = Modifier
) {
    AssetImage(
        path = "brand/logo.png",
        contentDescription = "GameVerse logo",
        modifier =
            modifier
                .size(size)
                .shadow(28.dp, RoundedCornerShape(corner), ambientColor = GvColors.Violet, spotColor = GvColors.Magenta)
                .clip(RoundedCornerShape(corner))
                .border(1.5.dp, GvColors.Outline, RoundedCornerShape(corner)),
    )
}

/** Gradient primary button, full width by default. Glow, no scale. */
@Composable
fun GvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fillWidth: Boolean = true,
) {
    Box(
        modifier =
            modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .shadow(
                    if (enabled) 14.dp else 0.dp,
                    GvShapes.Button,
                    ambientColor = GvColors.Purple,
                    spotColor = GvColors.Violet,
                )
                .clip(GvShapes.Button)
                .background(
                    if (enabled) {
                        GvColors.PrimaryGradient
                    } else {
                        Brush.horizontalGradient(listOf(GvColors.Purple, GvColors.Outline))
                    },
                )
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 30.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Play button: green->neon-blue gradient, distinct from the
 * purple primary buttons (owner order 2026-12-18).
 */
@Composable
fun GvPlayButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .shadow(16.dp, GvShapes.Button, ambientColor = GvColors.PlayStart, spotColor = GvColors.PlayStart)
                .clip(GvShapes.Button)
                .background(GvColors.PlayGradient)
                .border(1.dp, Color.White.copy(alpha = 0.35f), GvShapes.Button)
                .clickable { onClick() }
                .padding(horizontal = 30.dp, vertical = 17.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = GvColors.PlayText,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/** Outline button (.btn.outline). */
@Composable
fun GvOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    fillWidth: Boolean = true,
) {
    Box(
        modifier =
            modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .clip(GvShapes.Button)
                .background(GvColors.Card)
                .border(1.5.dp, GvColors.Outline, GvShapes.Button)
                .clickable(enabled = enabled) { onClick() }
                .padding(horizontal = 30.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = GvColors.Text,
            fontSize = 16.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/** Small button (.btn.smallBtn) for card rows; 48dp min touch height. */
@Composable
fun GvSmallButton(
    text: String,
    onClick: () -> Unit,
    outline: Boolean = false,
    play: Boolean = false
) {
    Box(
        modifier =
            Modifier
                .heightIn(min = GvIconSizes.TouchTarget)
                .then(if (play) Modifier.shadow(10.dp, GvShapes.Button, spotColor = GvColors.PlayStart) else Modifier)
                .clip(GvShapes.Button)
                .background(
                    when {
                        outline -> Brush.horizontalGradient(listOf(GvColors.Card, GvColors.Card))
                        play -> GvColors.PlayGradient
                        else -> GvColors.PrimaryGradient
                    },
                )
                .then(
                    if (outline) {
                        Modifier.border(1.5.dp, GvColors.Outline, GvShapes.Button)
                    } else {
                        Modifier
                    },
                )
                .clickable { onClick() }
                .padding(horizontal = 22.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (play && !outline) GvColors.PlayText else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Icon button (.iconBtn): 48dp touch target, 40dp soft-glow visual
 * in the button shape, 24dp vector glyph. Glow only, never scales.
 */
@Composable
fun GvIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit
) {
    GvIconTouchTarget(onClick = onClick, contentDescription = description) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .shadow(8.dp, GvShapes.Button, spotColor = GvColors.Purple)
                    .clip(GvShapes.Button)
                    .background(Brush.linearGradient(listOf(GvColors.Card2, GvColors.Glow)))
                    .border(1.5.dp, GvColors.Outline, GvShapes.Button),
            contentAlignment = Alignment.Center,
        ) {
            GvIcon(icon, size = GvIconSizes.Icon, tint = GvColors.Text)
        }
    }
}

/** Gradient initial avatar (.avatar / .bigAvatar). */
@Composable
fun GvAvatar(
    initial: String,
    size: Dp = 42.dp,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .shadow(12.dp, CircleShape, ambientColor = GvColors.Violet, spotColor = GvColors.Magenta)
                .clip(CircleShape)
                .background(GvColors.AvatarGradient)
                .border(if (size > 60.dp) 3.5.dp else 2.dp, GvColors.Violet, CircleShape)
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial.take(1).uppercase().ifEmpty { "P" },
            color = Color.White,
            fontWeight = FontWeight.Black,
            fontSize = if (size > 60.dp) 46.sp else 17.sp,
        )
    }
}

/**
 * Top bar (.topbar): brand logo + GAMEVERSE, optional icon buttons
 * and avatar. Screens that use a plain title pass [title] instead.
 */
@Composable
fun GvTopBar(
    title: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onBack != null) {
            GvIconButton("back", "Back", onBack)
        }
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.weight(1f),
            )
        } else {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                AssetImage(
                    path = "brand/logo.png",
                    contentDescription = null,
                    modifier =
                        Modifier
                            .size(38.dp)
                            .shadow(10.dp, RoundedCornerShape(12.dp), spotColor = GvColors.Violet)
                            .clip(RoundedCornerShape(12.dp))
                            .border(1.dp, GvColors.Outline, RoundedCornerShape(12.dp)),
                )
                Text(
                    text = "GAMEVERSE",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.5.sp,
                    color = GvColors.Text,
                )
            }
        }
        trailing()
    }
}

/** GV Coin balance pill (.gvPill) with coin art and + button. */
@Composable
fun GvBalancePill(
    balance: Long,
    onClick: () -> Unit
) {
    Row(
        modifier =
            Modifier
                .shadow(12.dp, RoundedCornerShape(999.dp), spotColor = GvColors.Purple)
                .clip(RoundedCornerShape(999.dp))
                .background(Brush.horizontalGradient(listOf(GvColors.Card2, GvColors.Glow)))
                .border(1.5.dp, GvColors.Purple, RoundedCornerShape(999.dp))
                .clickable { onClick() }
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
                .heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        AssetImage(
            path = "brand/icons/coin.png",
            contentDescription = "GV Coin",
            modifier =
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .border(1.5.dp, GvColors.Accent2, CircleShape),
        )
        Text(
            text = "$balance GV",
            color = GvColors.Text,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
        )
        Box(
            modifier =
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(GvColors.PrimaryGradient),
            contentAlignment = Alignment.Center,
        ) {
            GvIcon("plus", size = 18.dp, tint = Color.White)
        }
    }
}

/** Pill search field with compass icon (.search). */
@Composable
fun GvSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = GvColors.Muted) },
            singleLine = true,
            shape = RoundedCornerShape(999.dp),
            colors = gvFieldColors(),
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = { GvIcon("search", size = GvIconSizes.Icon, tint = GvColors.Muted) },
        )
    }
}

@Composable
fun gvFieldColors() =
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = GvColors.Text,
        unfocusedTextColor = GvColors.Text,
        focusedContainerColor = GvColors.Card,
        unfocusedContainerColor = GvColors.Card,
        focusedBorderColor = GvColors.Violet,
        unfocusedBorderColor = GvColors.Line,
        cursorColor = GvColors.Violet,
        focusedLabelColor = GvColors.Muted,
        unfocusedLabelColor = GvColors.Muted,
    )

/** Labelled form field, exactly the Capacitor label + input pair. */
@Composable
fun GvTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = GvColors.Muted,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 16.dp, bottom = 7.dp),
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = { Text(placeholder, color = GvColors.Muted) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = gvFieldColors(),
            visualTransformation =
                if (password) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
            keyboardOptions = keyboardOptions,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Filter/detail chip (.chip / .chip.on). Detail chips pass the
 * compact .detailChips values (12sp, 4dp side padding) so the full
 * text fits one line instead of ellipsizing. */
@Composable
fun GvChip(
    text: String,
    selected: Boolean,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fontSize: androidx.compose.ui.unit.TextUnit = 14.sp,
    horizontalPadding: Dp = 20.dp,
    verticalPadding: Dp = 10.dp,
) {
    Box(
        modifier =
            modifier
                // Clickable chips meet the 48dp touch target; static
                // detail chips keep their compact one-line height.
                .then(
                    if (onClick != null) {
                        Modifier.heightIn(min = GvIconSizes.TouchTarget)
                    } else {
                        Modifier
                    },
                )
                .then(
                    if (selected) {
                        Modifier.shadow(10.dp, GvShapes.Chip, spotColor = GvColors.Violet)
                    } else {
                        Modifier
                    },
                )
                .clip(GvShapes.Chip)
                .background(
                    if (selected) {
                        GvColors.PrimaryGradient
                    } else {
                        Brush.horizontalGradient(listOf(GvColors.Card, GvColors.Card))
                    },
                )
                .then(
                    if (selected) {
                        Modifier
                    } else {
                        Modifier.border(1.5.dp, GvColors.Line, GvShapes.Chip)
                    },
                )
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else GvColors.ChipText,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Gradient card surface (.card), GvShapes.Card radius. */
@Composable
fun GvCard(
    modifier: Modifier = Modifier,
    padding: Dp = 18.dp,
    content: @Composable () -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(GvShapes.Card)
                .background(GvColors.CardGradient)
                .border(1.5.dp, GvColors.Line, GvShapes.Card)
                .padding(padding),
    ) {
        content()
    }
}

@Composable
fun SectionTitle(
    text: String,
    icon: String? = null
) {
    Row(
        modifier = Modifier.padding(top = 22.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            color = GvColors.Text,
        )
        if (icon != null) GvIcon(icon, size = GvIconSizes.Icon, tint = GvColors.Violet)
    }
}

@Composable
fun EmptyState(
    text: String,
    icon: String = "controller",
    subText: String? = null
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 38.dp, horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GvIcon(icon, size = 76.dp, style = GvIconStyle.Outlined, tint = GvColors.Muted)
        Spacer(Modifier.height(12.dp))
        Text(
            text = text,
            color = GvColors.Muted,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        if (subText != null) {
            Text(
                text = subText,
                color = GvColors.Muted,
                fontSize = 12.5.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
fun LoadingRow() {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(color = GvColors.Violet)
    }
}

/** Deterministic card gradient + icon, same hash as the Capacitor app. */
private val cardGradients =
    listOf(
        listOf(GvColors.Accent2, GvColors.Purple),
        listOf(GvColors.Accent2, GvColors.ErrorText),
        listOf(GvColors.Accent2, GvColors.Accent2),
        listOf(GvColors.Accent2, GvColors.Purple),
        listOf(GvColors.Accent2, GvColors.Accent2),
        listOf(GvColors.Accent2, GvColors.Accent2),
    )
private val cardIcons =
    listOf(
        "controller",
        "compass",
        "trophy",
        "home",
        "friends",
        "profile",
        "store",
        "bag",
    )

fun gameGradient(game: Game): Brush {
    var hash = 0L
    for (ch in game.id) hash = (hash * 31 + ch.code) and 0xFFFFFFFFL
    val colors = cardGradients[(hash % cardGradients.size).toInt()]
    return Brush.linearGradient(colors)
}

fun gameIcon(game: Game): String {
    var hash = 0L
    for (ch in game.title) hash = (hash * 17 + ch.code) and 0xFFFFFFFFL
    return cardIcons[(hash % cardIcons.size).toInt()]
}

/** Game thumbnail: remote art, else gradient + generated icon.
 * The icon stays as fallback while the remote art loads or if it
 * fails, so a card/hero is never a blank gradient. */
@Composable
fun GameThumb(
    game: Game,
    modifier: Modifier = Modifier,
    iconSize: Dp = 74.dp
) {
    Box(
        modifier = modifier.background(gameGradient(game)),
        contentAlignment = Alignment.Center,
    ) {
        val url = game.thumbnailUrl
        if (!url.isNullOrBlank()) {
            RemoteImage(
                url,
                game.title,
                Modifier.fillMaxSize(),
                fallback = { GvIcon(gameIcon(game), size = iconSize, tint = Color.White) },
            )
        } else {
            GvIcon(gameIcon(game), size = iconSize, tint = Color.White)
        }
    }
}

/** Detail/featured hero art: the game's thumbnail when it has one,
 * otherwise the bundled welcome art with the game's generated icon,
 * so the hero is never a blank gradient (e.g. FarmVerse and Egg
 * Heist currently publish no thumbnail_url). */
@Composable
fun GameHeroArt(
    game: Game,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.background(gameGradient(game)),
        contentAlignment = Alignment.Center,
    ) {
        val fallbackArt: @Composable () -> Unit = {
            AssetImage("brand/logo.png", game.title, Modifier.fillMaxSize())
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(GvColors.Card),
                contentAlignment = Alignment.Center,
            ) {
                GvIcon(gameIcon(game), size = 74.dp, tint = GvColors.Violet)
            }
        }
        val url = game.thumbnailUrl
        if (!url.isNullOrBlank()) {
            RemoteImage(
                url,
                game.title,
                Modifier.fillMaxSize(),
                fallback = fallbackArt,
            )
        } else {
            fallbackArt()
        }
    }
}

/** Vertical game card (.gcard) for rails and the discover grid. */
@Composable
fun GameCard(
    game: Game,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier =
            modifier
                .clip(GvShapes.Card)
                .background(GvColors.Card)
                .border(1.5.dp, GvColors.Line, GvShapes.Card)
                .clickable { onClick() },
    ) {
        GameThumb(
            game,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(104.dp),
        )
        Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
            Text(
                text = game.title,
                color = GvColors.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "▶ ${game.playCount} plays · ${game.category}",
                color = GvColors.Muted,
                fontSize = 12.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Featured hero (.hero/.thumb) with shade, title and Play pill. */
@Composable
fun GameHero(
    game: Game?,
    onPlay: () -> Unit
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(190.dp)
                .shadow(20.dp, GvShapes.Sheet, ambientColor = Color.Black)
                .clip(GvShapes.Sheet)
                .background(
                    if (game != null) {
                        gameGradient(game)
                    } else {
                        Brush.linearGradient(listOf(GvColors.Accent2, GvColors.Accent2, GvColors.Purple))
                    },
                )
                .border(1.5.dp, GvColors.Line, GvShapes.Sheet),
    ) {
        if (game != null) {
            GameHeroArt(game, Modifier.fillMaxSize())
        } else {
            AssetImage("brand/logo.png", null, Modifier.fillMaxSize())
        }
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(GvColors.Card, GvColors.Bg),
                            startY = 120f,
                        ),
                    ),
        )
        Column(
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(18.dp),
        ) {
            Text(
                text = game?.title ?: "No games published yet",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    if (game != null) {
                        "by ${game.developerUsername} · ▶ ${game.playCount} plays"
                    } else {
                        "Developers deploy games from the website."
                    },
                color = GvColors.Text,
                fontSize = 12.5.sp,
            )
            if (game != null) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier =
                        Modifier
                            .shadow(12.dp, GvShapes.Button, spotColor = GvColors.PlayStart)
                            .clip(GvShapes.Button)
                            .background(GvColors.PlayGradient)
                            .clickable { onPlay() }
                            .padding(horizontal = 30.dp, vertical = 12.dp),
                ) {
                    Text(
                        "Play Now",
                        color = GvColors.PlayText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/** Detail chips in one line: category / mode / online / version.
 * Compact .detailChips sizing (12sp, 4dp side padding) with flex
 * weight proportional to text length, so long labels like
 * "Simulator" / "Multiplayer" show in full on one line instead of
 * ellipsizing to "simu…" / "Multi…" at equal weights. */
@Composable
fun GameChips(game: Game) {
    val category = game.category.replaceFirstChar { it.uppercase() }
    val mode = if (game.maxPlayers <= 1) "Single-player" else "Multiplayer"
    val online = if (game.offlineSupported) "Offline" else "Online"
    val version = game.currentVersion?.let { "v$it" }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        fun chipWeight(text: String) = text.length.toFloat().coerceAtLeast(5f)
        GvChip(
            category,
            selected = true,
            modifier = Modifier.weight(chipWeight(category)),
            fontSize = 12.sp,
            horizontalPadding = 4.dp,
            verticalPadding = 8.dp,
        )
        GvChip(
            mode,
            selected = false,
            modifier = Modifier.weight(chipWeight(mode)),
            fontSize = 12.sp,
            horizontalPadding = 4.dp,
            verticalPadding = 8.dp,
        )
        GvChip(
            online,
            selected = false,
            modifier = Modifier.weight(chipWeight(online)),
            fontSize = 12.sp,
            horizontalPadding = 4.dp,
            verticalPadding = 8.dp,
        )
        version?.let {
            GvChip(
                it,
                selected = false,
                modifier = Modifier.weight(chipWeight(it)),
                fontSize = 12.sp,
                horizontalPadding = 4.dp,
                verticalPadding = 8.dp,
            )
        }
    }
}

/** Settings/profile list row (.row) with icon tile and chevron. */
@Composable
fun GvRow(
    icon: String?,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {
        GvIcon("chevron-right", size = 20.dp, tint = GvColors.Muted)
    },
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
                .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) {
            GvMenuIconBox(icon)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = GvColors.Text,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null) {
                Text(subtitle, color = GvColors.Muted, fontSize = 12.5.sp)
            }
        }
        trailing()
    }
}

/** Purple switch matching .switch. */
@Composable
fun GvSwitch(
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors =
            SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = GvColors.Violet,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = GvColors.ChipText,
                uncheckedTrackColor = GvColors.Line,
                uncheckedBorderColor = Color.Transparent,
            ),
    )
}

/** Boy/Girl protected character card (.char) with preview art. */
@Composable
fun CharacterCard(
    label: String,
    assetPath: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .then(
                    if (selected) {
                        Modifier.shadow(18.dp, GvShapes.Card, spotColor = GvColors.Violet)
                    } else {
                        Modifier
                    },
                )
                .clip(GvShapes.Card)
                .background(if (selected) GvColors.Card2 else GvColors.Card)
                .border(
                    2.5.dp,
                    if (selected) GvColors.Violet else GvColors.Line,
                    GvShapes.Card,
                )
                .clickable { onClick() }
                .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AssetImage(
            path = assetPath,
            contentDescription = "$label character",
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(196.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.5.dp, GvColors.Line, RoundedCornerShape(16.dp)),
        )
        Text(
            text = label,
            color = GvColors.Text,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
        )
    }
}

/** Animated splash ring + loading bar pieces (Capacitor splash). */
@Composable
fun SplashRing() {
    val transition = rememberInfiniteTransition(label = "splash")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(1100, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "ring",
    )
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "pulse",
    )
    Box(
        modifier = Modifier.size(186.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = rotation }
                    .border(
                        width = 4.dp,
                        brush =
                            Brush.sweepGradient(
                                listOf(
                                    GvColors.Line,
                                    GvColors.Pink,
                                    GvColors.Violet,
                                    GvColors.Line,
                                ),
                            ),
                        shape = CircleShape,
                    ),
        )
        LogoImage(
            size = 150.dp,
            modifier =
                Modifier.graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                },
        )
    }
}

@Composable
fun SplashLoadBar() {
    val transition = rememberInfiniteTransition(label = "loadbar")
    val offset by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(1400, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "bar",
    )
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 30.dp)
                .height(6.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(GvColors.Card2),
    ) {
        BoxWithConstraintsFill(offset)
    }
}

@Composable
private fun BoxWithConstraintsFill(offset: Float) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        Box(
            modifier =
                Modifier
                    .width(maxWidth * 0.4f)
                    .height(6.dp)
                    .offset(x = maxWidth * offset)
                    .clip(RoundedCornerShape(99.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(GvColors.Purple, GvColors.Pink, GvColors.Gold, GvColors.Purple),
                        ),
                    ),
        )
    }
}
