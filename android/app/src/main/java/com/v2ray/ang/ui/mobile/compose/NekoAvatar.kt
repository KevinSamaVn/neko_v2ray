package com.v2ray.ang.ui.mobile.compose

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.v2ray.ang.R
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.handler.NekoCat

fun catPicture(seed: String): Bitmap = Bitmap.createBitmap(NekoCat.draw(seed), NekoCat.WIDTH, NekoCat.HEIGHT, Bitmap.Config.ARGB_8888)

/** The avatar of the account as on the website: the picture the user chose there, or else their pixel cat. */
@Composable
fun NekoAvatar(avatar: NekoAccount.Avatar?, size: Dp, modifier: Modifier = Modifier) {
    val pixel = LocalPixelColors.current
    Box(
        modifier
            .size(size)
            .background(if (avatar != null) pixel.mint else pixel.gold)
            .border(pixelBorder()),
        contentAlignment = Alignment.Center
    ) {
        when {
            avatar == null -> Icon(painterResource(R.drawable.ic_account_24dp), null, Modifier.size(size * 0.6f), tint = pixel.onAccent)
            avatar.file != null -> FileImage(avatar.file, Modifier.fillMaxSize())
            else -> Image(
                bitmap = remember(avatar.seed) { catPicture(avatar.seed).asImageBitmap() },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.None
            )
        }
    }
}
