/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.avium.contacts.data.PhotoCache

@Composable
fun ContactAvatar(
    contactId: Long?,
    displayName: String,
    photoUri: String? = null,
    photoBytes: ByteArray? = null,
    size: Dp = 44.dp,
    shape: Shape = CircleShape,
    preferHighRes: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cacheKey = if (contactId != null) {
        if (preferHighRes) "high_$contactId" else "thumb_$contactId"
    } else {
        null
    }

    val decodedInline = remember(photoBytes) {
        PhotoCache.decodePhotoBytes(photoBytes)
    }

    var loadedBitmap by remember(contactId, photoUri, preferHighRes) {
        mutableStateOf<Bitmap?>(cacheKey?.let { PhotoCache.getCached(it) })
    }

    LaunchedEffect(contactId, photoUri, preferHighRes, decodedInline) {
        if (decodedInline == null && contactId != null && (photoUri != null || preferHighRes)) {
            loadedBitmap = PhotoCache.loadContactPhoto(
                context = context,
                contactId = contactId,
                photoUri = photoUri,
                preferHighRes = preferHighRes,
            )
        }
    }

    val bitmap = decodedInline ?: loadedBitmap
    val (bgStart, bgEnd, fgColor) = avatarMonetTone(displayName.ifBlank { contactId?.toString() ?: "" })

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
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
