package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LocalImageThumbnail(
    filePath: String?,
    uri: Uri? = null,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    maxDimensionPx: Int = 420
) {
    val context = LocalContext.current
    val bitmapState = produceState<ImageBitmap?>(initialValue = null, key1 = filePath, key2 = uri) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(
                openStream = {
                    when {
                        !filePath.isNullOrBlank() -> {
                            val file = File(filePath)
                            if (file.exists()) file.inputStream() else null
                        }
                        uri != null -> context.contentResolver.openInputStream(uri)
                        else -> null
                    }
                },
                maxDimensionPx = maxDimensionPx
            )?.asImageBitmap()
        }
    }

    bitmapState.value?.let { img ->
        Image(
            bitmap = img,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

private fun decodeSampledBitmap(
    openStream: () -> java.io.InputStream?,
    maxDimensionPx: Int
): Bitmap? {
    return try {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, boundsOpts) } ?: return null
        val width = boundsOpts.outWidth
        val height = boundsOpts.outHeight
        if (width <= 0 || height <= 0) return null

        var sampleSize = 1
        while (width / sampleSize > maxDimensionPx || height / sampleSize > maxDimensionPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    } catch (_: Exception) {
        null
    }
}
