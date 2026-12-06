package io.github.xerootg.zunelauncher.backup

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import io.github.xerootg.zunelauncher.MainActivity
import io.github.xerootg.zunelauncher.data.StoredFiles
import io.github.xerootg.zunelauncher.offline.KeptStore
import io.github.xerootg.zunelauncher.scrobbling.ListenQueue
import io.github.xerootg.zunelauncher.sources.SecretBox
import io.github.xerootg.zunelauncher.sources.feeds.FeedStore
import io.github.xerootg.zunelauncher.sources.feeds.FileBlobs
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate

/** A preference file on the phone; a replacement is committed before it returns. */
class PreferenceFile(private val prefs: SharedPreferences) : SettingFile {
    override fun read(): Map<String, *> = prefs.all

    // Committed by hand, as the shorthand drops commit's answer, which is checked here.
    @SuppressLint("UseKtx")
    override fun replace(values: Map<String, Any>) {
        val edit = prefs.edit().clear()
        for ((key, value) in values) {
            when (value) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        check(edit.commit()) { "a settings file could not be written" }
    }
}

/**
 * The export and import over this install's own files and [box], the one seal every stored secret
 * uses. An import waiting is kept outside backups, beside the other files that hold what was played.
 */
fun settingsBackup(context: Context, box: SecretBox): SettingsBackup {
    val noBackup = context.noBackupFilesDir
    return SettingsBackup(
        files = SettingAreas.associate { it.file to PreferenceFile(context.getSharedPreferences(it.file, Context.MODE_PRIVATE)) },
        texts = mapOf(
            FileAreas.PODCASTS to TextFile(FileBlobs(File(context.filesDir, StoredFiles.FEEDS_DIR)), FeedStore.STATE),
            FileAreas.LISTENS to TextFile(FileBlobs(File(noBackup, StoredFiles.LISTENS_DIR)), ListenQueue.NAME),
            FileAreas.KEPT to TextFile(FileBlobs(File(noBackup, StoredFiles.KEPT_DIR)), KeptStore.FILE),
        ),
        box = box,
        staged = FileBlobs(File(noBackup, "restore")),
        warn = { Log.w("SettingsBackup", it) },
    )
}

/** The name an export is offered under: the day it was made, so several can sit side by side. */
fun exportName(today: LocalDate = LocalDate.now()) = "launcher-settings-$today.backup"

/** Writes [bytes] to the document at [uri]; false when it cannot, after removing what was left there. */
fun writeDocument(context: Context, uri: Uri, bytes: ByteArray): Boolean = try {
    val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("no stream")
    out.use { it.write(bytes) }
    true
} catch (e: Exception) {
    Log.w("SettingsBackup", "an export could not be written: ${e.javaClass.simpleName}")
    removeDocument(context, uri)
    false
}

/** Removes the document at [uri], if the place it is in lets it be removed. */
fun removeDocument(context: Context, uri: Uri) {
    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
}

/** The document at [uri], or null when it cannot be read or is too large to be a settings file. */
fun readDocument(context: Context, uri: Uri): ByteArray? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        // Read in pieces and stopped past the limit, so a huge file is never read whole.
        val out = ByteArrayOutputStream()
        val piece = ByteArray(64 * 1024)
        while (out.size() <= BackupFile.MOST_BYTES) {
            val n = input.read(piece)
            if (n < 0) break
            out.write(piece, 0, n)
        }
        out.takeIf { it.size() <= BackupFile.MOST_BYTES }?.toByteArray()
    }
} catch (e: Exception) {
    Log.w("SettingsBackup", "a settings file could not be read: ${e.javaClass.simpleName}")
    null
}

/**
 * Starts the launcher afresh in a new process, so an import waiting is written before anything
 * reads a setting and every part starts from the new ones.
 */
fun restartLauncher(context: Context) {
    context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)))
    Runtime.getRuntime().exit(0)
}
