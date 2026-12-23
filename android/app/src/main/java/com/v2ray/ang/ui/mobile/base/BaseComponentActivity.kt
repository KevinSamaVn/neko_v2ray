package com.v2ray.ang.ui.mobile.base

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.Composable
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.SoundFx
import com.v2ray.ang.ui.mobile.compose.AppTheme

abstract class BaseComponentActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLocaleManager.onActivityCreated(this)
        enableEdgeToEdge()
        SoundFx.prepare(this)
        setContent {
            AppTheme {
                ScreenContent()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        SoundFx.inFront = true
    }

    override fun onPause() {
        SoundFx.inFront = false
        super.onPause()
    }

    @Composable
    protected abstract fun ScreenContent()
}