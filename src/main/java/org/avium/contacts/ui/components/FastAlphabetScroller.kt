/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun FastAlphabetScroller(
    letters: List<String>,
    activeLetter: String?,
    onSelectLetter: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (letters.size <= 1) return

    val spec = rememberContactsResponsiveSpec()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val currentOnSelectLetter by rememberUpdatedState(onSelectLetter)
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    var dragYOffsetPx by remember { mutableFloatStateOf(0f) }
    var draggingLetter by remember { mutableStateOf<String?>(null) }
    var lastDisplayedLetter by remember { mutableStateOf("") }
    if (draggingLetter != null) {
        lastDisplayedLetter = draggingLetter.orEmpty()
    }

    val railWidth = if (spec.isNarrow) 22.dp else 24.dp
    val pillWidth = if (spec.isNarrow) 16.dp else 18.dp
    val bubbleSize = if (spec.isNarrow || spec.isCompactHeight) 48.dp else 56.dp
    val bubbleHalfPx = with(density) { (bubbleSize / 2).toPx() }
    val halfTrack = (trackHeightPx / 2f).coerceAtLeast(1f)
    val maxBubbleShift = (halfTrack - bubbleHalfPx).coerceAtLeast(0f)
    val bubbleTranslationY = (dragYOffsetPx - halfTrack).coerceIn(-maxBubbleShift, maxBubbleShift)

    val railColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (draggingLetter != null) 0.94f else 0.58f,
        ),
        animationSpec = tween(160),
        label = "scroller_rail_color",
    )

    fun letterAtOffset(yPx: Float): String {
        val fraction = (yPx / trackHeightPx.coerceAtLeast(1f)).coerceIn(0f, 0.999f)
        val idx = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[idx]
    }

    Row(
        modifier = modifier.graphicsLayer { clip = false },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (spec.isNarrow) 4.dp else 8.dp),
    ) {
        // Floating expressive letter bubble while dragging (headroom padding prevents shadow clip)
        AnimatedVisibility(
            visible = draggingLetter != null,
            enter = fadeIn(tween(140)) + scaleIn(
                initialScale = 0.72f,
                animationSpec = spring(dampingRatio = 0.64f, stiffness = 520f),
            ),
            exit = fadeOut(tween(130)) + scaleOut(
                targetScale = 0.76f,
                animationSpec = tween(130),
            ),
            modifier = Modifier.graphicsLayer {
                translationY = bubbleTranslationY
                clip = false
            },
        ) {
            Box(
                modifier = Modifier
                    .padding(10.dp)
                    .graphicsLayer { clip = false },
            ) {
                Surface(
                    shape = RoundedCornerShape(
                        topStart = bubbleSize / 2,
                        topEnd = bubbleSize / 2,
                        bottomStart = bubbleSize / 2,
                        bottomEnd = 8.dp,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(bubbleSize),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = lastDisplayedLetter,
                            transitionSpec = {
                                (fadeIn(tween(90)) + scaleIn(
                                    initialScale = 0.82f,
                                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 620f),
                                )) togetherWith fadeOut(tween(70))
                            },
                            label = "scroller_bubble_letter",
                        ) { letter ->
                            Text(
                                text = letter,
                                color = MaterialTheme.colorScheme.onPrimary,
                                style = if (spec.isNarrow || spec.isCompactHeight) {
                                    MaterialTheme.typography.titleLarge
                                } else {
                                    MaterialTheme.typography.headlineSmall
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }

        // Right-edge compact vertical pill rail
        Column(
            modifier = Modifier
                .systemGestureExclusion()
                .width(railWidth)
                .background(
                    color = railColor,
                    shape = RoundedCornerShape(14.dp),
                )
                .padding(vertical = if (spec.isCompactHeight) 4.dp else 6.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(letters) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        try {
                            dragYOffsetPx = down.position.y.coerceIn(0f, trackHeightPx)
                            var lastPicked = letterAtOffset(down.position.y)
                            draggingLetter = lastPicked
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            currentOnSelectLetter(lastPicked)

                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!change.pressed) {
                                    break
                                }
                                change.consume()
                                dragYOffsetPx = change.position.y.coerceIn(0f, trackHeightPx)
                                val picked = letterAtOffset(change.position.y)
                                if (picked != lastPicked) {
                                    lastPicked = picked
                                    draggingLetter = picked
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    currentOnSelectLetter(picked)
                                }
                            }
                        } finally {
                            draggingLetter = null
                        }
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (spec.isCompactHeight) 0.dp else 1.dp),
        ) {
            val compactFont = when {
                spec.isCompactHeight -> 8.sp
                letters.size > 22 -> 9.sp
                else -> 10.sp
            }
            val compactLineHeight = when {
                spec.isCompactHeight -> 9.sp
                letters.size > 22 -> 10.sp
                else -> 11.sp
            }
            val minItemH = if (spec.isCompactHeight) 9.dp else 12.dp
            val maxItemH = if (spec.isCompactHeight) 14.dp else 18.dp
            letters.forEach { letter ->
                val isHighlighted = letter == (draggingLetter ?: activeLetter)
                val pillColor by animateColorAsState(
                    targetValue = if (isHighlighted) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                    },
                    animationSpec = tween(130),
                    label = "scroller_letter_bg",
                )
                val letterScale by animateFloatAsState(
                    targetValue = if (isHighlighted) 1.14f else 1f,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = 560f),
                    label = "scroller_letter_scale",
                )
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .width(pillWidth)
                        .heightIn(min = minItemH, max = maxItemH)
                        .graphicsLayer {
                            scaleX = letterScale
                            scaleY = letterScale
                        }
                        .background(
                            color = pillColor,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter,
                        fontSize = compactFont,
                        lineHeight = compactLineHeight,
                        fontWeight = if (isHighlighted) FontWeight.Bold else FontWeight.Medium,
                        color = if (isHighlighted) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}
