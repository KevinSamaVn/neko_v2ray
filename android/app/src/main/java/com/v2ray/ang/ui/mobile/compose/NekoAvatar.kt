package com.v2ray.ang.ui.mobile.compose

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.handler.NekoCat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** The avatar of the account as on the website: the picture the user chose there, or else their pixel cat. */
@Composable
fun NekoAvatar(state: NekoAccount.State?, size: Dp, modifier: Modifier = Modifier) {
    val pixel = LocalPixelColors.current
    val avatar = state?.avatar
    val image by produceState<Pair<ImageBitmap, Boolean>?>(null, avatar) {
        value = withContext(Dispatchers.IO) {
            avatar?.file?.let(::readPicture)?.let { it.asImageBitmap() to true }
                ?: avatar?.let { Bitmap.createBitmap(NekoCat.draw(it.seed), NekoCat.WIDTH, NekoCat.HEIGHT, Bitmap.Config.ARGB_8888).asImageBitmap() to false }
        }
    }
    Box(
        modifier
            .size(size)
            .background(if (state?.ended == false) pixel.mint else pixel.gold)
            .border(pixelBorder()),
        contentAlignment = Alignment.Center
    ) {
        val (bitmap, isPicture) = image ?: return@Box Icon(
            painterResource(R.drawable.ic_account_24dp), null, Modifier.size(size * 0.6f), tint = pixel.onAccent
        )
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            filterQuality = if (isPicture) FilterQuality.Medium else FilterQuality.None
        )
    }
}

private const val PICTURE_SIDE = 256

/** Not larger than needed: a photo of 4000 pixels would take 60 MB. */
private fun readPicture(file: File): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val side = minOf(bounds.outWidth, bounds.outHeight)
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = (side / PICTURE_SIDE).coerceAtLeast(1).takeHighestOneBit() })
}.getOrNull()
