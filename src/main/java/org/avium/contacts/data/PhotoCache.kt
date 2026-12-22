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
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

object PhotoCache {

    private const val TAG = "PhotoCache"
    private const val MAX_CACHE_KB = 8 * 1024 // 8 MB
    private const val MAX_PHOTO_DIMENSION = 720
    private const val JPEG_QUALITY = 85
    private const val MAX_BINDER_PHOTO_BYTES = 256 * 1024 // Safe margin well below 1MB Binder limit

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return max(1, value.byteCount / 1024)
        }
    }

    fun getCached(key: String): Bitmap? = cache.get(key)

    fun invalidate(contactId: Long) {
        cache.remove("thumb_$contactId")
        cache.remove("high_$contactId")
        _version.update { it + 1L }
    }

    fun invalidateUri(photoUri: String?) {
        if (photoUri.isNullOrBlank()) return
        cache.remove("uri_thumb_$photoUri")
        cache.remove("uri_high_$photoUri")
        _version.update { it + 1L }
    }

    fun clearAll() {
        cache.evictAll()
        _version.update { it + 1L }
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

    suspend fun loadPhotoFromUri(
        context: Context,
        photoUri: String,
        preferHighRes: Boolean = false,
    ): Bitmap? = withContext(Dispatchers.IO) {
        if (photoUri.isBlank()) return@withContext null
        val cacheKey = if (preferHighRes) "uri_high_$photoUri" else "uri_thumb_$photoUri"
        cache.get(cacheKey)?.let { return@withContext it }

        val targetPx = if (preferHighRes) 480 else 192
        val decoded = runCatching {
            context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { stream ->
                decodeScaledBytes(stream.readBytes(), targetPx)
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
                val decoded = decodeUriWithImageDecoder(context, uri, MAX_PHOTO_DIMENSION)
                    ?: decodeUriWithBitmapFactory(context, uri, MAX_PHOTO_DIMENSION)
                    ?: return@runCatching null
                try {
                    val square = centerCropSquare(decoded, MAX_PHOTO_DIMENSION)
                    try {
                        compressBitmapToBinderSafeJpeg(square)
                    } finally {
                        if (square !== decoded) {
                            square.recycle()
                        }
                    }
                } finally {
                    decoded.recycle()
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed to compress contact photo from $uri", err)
            }.getOrNull()
        }

    fun ensureBinderSafePhotoBytes(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty()) return null
        if (bytes.size <= MAX_BINDER_PHOTO_BYTES) return bytes
        return runCatching {
            val bitmap = decodeScaledBytes(bytes, MAX_PHOTO_DIMENSION) ?: return@runCatching null
            try {
                val oriented = applyExifOrientation(bitmap, bytes)
                try {
                    val square = centerCropSquare(oriented, MAX_PHOTO_DIMENSION)
                    try {
                        compressBitmapToBinderSafeJpeg(square)
                    } finally {
                        if (square !== oriented) square.recycle()
                    }
                } finally {
                    if (oriented !== bitmap) oriented.recycle()
                }
            } finally {
                bitmap.recycle()
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed to shrink oversized contact photo (${bytes.size} bytes)", err)
        }.getOrNull()
    }

    private fun decodeUriWithImageDecoder(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                if (width > 0 && height > 0) {
                    val maxSide = max(width, height)
                    val targetLimit = maxDim * 2
                    if (maxSide > targetLimit) {
                        val scale = targetLimit.toFloat() / maxSide.toFloat()
                        val targetW = max(1, (width * scale).toInt())
                        val targetH = max(1, (height * scale).toInt())
                        decoder.setTargetSize(targetW, targetH)
                    }
                }
            }
        }.getOrNull()
    }

    private fun decodeUriWithBitmapFactory(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return null
        val decoded = decodeScaledBytes(rawBytes, maxDim) ?: return null
        val oriented = applyExifOrientation(decoded, rawBytes)
        if (oriented !== decoded) {
            decoded.recycle()
        }
        return oriented
    }

    private fun applyExifOrientation(bitmap: Bitmap, rawBytes: ByteArray): Bitmap {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    private fun compressBitmapToBinderSafeJpeg(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        var quality = JPEG_QUALITY
        while (quality >= 40) {
            out.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= MAX_BINDER_PHOTO_BYTES) {
                return out.toByteArray()
            }
            quality -= 15
        }
        return out.toByteArray()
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
