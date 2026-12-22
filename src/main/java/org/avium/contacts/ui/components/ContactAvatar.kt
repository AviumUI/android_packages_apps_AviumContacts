/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.components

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
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun expressiveContactAvatarShape(
    seed: String,
    hero: Boolean = false,
): Shape {
    if (hero) {
        return MaterialShapes.Cookie9Sided.toShape()
    }
    val polygons = listOf(
        MaterialShapes.Cookie7Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Sunny,
        MaterialShapes.SoftBurst,
        MaterialShapes.Flower,
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Oval,
        MaterialShapes.Pill,
    )
    val index = (seed.hashCode() and Int.MAX_VALUE) % polygons.size
    return polygons[index].toShape()
}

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
