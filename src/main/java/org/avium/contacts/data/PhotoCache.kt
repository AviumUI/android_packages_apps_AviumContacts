/*
 * Copyright (C) 2026 The AviumUI Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.avium.contacts.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.ContactsContract
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

object PhotoCache {

    private const val MAX_CACHE_KB = 8 * 1024 // 8 MB
    private const val MAX_PHOTO_DIMENSION = 720
    private const val JPEG_QUALITY = 85

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return max(1, value.byteCount / 1024)
        }
    }

    fun getCached(key: String): Bitmap? = cache.get(key)

    fun invalidate(contactId: Long) {
        cache.remove("thumb_$contactId")
        cache.remove("high_$contactId")
    }

    fun clearAll() {
        cache.evictAll()
    }

    suspend fun loadContactPhoto(
        context: Context,
        contactId: Long,
        photoUri: String?,
        preferHighRes: Boolean = false,
    ): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = if (preferHighRes) "high_$contactId" else "thumb_$contactId"
        cache.get(cacheKey)?.let { return@withContext it }

        val targetPx = if (preferHighRes) 480 else 192
        val decoded = runCatching {
            val contactUri = ContentUris.withAppendedId(
                ContactsContract.Contacts.CONTENT_URI,
                contactId,
            )
            ContactsContract.Contacts.openContactPhotoInputStream(
                context.contentResolver,
                contactUri,
                preferHighRes,
            )?.use { stream ->
                decodeScaledBytes(stream.readBytes(), targetPx)
            } ?: photoUri?.let { uriStr ->
                context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { stream ->
                    decodeScaledBytes(stream.readBytes(), targetPx)
                }
            }
        }.getOrNull()

        if (decoded != null) {
            cache.put(cacheKey, decoded)
        }
        decoded
    }

    fun decodePhotoBytes(bytes: ByteArray?, maxPx: Int = 480): Bitmap? {
        if (bytes == null || bytes.isEmpty()) return null
        return runCatching { decodeScaledBytes(bytes, maxPx) }.getOrNull()
    }

    suspend fun compressUriForContactPhoto(context: Context, uri: Uri): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@runCatching null
                val bitmap = decodeScaledBytes(rawBytes, MAX_PHOTO_DIMENSION)
                    ?: return@runCatching null
                val square = centerCropSquare(bitmap, MAX_PHOTO_DIMENSION)
                val out = ByteArrayOutputStream()
                square.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                if (square !== bitmap) {
                    square.recycle()
                }
                bitmap.recycle()
                out.toByteArray()
            }.getOrNull()
        }

    private fun decodeScaledBytes(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDim * 2 ||
            bounds.outHeight / sampleSize > maxDim * 2
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }

    private fun centerCropSquare(src: Bitmap, maxDim: Int): Bitmap {
        val side = min(src.width, src.height)
        val xOffset = (src.width - side) / 2
        val yOffset = (src.height - side) / 2
        val scale = if (side > maxDim) maxDim.toFloat() / side.toFloat() else 1f
        val matrix = Matrix().apply {
            if (scale < 1f) postScale(scale, scale)
        }
        return Bitmap.createBitmap(src, xOffset, yOffset, side, side, matrix, true)
    }
}
