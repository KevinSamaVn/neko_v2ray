package com.v2ray.ang.handler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.multiprocess.RemoteWorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Looks after the Neko account while the app is closed: new servers and the daily backup. */
object AccountTask {
    private const val NAME = "neko_account"

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<Task>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(6, TimeUnit.HOURS)
            .build()
        RemoteWorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
        RemoteWorkManager.getInstance(context).cancelUniqueWork(NAME)
    }

    /** Work runs in a process of its own, but the session belongs to the main one, which this wakes. */
    class Task(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            applicationContext.sendBroadcast(Intent(applicationContext, Receiver::class.java))
            return Result.success()
        }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val answer = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    // Android gives a receiver in the background a minute.
                    withTimeoutOrNull(50_000) { NekoAccount.lookAfter() }
                } finally {
                    answer.finish()
                }
            }
        }
    }
}
