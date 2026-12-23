package com.music.bitchord.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Scale
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import com.music.bitchord.data.model.NOTIFICATION_ART_PX
import com.music.bitchord.data.model.artworkAt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.future

@UnstableApi
internal class CoilBitmapLoader(
    context: Context,
    private val scope: CoroutineScope,
) : BitmapLoader {
    private val appContext = context.applicationContext

    override fun supportsMimeType(mimeType: String): Boolean =
        mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> =
        scope.future(Dispatchers.IO) {
            BitmapFactory.decodeByteArray(data, 0, data.size)
                ?: throw IllegalArgumentException("Could not decode image bitmap")
        }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> =
        scope.future(Dispatchers.IO) {
            val raw = uri.toString()
            val resolved = CarArtwork.original(raw)
            val sized = resolved.artworkAt(NOTIFICATION_ART_PX) ?: resolved
            val candidates = listOf(sized, resolved, raw).distinct()
            for (candidate in candidates) {
                val request = ImageRequest.Builder(appContext)
                    .data(candidate)
                    .size(NOTIFICATION_ART_PX)
                    .scale(Scale.FILL)
                    .allowHardware(false)
                    .build()
                val bitmap = (SingletonImageLoader.get(appContext).execute(request) as? SuccessResult)
                    ?.image
                    ?.toBitmap()
                    ?: continue
                val (x, y, side) = CarArtwork.squareCrop(bitmap.width, bitmap.height, candidate)
                val squared = if (side == bitmap.width && side == bitmap.height) {
                    bitmap
                } else {
                    Bitmap.createBitmap(bitmap, x, y, side, side)
                }
                return@future if (squared.config == Bitmap.Config.HARDWARE) {
                    squared.copy(Bitmap.Config.ARGB_8888, false)
                } else {
                    squared
                }
            }
            throw IllegalStateException("Failed to load artwork bitmap for $uri")
        }
}
