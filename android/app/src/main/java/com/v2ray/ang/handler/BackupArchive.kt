package com.v2ray.ang.handler

import android.content.Context
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.ZipUtil
import java.io.File

/** All servers and settings as one ZIP file, whichever way it is kept. */
object BackupArchive {

    /** Writes [archive]. False when it could not be made. The caller deletes the file. */
    fun write(cacheDir: File, archive: File, withWebDav: Boolean = true): Boolean {
        val snapshot = File(cacheDir, "backup_${System.nanoTime()}")
        try {
            if (MMKV.backupAllToDirectory(snapshot.absolutePath) <= 0) return false
            if (!withWebDav) MmkvManager.dropWebDavConfig(snapshot)
            return ZipUtil.zipFromFolder(snapshot.absolutePath, archive.absolutePath)
        } finally {
            snapshot.deleteRecursively()
        }
    }

    /** Puts everything back as it was. What this phone's user answered to the terms stays. */
    fun restore(context: Context, archive: File): Boolean {
        val folder = File(context.cacheDir, "restore_${System.nanoTime()}")
        val answer = Terms.answer
        try {
            if (!ZipUtil.unzipToFolder(archive, folder.absolutePath)) return false
            if (MMKV.restoreAllFromDirectory(folder.absolutePath) <= 0) return false
            if (answer != Terms.Answer.NONE) Terms.answer(answer == Terms.Answer.YES)
            MmkvManager.encodeSettings(AppConfig.PREF_SETUP_DONE, true)
            SettingsChangeManager.makeSetupGroupTab()
            SettingsChangeManager.makeRestartService()
            return true
        } finally {
            folder.deleteRecursively()
        }
    }
}
