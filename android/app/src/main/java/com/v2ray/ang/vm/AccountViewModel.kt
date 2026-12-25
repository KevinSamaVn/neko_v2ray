package com.v2ray.ang.vm

import android.app.Application
import com.v2ray.ang.R
import com.v2ray.ang.handler.NekoAccount
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SoundFx
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AccountViewModel(application: Application) : BaseViewModel(application) {
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem.asStateFlow()

    private val _needOtp = MutableStateFlow(false)
    val needOtp: StateFlow<Boolean> = _needOtp.asStateFlow()

    fun text(problem: NekoAccount.Problem): String = problem.text ?: getString(problem.res)

    fun signIn(user: String, password: String, otp: String) {
        if (isLoading.value) return
        if (user.isBlank() || password.isEmpty()) {
            _problem.value = getString(R.string.account_missing)
            return
        }
        _problem.value = null
        launchLoading {
            when (val outcome = NekoAccount.signIn(user.trim(), password, if (_needOtp.value) otp.trim() else "")) {
                NekoAccount.Outcome.NeedOtp -> _needOtp.value = true
                is NekoAccount.Outcome.Failed -> fail(outcome.problem)
                is NekoAccount.Outcome.Done -> {
                    _needOtp.value = false
                    changed()
                    SoundFx.play(SoundFx.Sound.Success)
                    val problem = outcome.problem
                    when {
                        problem != null -> toast(text(problem))
                        outcome.plans == 0 -> toast(R.string.account_no_plans)
                        else -> toastSuccess(getString(R.string.account_signed_in, outcome.plans))
                    }
                }
            }
        }
    }

    fun sync() {
        if (isLoading.value) return
        launchLoading {
            when (val outcome = NekoAccount.sync()) {
                is NekoAccount.Outcome.Done -> {
                    changed()
                    val problem = outcome.problem
                    when {
                        problem != null -> toast(text(problem))
                        outcome.added + outcome.gone > 0 -> toastSuccess(getString(R.string.account_sync_done, outcome.added, outcome.gone))
                        else -> toastSuccess(R.string.account_sync_same)
                    }
                }

                // The reason stays on the screen.
                else -> SoundFx.play(SoundFx.Sound.Error)
            }
        }
    }

    fun signOut(everywhere: Boolean) {
        if (isLoading.value) return
        launchLoading {
            val problem = NekoAccount.signOut(everywhere)
            changed()
            if (problem != null) toastError(text(problem)) else SoundFx.play(SoundFx.Sound.Delete)
        }
    }

    private fun changed() = SettingsChangeManager.makeSetupGroupTab()

    private fun fail(problem: NekoAccount.Problem) {
        SoundFx.play(SoundFx.Sound.Error)
        _problem.value = text(problem)
    }
}
