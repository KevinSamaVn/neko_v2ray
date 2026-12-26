package com.v2ray.ang.ui.mobile.compose

import android.os.Build
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.gif.AnimatedImageDecoder
import coil3.gif.GifDecoder
import java.io.File

/** Shared by all screens, so that moving between them does not decode the picture again. */
@Volatile
private var loader: ImageLoader? = null

@Composable
private fun imageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember {
        loader ?: ImageLoader.Builder(context)
            .components {
                add(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) AnimatedImageDecoder.Factory() else GifDecoder.Factory())
            }
            .build()
            .also { loader = it }
    }
}

/** A picture in a file, no larger in memory than it is on the screen. GIFs and WebPs move. */
@Composable
fun FileImage(file: File, modifier: Modifier = Modifier) =
    AsyncImage(model = file, contentDescription = null, imageLoader = imageLoader(), contentScale = ContentScale.Crop, modifier = modifier)

/** The user's picture, filling the screen, under a veil of the page colour. GIFs and WebPs move. */
@Composable
fun AppBackgroundImage(file: File, veil: Color, dim: Float, modifier: Modifier = Modifier.fillMaxSize()) =
    FileImage(file, modifier.drawWithContent {
        drawContent()
        drawRect(veil, alpha = dim)
    })
