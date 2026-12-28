package com.v2ray.ang.ui.mobile.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.Terms
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.LocalPixelColors
import com.v2ray.ang.ui.mobile.compose.PixelButton
import com.v2ray.ang.ui.mobile.compose.PixelCard
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar
import kotlinx.coroutines.flow.first

/** The policy and terms by themselves, to read them again or to change the answer. */
class TermsActivity : BaseComponentActivity() {
    @Composable
    override fun ScreenContent() {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            topBar = { AppTopBar(title = stringResource(R.string.terms_title), onBackClick = ::finish) }
        ) { innerPadding ->
            TermsPane(Modifier.padding(innerPadding).navigationBarsPadding()) { accepted ->
                Terms.answer(accepted)
                val selected = MmkvManager.getSelectServer()
                if (!accepted && selected != null && CoreConfigManager.needsTerms(this, selected)) LauncherManager.stopService(this)
                finish()
            }
        }
    }
}

/** The whole text. The two answers open only after its end was on the screen. */
@Composable
fun TermsPane(modifier: Modifier = Modifier, onAnswer: (Boolean) -> Unit) {
    val scroll = rememberScrollState()
    var isRead by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Before it is measured, the height is given as the largest number there is.
        snapshotFlow { scroll.viewportSize > 0 && scroll.maxValue != Int.MAX_VALUE && scroll.value >= scroll.maxValue - 8 }.first { it }
        isRead = true
    }
    Column(modifier.fillMaxSize()) {
        PixelCard(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.terms_text),
                Modifier
                    .fillMaxSize()
                    .verticalScrollbar(scroll)
                    .verticalScroll(scroll)
                    .padding(12.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }
        Text(
            stringResource(
                when {
                    !isRead -> R.string.terms_scroll
                    Terms.answer == Terms.Answer.YES -> R.string.terms_accepted
                    Terms.answer == Terms.Answer.NO -> R.string.terms_declined
                    else -> R.string.terms_hint
                }
            ),
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center
        )
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelButton(onClick = { onAnswer(false) }, enabled = isRead, color = LocalPixelColors.current.pink, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.terms_decline), maxLines = 1)
            }
            PixelButton(onClick = { onAnswer(true) }, enabled = isRead, color = LocalPixelColors.current.mint, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.terms_accept), maxLines = 1)
            }
        }
    }
}
