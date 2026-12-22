/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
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

    val haptics = LocalHapticFeedback.current
    val currentOnSelectLetter by rememberUpdatedState(onSelectLetter)
    var trackHeightPx by remember { mutableFloatStateOf(1f) }
    var draggingLetter by remember { mutableStateOf<String?>(null) }

    fun letterAtOffset(yPx: Float): String {
        val fraction = (yPx / trackHeightPx.coerceAtLeast(1f)).coerceIn(0f, 0.999f)
        val idx = (fraction * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[idx]
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Floating expressive letter bubble while dragging
        AnimatedVisibility(
            visible = draggingLetter != null,
            enter = fadeIn() + scaleIn(initialScale = 0.75f),
            exit = fadeOut() + scaleOut(targetScale = 0.75f),
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 28.dp,
                    topEnd = 28.dp,
                    bottomStart = 28.dp,
                    bottomEnd = 8.dp,
                ),
                color = MaterialTheme.colorScheme.primary,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = draggingLetter.orEmpty(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Right-edge compact vertical pill rail
        Column(
            modifier = Modifier
                .width(24.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                        alpha = if (draggingLetter != null) 0.92f else 0.55f,
                    ),
                    shape = RoundedCornerShape(14.dp),
                )
                .padding(vertical = 6.dp)
                .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                .pointerInput(letters) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        try {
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
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            letters.forEach { letter ->
                val isHighlighted = letter == (draggingLetter ?: activeLetter)
                Box(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .size(18.dp)
                        .background(
                            color = if (isHighlighted) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                            },
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter,
                        fontSize = 10.sp,
                        lineHeight = 11.sp,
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
