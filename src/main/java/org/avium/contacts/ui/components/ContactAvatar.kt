/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Velocity
import kotlin.math.exp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.avium.contacts.data.PhotoCache

/**
 * Multi-resolution layout metrics for narrow phones (<360dp), standard phones,
 * short/landscape/split-screen (<580dp height), foldables (>=600dp), and tablets (>=840dp).
 */
data class ContactsResponsiveSpec(
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val isNarrow: Boolean,
    val isCompactHeight: Boolean,
    val isExpanded: Boolean,
    val isLargeTablet: Boolean,
    val horizontalPadding: Dp,
)

@Composable
fun rememberContactsResponsiveSpec(): ContactsResponsiveSpec {
    val config = LocalConfiguration.current
    val widthDp = config.screenWidthDp
    val heightDp = config.screenHeightDp
    val isNarrow = widthDp < 360
    val isExpanded = widthDp >= 600
    val isLargeTablet = widthDp >= 840
    val isCompactHeight = heightDp < 580
    val horizontalPadding = when {
        isLargeTablet -> 28.dp
        isExpanded -> 24.dp
        isNarrow -> 12.dp
        else -> 16.dp
    }
    return ContactsResponsiveSpec(
        screenWidthDp = widthDp,
        screenHeightDp = heightDp,
        isNarrow = isNarrow,
        isCompactHeight = isCompactHeight,
        isExpanded = isExpanded,
        isLargeTablet = isLargeTablet,
        horizontalPadding = horizontalPadding,
    )
}

@Composable
fun expressiveContactAvatarShape(
    seed: String,
    hero: Boolean = false,
): Shape = CircleShape

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContactAvatar(
    contactId: Long?,
    displayName: String,
    photoUri: String? = null,
    photoBytes: ByteArray? = null,
    size: Dp = 44.dp,
    shape: Shape? = null,
    isHero: Boolean = false,
    preferHighRes: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val photoVersion by PhotoCache.version.collectAsState()
    val cacheKey = when {
        contactId != null -> if (preferHighRes) "high_$contactId" else "thumb_$contactId"
        !photoUri.isNullOrBlank() -> if (preferHighRes) "uri_high_$photoUri" else "uri_thumb_$photoUri"
        else -> null
    }

    val decodedInline = remember(photoBytes) {
        PhotoCache.decodePhotoBytes(photoBytes)
    }

    var loadedBitmap by remember(contactId, photoUri, preferHighRes, photoVersion) {
        mutableStateOf<Bitmap?>(cacheKey?.let { PhotoCache.getCached(it) })
    }

    LaunchedEffect(contactId, photoUri, preferHighRes, decodedInline, photoVersion) {
        if (decodedInline == null && contactId != null && (photoUri != null || preferHighRes)) {
            loadedBitmap = PhotoCache.loadContactPhoto(
                context = context,
                contactId = contactId,
                photoUri = photoUri,
                preferHighRes = preferHighRes,
            )
        } else if (decodedInline == null && contactId == null && !photoUri.isNullOrBlank()) {
            loadedBitmap = PhotoCache.loadPhotoFromUri(
                context = context,
                photoUri = photoUri,
                preferHighRes = preferHighRes,
            )
        } else if (decodedInline == null && photoUri == null && !preferHighRes) {
            loadedBitmap = null
        }
    }

    val bitmap = decodedInline ?: loadedBitmap
    val seed = displayName.ifBlank { contactId?.toString() ?: "" }
    val (bgStart, bgEnd, fgColor) = avatarMonetTone(seed)
    val resolvedShape = shape ?: expressiveContactAvatarShape(seed = seed, hero = isHero)
    val heroScale by animateFloatAsState(
        targetValue = if (isHero) 1f else 0.999f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "contact_avatar_hero_scale",
    )

    Box(
        modifier = modifier
            .size(size)
            .aspectRatio(1f)
            .graphicsLayer {
                if (isHero) {
                    scaleX = heroScale
                    scaleY = heroScale
                }
            }
            .clip(resolvedShape)
            .background(Brush.linearGradient(listOf(bgStart, bgEnd))),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = displayName.ifBlank { null },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val monogram = extractMonogram(displayName)
            if (monogram != null) {
                Text(
                    text = monogram,
                    color = fgColor,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = (size.value * 0.40f).sp,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(size * 0.52f),
                )
            }
        }
    }
}

private fun extractMonogram(name: String): String? {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return null
    val first = trimmed.first()
    return when {
        first.isLetter() -> first.uppercaseChar().toString()
        else -> null
    }
}

@Composable
private fun avatarMonetTone(seed: String): Triple<Color, Color, Color> {
    val cs = MaterialTheme.colorScheme
    val palettes = listOf(
        Triple(cs.primaryContainer, cs.primaryContainer.copy(alpha = 0.82f), cs.onPrimaryContainer),
        Triple(cs.secondaryContainer, cs.secondaryContainer.copy(alpha = 0.85f), cs.onSecondaryContainer),
        Triple(cs.tertiaryContainer, cs.tertiaryContainer.copy(alpha = 0.82f), cs.onTertiaryContainer),
        Triple(
            cs.primaryContainer.copy(alpha = 0.90f),
            cs.tertiaryContainer.copy(alpha = 0.90f),
            cs.onPrimaryContainer,
        ),
        Triple(
            cs.secondaryContainer.copy(alpha = 0.92f),
            cs.primaryContainer.copy(alpha = 0.88f),
            cs.onSecondaryContainer,
        ),
    )
    val index = (seed.hashCode() and Int.MAX_VALUE) % palettes.size
    return palettes[index]
}

/**
 * Material 3 Expressive segmented list item corner geometry.
 * Outer ends of a section use generous 24dp corners; adjacent items inside a group
 * share tight 6dp inner corners separated by a 2dp gap.
 */
fun md3eSegmentedShape(
    index: Int,
    count: Int,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
): RoundedCornerShape {
    val safeOuter = outerRadius.coerceAtLeast(0.dp)
    val safeInner = innerRadius.coerceAtLeast(0.dp)
    if (count <= 1) return RoundedCornerShape(safeOuter)
    return when (index) {
        0 -> RoundedCornerShape(
            topStart = safeOuter,
            topEnd = safeOuter,
            bottomStart = safeInner,
            bottomEnd = safeInner,
        )
        count - 1 -> RoundedCornerShape(
            topStart = safeInner,
            topEnd = safeInner,
            bottomStart = safeOuter,
            bottomEnd = safeOuter,
        )
        else -> RoundedCornerShape(safeInner)
    }
}

/**
 * Material 3 Expressive segmented list card with dynamic corner morphing on press,
 * subtle spring scale feedback (0.985f), bounded ripple, and crisp haptic response.
 * When both [onClick] and [onLongClick] are null, renders a non-interactive segmented
 * container suitable for grouped form fields.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveSegmentedItemSurface(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    outerRadius: Dp = 24.dp,
    innerRadius: Dp = 6.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    hapticEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val safeCount = count.coerceAtLeast(1)
    val safeIndex = index.coerceIn(0, safeCount - 1)
    val segmentedShapes = ListItemDefaults.segmentedShapes(
        index = safeIndex,
        count = safeCount,
    )
    val interactive = onClick != null || onLongClick != null
    if (!interactive) {
        Surface(
            shape = segmentedShapes.shape,
            color = containerColor,
            contentColor = contentColor,
            modifier = modifier.fillMaxWidth(),
            content = content,
        )
        return
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val pressScale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.985f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "md3e_seg_scale",
    )

    val activeShape = if (isPressed && enabled) {
        segmentedShapes.pressedShape
    } else {
        segmentedShapes.shape
    }

    Surface(
        shape = activeShape,
        color = containerColor,
        contentColor = contentColor,
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = ripple(bounded = true),
                    onClick = {
                        if (hapticEnabled && onClick != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onClick?.invoke()
                    },
                    onLongClick = if (onLongClick != null) {
                        {
                            if (hapticEnabled) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                            onLongClick()
                        }
                    } else {
                        null
                    },
                ),
        ) {
            content()
        }
    }
}

/**
 * Reusable MD3E tactile surface with spring press scale, unclipped shadow layer,
 * and crisp haptic feedback.
 */
@Composable
fun ExpressivePressSurface(
    onClick: () -> Unit,
    shape: Shape,
    color: Color,
    modifier: Modifier = Modifier,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    pressedScale: Float = 0.95f,
    tonalElevation: Dp = 0.dp,
    shadowElevation: Dp = 0.dp,
    border: BorderStroke? = null,
    hapticType: HapticFeedbackType? = HapticFeedbackType.TextHandleMove,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 560f),
        label = "expressive_press_scale",
    )

    Surface(
        onClick = {
            if (hapticType != null) {
                haptic.performHapticFeedback(hapticType)
            }
            onClick()
        },
        enabled = enabled,
        interactionSource = interactionSource,
        shape = shape,
        color = color,
        contentColor = contentColor,
        tonalElevation = tonalElevation,
        shadowElevation = shadowElevation,
        border = border,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            clip = false
        },
        content = content,
    )
}

/**
 * Expressive circular action button that morphs into a squircle with spring press scale,
 * bounded ripple, and crisp haptic feedback. Enforces 1:1 aspect ratio so narrow screens
 * can never squish the circle into an oval.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveCircleIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    pressedScale: Float = 0.88f,
    pressedCorner: Dp = 12.dp,
    hapticType: HapticFeedbackType? = HapticFeedbackType.TextHandleMove,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) pressedScale else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "circle_btn_scale",
    )

    FilledIconButton(
        onClick = {
            if (hapticType != null) {
                haptic.performHapticFeedback(hapticType)
            }
            onClick()
        },
        shapes = IconButtonDefaults.shapes(
            shape = CircleShape,
            pressedShape = RoundedCornerShape(pressedCorner.coerceAtLeast(0.dp)),
        ),
        enabled = enabled,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = containerColor,
            contentColor = contentColor,
            disabledContainerColor = containerColor,
            disabledContentColor = contentColor,
        ),
        interactionSource = interactionSource,
        modifier = modifier
            .size(size)
            .aspectRatio(1f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                clip = false
            },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize),
        )
    }
}

private enum class AviumPtrPhase {
    IDLE,
    PULLING,
    READY,
    REFRESHING,
    DONE,
}

/**
 * Custom MD3E elastic pull-to-refresh container with rubber-band resistance,
 * content displacement, threshold haptic detent, official ContainedLoadingIndicator
 * morphing, and brief completion confirmation before spring-back.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AviumPullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val motionScheme = MaterialTheme.motionScheme

    val triggerPx = with(density) { 74.dp.toPx() }
    val maxPullPx = with(density) { 124.dp.toPx() }
    val restingPx = with(density) { 64.dp.toPx() }

    val latestEnabled by rememberUpdatedState(enabled)
    val latestOnRefresh by rememberUpdatedState(onRefresh)
    val latestIsRefreshing by rememberUpdatedState(isRefreshing)

    val offsetAnim = remember { Animatable(0f) }
    var rawPullPx by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableStateOf(AviumPtrPhase.IDLE) }

    fun rubberBand(raw: Float): Float {
        if (raw <= 0f) return 0f
        return (maxPullPx * (1.0 - exp((-raw / (maxPullPx * 1.35f)).toDouble()))).toFloat()
    }

    LaunchedEffect(phase) {
        when (phase) {
            AviumPtrPhase.REFRESHING -> {
                val startedAt = SystemClock.uptimeMillis()
                val minVisualMs = 460L
                // Give ViewModel a short grace window to flip isRefreshing -> true, then wait for completion.
                delay(140L)
                if (latestIsRefreshing) {
                    withTimeoutOrNull(3500L) {
                        snapshotFlow { latestIsRefreshing }.first { !it }
                    }
                }
                val remaining = (minVisualMs - (SystemClock.uptimeMillis() - startedAt)).coerceAtLeast(0L)
                if (remaining > 0L) delay(remaining)
                phase = AviumPtrPhase.DONE
            }
            AviumPtrPhase.DONE -> {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                delay(420L)
                rawPullPx = 0f
                offsetAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = motionScheme.defaultSpatialSpec(),
                )
                phase = AviumPtrPhase.IDLE
            }
            else -> Unit
        }
    }

    val nestedScrollConnection = remember(triggerPx, maxPullPx, restingPx, motionScheme) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!latestEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                if ((phase == AviumPtrPhase.PULLING || phase == AviumPtrPhase.READY) && available.y < 0f && rawPullPx > 0f) {
                    val prevVisual = offsetAnim.value
                    rawPullPx = (rawPullPx + available.y).coerceAtLeast(0f)
                    val newVisual = rubberBand(rawPullPx)
                    scope.launch { offsetAnim.snapTo(newVisual) }
                    if (newVisual <= 0.5f) {
                        phase = AviumPtrPhase.IDLE
                    } else if (newVisual < triggerPx && phase == AviumPtrPhase.READY) {
                        phase = AviumPtrPhase.PULLING
                    }
                    return Offset(0f, (newVisual - prevVisual).coerceAtLeast(available.y))
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!latestEnabled || source != NestedScrollSource.UserInput) return Offset.Zero
                if (phase == AviumPtrPhase.REFRESHING || phase == AviumPtrPhase.DONE) return Offset.Zero
                if (available.y > 0f) {
                    rawPullPx = (rawPullPx + available.y).coerceAtMost(maxPullPx * 5f)
                    val newVisual = rubberBand(rawPullPx)
                    scope.launch { offsetAnim.snapTo(newVisual) }
                    if (newVisual >= triggerPx) {
                        if (phase != AviumPtrPhase.READY) {
                            phase = AviumPtrPhase.READY
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                    } else if (newVisual > 1f) {
                        phase = AviumPtrPhase.PULLING
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!latestEnabled) return Velocity.Zero
                return when (phase) {
                    AviumPtrPhase.READY -> {
                        phase = AviumPtrPhase.REFRESHING
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestOnRefresh()
                        scope.launch {
                            offsetAnim.animateTo(
                                targetValue = restingPx,
                                animationSpec = motionScheme.fastSpatialSpec(),
                            )
                        }
                        Velocity(0f, available.y)
                    }
                    AviumPtrPhase.PULLING -> {
                        rawPullPx = 0f
                        phase = AviumPtrPhase.IDLE
                        scope.launch {
                            offsetAnim.animateTo(
                                targetValue = 0f,
                                animationSpec = motionScheme.defaultSpatialSpec(),
                            )
                        }
                        Velocity(0f, available.y)
                    }
                    else -> Velocity.Zero
                }
            }
        }
    }

    val currentOffset = offsetAnim.value
    val pullProgress = (currentOffset / triggerPx).coerceIn(0f, 1f)
    val pillScale by animateFloatAsState(
        targetValue = when (phase) {
            AviumPtrPhase.READY -> 1.06f
            AviumPtrPhase.DONE -> 1.03f
            else -> 1f
        },
        animationSpec = motionScheme.fastSpatialSpec(),
        label = "avium_ptr_pill_scale",
    )
    val pillBg by animateColorAsState(
        targetValue = when (phase) {
            AviumPtrPhase.READY -> MaterialTheme.colorScheme.primaryContainer
            AviumPtrPhase.REFRESHING -> MaterialTheme.colorScheme.secondaryContainer
            AviumPtrPhase.DONE -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "avium_ptr_pill_bg",
    )
    val pillFg by animateColorAsState(
        targetValue = when (phase) {
            AviumPtrPhase.READY -> MaterialTheme.colorScheme.onPrimaryContainer
            AviumPtrPhase.REFRESHING -> MaterialTheme.colorScheme.onSecondaryContainer
            AviumPtrPhase.DONE -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "avium_ptr_pill_fg",
    )

    Box(
        modifier = modifier
            .clipToBounds()
            .nestedScroll(nestedScrollConnection),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = currentOffset
                },
            content = content,
        )

        if (currentOffset > 2f || phase == AviumPtrPhase.REFRESHING || phase == AviumPtrPhase.DONE) {
            val revealAlpha = (currentOffset / (triggerPx * 0.42f)).coerceIn(0f, 1f)
            val revealScale = (0.72f + 0.28f * revealAlpha) * pillScale
            Surface(
                shape = CircleShape,
                color = pillBg,
                contentColor = pillFg,
                tonalElevation = 3.dp,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        val centerY = (currentOffset - size.height) * 0.5f
                        translationY = centerY.coerceAtLeast(with(density) { 6.dp.toPx() })
                        alpha = revealAlpha
                        scaleX = revealScale
                        scaleY = revealScale
                    },
            ) {
                Row(
                    modifier = Modifier.padding(start = 6.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    when (phase) {
                        AviumPtrPhase.REFRESHING -> {
                            ContainedLoadingIndicator(
                                modifier = Modifier.size(28.dp),
                                containerColor = pillFg.copy(alpha = 0.14f),
                                indicatorColor = pillFg,
                            )
                        }
                        AviumPtrPhase.DONE -> {
                            Box(
                                modifier = Modifier.size(28.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = pillFg,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                        else -> {
                            ContainedLoadingIndicator(
                                progress = { pullProgress },
                                modifier = Modifier.size(28.dp),
                                containerColor = pillFg.copy(alpha = 0.12f),
                                indicatorColor = pillFg,
                            )
                        }
                    }

                    AnimatedContent(
                        targetState = phase,
                        transitionSpec = {
                            (fadeIn() + scaleIn(initialScale = 0.94f)) togetherWith
                                (fadeOut() + scaleOut(targetScale = 0.94f))
                        },
                        label = "avium_ptr_label",
                    ) { curPhase ->
                        val labelRes = when (curPhase) {
                            AviumPtrPhase.READY -> org.avium.contacts.R.string.avium_ptr_release
                            AviumPtrPhase.REFRESHING -> org.avium.contacts.R.string.avium_ptr_refreshing
                            AviumPtrPhase.DONE -> org.avium.contacts.R.string.avium_ptr_done
                            else -> org.avium.contacts.R.string.avium_ptr_pull
                        }
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (curPhase == AviumPtrPhase.READY || curPhase == AviumPtrPhase.DONE) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Medium
                                },
                            ),
                            color = pillFg,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}
