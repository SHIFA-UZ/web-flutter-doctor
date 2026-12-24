package shifa.doctor.ui.widgets

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import shifa.doctor.ui.theme.ShifaColors
import shifa.doctor.ui.theme.ShifaDimens
import shifa.doctor.ui.theme.ShifaRadius
import shifa.doctor.ui.theme.ShifaShadow
import shifa.doctor.ui.theme.ShifaSize
import shifa.doctor.ui.theme.ShifaSpacing
import shifa.doctor.ui.theme.ShifaTextStyles
import shifa.doctor.ui.theme.lineBox

// Buttons in the page are flat (design review 12 Nov 2026, D4/D5): elevation is kept for what floats over the page
// (the FAB, trays, menus).
// `.sh-btn` (shifa-ds.css "Buttons" + the audit's "two heights only"): Regular is 46 (size-control-lg) for screen
// actions, Compact 40 on phones (36 on web) for toolbars and card rows. Icons are drawn at their drawable size
// (22 for Regular, 16 for Compact and the action pill).
enum class ShifaButtonSize { Regular, Compact }

@Composable
fun ShifaPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    loading: Boolean = false,
    size: ShifaButtonSize = ShifaButtonSize.Regular,
    maxLines: Int = 1, // a narrow table cell: the label wraps instead of being cut
) {
    val bg =
        when {
            !enabled -> ShifaColors.Interactive.DisabledBg
            destructive -> ShifaColors.Interactive.Destructive
            else -> ShifaColors.Interactive.Primary
        }
    val content = if (enabled) ShifaColors.Interactive.OnPrimary else ShifaColors.Text.Disabled
    // Keyboard focus: the ripple's focus layer is too faint on the fill, so the ring of `.sh-press:focus-visible`.
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    ButtonContent(
        text = text,
        icon = icon,
        color = content,
        loading = loading,
        size = size,
        maxLines = maxLines,
        modifier =
            modifier
                .focusRing(focused && keyboardInput)
                .clip(ShifaRadius.ControlMd)
                .background(bg)
                .pointerHoverIcon(
                    PointerIcon.Hand,
                ).clickable(
                    interaction,
                    LocalIndication.current,
                    enabled = enabled && !loading,
                    role = Role.Button,
                    onClick = onClick,
                ),
    )
}

/**
 * Whether the last input was a key that moves or presses (Tab, an arrow, Enter, Space) and not a pointer press, as the
 * browser's `:focus-visible`: focus that comes back to a button after a mouse-only flow shows no ring. Fed by
 * [trackKeyboardInput] (and a sheet's scrim, `ShifaSheetHost`).
 */
internal var keyboardInput by mutableStateOf(false)

private val keyboardKeys =
    setOf(
        Key.Tab,
        Key.DirectionUp,
        Key.DirectionDown,
        Key.DirectionLeft,
        Key.DirectionRight,
        Key.Enter,
        Key.NumPadEnter,
        Key.Spacebar,
    )

/**
 * Watches a window's keys and pointer presses for [keyboardInput], passing both on untouched. On the app's root and on
 * each window the kit opens (sheets, dialogs, the date picker): a window gets its own key and pointer events.
 */
fun Modifier.trackKeyboardInput(): Modifier =
    onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key in keyboardKeys) keyboardInput = true
        false
    }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) keyboardInput = false
            }
        }
    }

/**
 * `outline: size-2 solid border-focus; outline-offset: size-2`: drawn outside the button while [focused], so the
 * layout never moves and an unfocused button is drawn as before.
 */
private fun Modifier.focusRing(focused: Boolean): Modifier =
    if (!focused) {
        this
    } else {
        drawBehind {
            val w = ShifaSize.S2.toPx()
            val out = ShifaSize.S2.toPx() + w / 2 // to the stroke's centre line
            val ring = Size(size.width + 2 * out, size.height + 2 * out)
            translate(-out, -out) {
                val outline = ShifaRadius.ControlMd.createOutline(ring, layoutDirection, this)
                drawOutline(outline, ShifaColors.Border.Focus, style = Stroke(w))
            }
        }
    }

@Composable
fun ShifaSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    loading: Boolean = false,
    size: ShifaButtonSize = ShifaButtonSize.Regular,
) {
    val (border, content) =
        when {
            !enabled -> ShifaColors.Border.Disabled to ShifaColors.Text.Disabled
            destructive -> ShifaColors.Border.Error to ShifaColors.Text.Error
            else -> ShifaColors.Border.Brand to ShifaColors.Text.BrandStrong
        }
    ButtonContent(
        text = text,
        icon = icon,
        color = content,
        loading = loading,
        size = size,
        modifier =
            modifier
                .clip(ShifaRadius.ControlMd)
                .background(ShifaColors.Bg.Surface)
                .border(ShifaSize.S2, border, ShifaRadius.ControlMd)
                .pointerHoverIcon(
                    PointerIcon.Hand,
                ).clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick),
    )
}

@Composable
fun ShifaTertiaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    size: ShifaButtonSize = ShifaButtonSize.Regular,
) {
    val content =
        when {
            !enabled -> ShifaColors.Text.Disabled
            destructive -> ShifaColors.Text.Error
            else -> ShifaColors.Text.BrandStrong
        }
    ButtonContent(
        text = text,
        icon = icon,
        color = content,
        loading = false,
        size = size,
        tertiary = true,
        modifier =
            modifier
                .clip(ShifaRadius.ControlMd)
                .pointerHoverIcon(PointerIcon.Hand).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

/** `.sh-btn--ai`: charcoal, so AI actions ("Start AI notes", "Prepare briefing") read apart from the teal primary. */
@Composable
fun ShifaAiButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    size: ShifaButtonSize = ShifaButtonSize.Regular,
) = ButtonContent(
    text = text,
    icon = icon,
    color = if (enabled) ShifaColors.Text.Inverse else ShifaColors.Text.Disabled,
    loading = loading,
    size = size,
    modifier =
        modifier
            .clip(ShifaRadius.ControlMd)
            .background(if (enabled) ShifaColors.Text.Primary else ShifaColors.Interactive.DisabledBg)
            .pointerHoverIcon(
                PointerIcon.Hand,
            ).clickable(enabled = enabled && !loading, role = Role.Button, onClick = onClick),
)

// `.sh-action` variants: Primary (teal), Secondary (canvas), Surface (the neutral white pill on the canvas), Tint (teal-subtle).
enum class ShifaActionVariant { Primary, Secondary, Surface, Tint }

/** `.sh-action`, the pill. Text only, icon only (pass [contentDescription]) or both. [selected] is the toggle state. */
@Composable
fun ShifaActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    icon: DrawableResource? = null,
    contentDescription: String? = null,
    variant: ShifaActionVariant = ShifaActionVariant.Primary,
    enabled: Boolean = true,
    destructive: Boolean = false,
    selected: Boolean = false,
    iconAfter: Boolean = false,
) {
    val (bg, content) =
        when {
            !enabled -> ShifaColors.Interactive.DisabledBg to ShifaColors.Text.Disabled
            destructive -> ShifaColors.Interactive.Destructive to ShifaColors.Interactive.OnPrimary
            selected -> ShifaColors.Bg.SuccessSubtle to ShifaColors.Text.Primary
            variant == ShifaActionVariant.Secondary -> ShifaColors.Bg.Canvas to ShifaColors.Icon.Primary
            variant == ShifaActionVariant.Surface -> ShifaColors.Bg.Surface to ShifaColors.Text.Primary
            variant == ShifaActionVariant.Tint -> ShifaColors.Bg.SuccessSubtle to ShifaColors.Text.Primary
            else -> ShifaColors.Interactive.Primary to ShifaColors.Interactive.OnPrimary
        }
    val padding =
        when {
            text == null -> PaddingValues(ShifaSpacing.Inset.Xs)
            icon == null -> PaddingValues(horizontal = ShifaSpacing.Inset.Md, vertical = ShifaSpacing.Inset.Xs)
            else -> PaddingValues(horizontal = ShifaSpacing.Inset.Sm, vertical = ShifaSpacing.Inset.Xs)
        }
    Row(
        modifier =
            modifier
                .clip(ShifaRadius.Full)
                .background(bg)
                .then(
                    if (selected) {
                        Modifier.border(
                            ShifaSize.S2,
                            ShifaColors.Border.Focus,
                            ShifaRadius.Full,
                        )
                    } else {
                        Modifier
                    },
                )
                .pointerHoverIcon(PointerIcon.Hand).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
                .padding(padding),
        horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Xs, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!iconAfter) icon?.let { Icon(painterResource(it), contentDescription, tint = content) }
        text?.let {
            val style = MaterialTheme.typography.labelMedium
            Text(
                it,
                Modifier.lineBox(style),
                style = style,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (iconAfter) icon?.let { Icon(painterResource(it), contentDescription, tint = content) }
    }
}

// `.sh-icon-btn` variants, all flat.
enum class ShifaIconButtonVariant { Primary, Secondary, Ghost, Surface, Danger, OnDark }

/** `.sh-icon-btn`: always a 44 square (the touch size) with an 18 icon; never stretches. [selected] is the toggle state. */
@Composable
fun ShifaIconButton(
    icon: DrawableResource,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ShifaIconButtonVariant = ShifaIconButtonVariant.Primary,
    enabled: Boolean = true,
    destructive: Boolean = false,
    selected: Boolean = false,
) {
    val (bg, tint) =
        when {
            !enabled -> ShifaColors.Interactive.DisabledBg to ShifaColors.Icon.Disabled
            selected -> ShifaColors.Bg.SuccessSubtle to ShifaColors.Icon.Primary
            destructive && variant == ShifaIconButtonVariant.Primary ->
                ShifaColors.Interactive.Destructive to ShifaColors.Icon.Inverse
            variant == ShifaIconButtonVariant.Primary -> ShifaColors.Interactive.Primary to ShifaColors.Icon.Inverse
            variant == ShifaIconButtonVariant.Secondary ->
                ShifaColors.Bg.Canvas to if (destructive) ShifaColors.Icon.Error else ShifaColors.Icon.Primary
            variant == ShifaIconButtonVariant.Ghost -> Color.Transparent to ShifaColors.Icon.Primary
            variant == ShifaIconButtonVariant.Surface -> ShifaColors.Bg.Surface to ShifaColors.Icon.Primary
            variant == ShifaIconButtonVariant.Danger -> ShifaColors.Bg.ErrorSubtle to ShifaColors.Icon.Error
            else -> ShifaColors.Alpha.White15 to ShifaColors.Icon.Inverse
        }
    Box(
        modifier =
            modifier
                .size(ShifaSize.Touch)
                .clip(ShifaRadius.Full)
                .background(bg)
                .then(
                    if (selected) {
                        Modifier.border(
                            ShifaSize.S2,
                            ShifaColors.Border.Focus,
                            ShifaRadius.Full,
                        )
                    } else {
                        Modifier
                    },
                )
                .pointerHoverIcon(PointerIcon.Hand).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription, Modifier.size(ShifaSize.S18), tint = tint)
    }
}

// `.sh-link` variants: underlined teal (Default), no underline (Plain), charcoal (Quiet), red (Danger).
enum class ShifaLinkVariant { Default, Plain, Quiet, Danger }

/** `.sh-link`: an inline text action ("See all", a patient's name). 44 tall on phones for the touch target. */
@Composable
fun ShifaLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ShifaLinkVariant = ShifaLinkVariant.Default,
    style: TextStyle = MaterialTheme.typography.titleSmall,
    enabled: Boolean = true,
) {
    val color =
        when {
            !enabled -> ShifaColors.Text.Disabled
            variant == ShifaLinkVariant.Quiet -> ShifaColors.Text.Primary
            variant == ShifaLinkVariant.Danger -> ShifaColors.Text.Error
            else -> ShifaColors.Text.Link
        }
    Box(
        modifier
            .defaultMinSize(minHeight = ShifaSize.Touch)
            .clip(ShifaRadius.Xs)
            .pointerHoverIcon(PointerIcon.Hand).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text,
            style =
                style.copy(
                    fontWeight = FontWeight.Bold,
                    textDecoration = if (variant == ShifaLinkVariant.Default) TextDecoration.Underline else null,
                ),
            color = color,
        )
    }
}

/** `.sh-fab`: the one floating create action on phone lists. [text] null gives the round icon-only FAB. */
@Composable
fun ShifaFab(
    icon: DrawableResource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    contentDescription: String? = text,
) {
    Row(
        modifier
            .height(ShifaSize.S56)
            .defaultMinSize(minWidth = ShifaSize.S56)
            .dropShadow(ShifaRadius.Full, ShifaShadow.Fab)
            .clip(ShifaRadius.Full)
            .background(ShifaColors.Interactive.Primary)
            .pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription?.let { this.contentDescription = it } }
            .then(
                if (text == null) {
                    Modifier.size(ShifaSize.S56)
                } else {
                    Modifier.padding(start = ShifaSpacing.Inset.Md, end = ShifaSpacing.Inset.Lg)
                },
            ),
        horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = ShifaColors.Interactive.OnPrimary)
        text?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = ShifaColors.Interactive.OnPrimary) }
    }
}

/** `.sh-spinner`: only inside a busy control; pages load with skeletons. Draws in [color] (the control's text). */
@Composable
fun ShifaSpinner(
    color: Color,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    // Static in previews and screenshot tests, where an infinite animation never lets the UI idle. The angle is read
    // in the layer, so a frame only turns it; nothing recomposes.
    val angle =
        if (LocalInspectionMode.current) {
            null
        } else {
            rememberInfiniteTransition().animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing)),
            )
        }
    val size: Dp = if (large) ShifaSize.S28 else ShifaSize.S16
    val stroke: Dp = if (large) ShifaSize.S3 else ShifaSize.S2
    Canvas(modifier.size(size).graphicsLayer { rotationZ = angle?.value ?: 0f }) {
        val w = stroke.toPx()
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = Offset(w / 2, w / 2),
            size = Size(this.size.width - w, this.size.height - w),
            style = Stroke(width = w, cap = StrokeCap.Butt),
        )
    }
}

@Composable
private fun ButtonContent(
    text: String,
    icon: DrawableResource?,
    color: Color,
    loading: Boolean,
    size: ShifaButtonSize,
    modifier: Modifier,
    tertiary: Boolean = false,
    maxLines: Int = 1,
) {
    val compact = size == ShifaButtonSize.Compact
    val padding =
        when {
            tertiary && compact -> PaddingValues(horizontal = ShifaSpacing.Inset.Xs)
            tertiary ->
                PaddingValues(
                    start = ShifaDimens.TertiaryButtonPaddingStart,
                    end = ShifaDimens.TertiaryButtonPaddingEnd,
                    top = ShifaDimens.TertiaryButtonPaddingVertical,
                    bottom = ShifaDimens.TertiaryButtonPaddingVertical,
                )
            compact -> PaddingValues(horizontal = ShifaSpacing.Inset.Md)
            else -> PaddingValues(ShifaSpacing.Inset.Sm)
        }
    Row(
        modifier =
            modifier
                .defaultMinSize(minHeight = if (compact) ShifaSize.S40 else ShifaSize.ControlLg)
                .padding(padding),
        horizontalArrangement = Arrangement.spacedBy(ShifaSpacing.Gap.Sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            ShifaSpinner(color, Modifier.semantics { contentDescription = text })
        } else {
            icon?.let { Icon(painterResource(it), contentDescription = null, tint = color) }
        }
        val style = if (compact) ShifaTextStyles.buttonCompact() else MaterialTheme.typography.labelLarge
        // More lines break only between words: when a word is wider than the button ("Отметить" in a narrow cell), the
        // label is one line cut at its end instead, at that width and below.
        var oneLineUpTo by remember(text) { mutableStateOf<Int?>(null) }
        Text(
            text,
            style = style,
            color = color,
            // Two lines centre under each other; one line keeps the text as it always was.
            textAlign = if (maxLines > 1) TextAlign.Center else TextAlign.Unspecified,
            maxLines = if (oneLineUpTo != null) 1 else maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { r ->
                if (maxLines > 1) {
                    val width = r.layoutInput.constraints.maxWidth
                    val cut = oneLineUpTo
                    if (cut != null && width > cut) {
                        oneLineUpTo = null // wider now: try the lines again
                    } else if (cut == null && (0 until r.lineCount - 1).any { r.breaksInWord(it, text) }) {
                        oneLineUpTo = width
                    }
                }
            },
        )
    }
}

// Line [line] of this layout ends inside a word of [text] (the line breaker split a word too wide for the line).
private fun TextLayoutResult.breaksInWord(
    line: Int,
    text: String,
): Boolean {
    val end = getLineEnd(line)
    return end in 1 until text.length && !text[end - 1].isWhitespace() && !text[end].isWhitespace()
}
