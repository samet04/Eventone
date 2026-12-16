package com.example.equalizer.data

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.example.equalizer.BuildConfig
import java.io.IOException
import java.net.HttpURLConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** A published version. [downloadUrl] is its APK, or the release page if it has none. */
data class Release(val version: String, val notes: String, val downloadUrl: String)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data object UpToDate : UpdateStatus
    /** The repository has no published release, or is not public. */
    data object NoRelease : UpdateStatus
    data object Failed : UpdateStatus
    data class Available(val release: Release) : UpdateStatus
}

/**
 * Compares the installed version with the latest release on GitHub. Nothing is downloaded or
 * installed by the app itself; the browser does that after the user agrees.
 *
 * [scope] must use the main thread, and all methods must be called on it.
 */
class UpdateChecker(context: Context, private val scope: CoroutineScope) {
    // Not part of the backup: a skipped version says nothing about another phone.
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private var job: Job? = null

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    private val _prompt = MutableStateFlow<Release?>(null)
    /** The release to offer in a dialog. */
    val prompt: StateFlow<Release?> = _prompt.asStateFlow()

    private val _automatic = MutableStateFlow(prefs.getBoolean(KEY_AUTOMATIC, true))
    val automatic: StateFlow<Boolean> = _automatic.asStateFlow()

    fun setAutomatic(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTOMATIC, enabled) }
        _automatic.value = enabled
        if (enabled) checkAutomatically()
    }

    /** At most once a day; offers a version only if it was not skipped. */
    fun checkAutomatically() {
        if (!isConfigured || !_automatic.value || job?.isActive == true) return
        val sinceLast = System.currentTimeMillis() - prefs.getLong(KEY_LAST_CHECK, 0L)
        if (sinceLast in 0 until CHECK_INTERVAL_MS) return
        check { release -> release.version != prefs.getString(KEY_SKIPPED, null) }
    }

    /** Checks immediately and offers a newer version even if it was skipped before. */
    fun checkNow() {
        if (isConfigured) check { true }
    }

    private fun check(offer: (Release) -> Boolean) {
        job?.cancel()
        _status.value = UpdateStatus.Checking
        job = scope.launch {
            val result = withContext(Dispatchers.IO) { fetch() }
            _status.value = result
            if (result !is UpdateStatus.Failed) {
                prefs.edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
            }
            if (result is UpdateStatus.Available && offer(result.release)) _prompt.value = result.release
        }
    }

    fun closePrompt() {
        _prompt.value = null
    }

    /** Does not offer [release] again; a later version is offered as usual. */
    fun skip(release: Release) {
        prefs.edit { putString(KEY_SKIPPED, release.version) }
        _prompt.value = null
    }

    private fun fetch(): UpdateStatus = try {
        val json = httpGet(
            url = "https://api.github.com/repos/${BuildConfig.GITHUB_REPOSITORY}/releases/latest",
            maxBytes = MAX_RESPONSE_BYTES,
            accept = "application/vnd.github+json",
        )
        val release = parseRelease(json)
        if (Versions.isNewer(release.version, BuildConfig.VERSION_NAME)) {
            UpdateStatus.Available(release)
        } else {
            UpdateStatus.UpToDate
        }
    } catch (e: HttpStatusException) {
        Log.w(TAG, "Update check failed", e)
        if (e.status == HttpURLConnection.HTTP_NOT_FOUND) UpdateStatus.NoRelease else UpdateStatus.Failed
    } catch (e: IOException) {
        Log.w(TAG, "Update check failed", e)
        UpdateStatus.Failed
    } catch (e: JSONException) {
        Log.w(TAG, "Unexpected answer", e)
        UpdateStatus.Failed
    }

    private fun parseRelease(json: String): Release {
        val root = JSONObject(json)
        val assets = root.optJSONArray("assets")
        val apk = (0 until (assets?.length() ?: 0))
            .map { assets!!.getJSONObject(it).getString("browser_download_url") }
            .firstOrNull { it.startsWith("$REPOSITORY_URL/releases/download/", true) && it.endsWith(".apk", true) }
        return Release(
            version = root.getString("tag_name").trim().removePrefix("v").removePrefix("V"),
            notes = if (root.isNull("body")) "" else root.getString("body").trim().take(MAX_NOTES_LENGTH),
            downloadUrl = apk ?: "$REPOSITORY_URL/releases/latest",
        )
    }

    companion object {
        private const val TAG = "UpdateChecker"
        private const val KEY_AUTOMATIC = "automatic"
        private const val KEY_SKIPPED = "skippedVersion"
        private const val KEY_LAST_CHECK = "lastCheck"
        private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val MAX_RESPONSE_BYTES = 1024 * 1024
        private const val MAX_NOTES_LENGTH = 5000

        const val REPOSITORY_URL = "https://github.com/" + BuildConfig.GITHUB_REPOSITORY

        /** False until githubRepository is set in gradle.properties. */
        val isConfigured: Boolean get() = BuildConfig.GITHUB_REPOSITORY.isNotEmpty()
    }
}

internal object Versions {
    private val NUMBER = Regex("""^[vV]?(\d+(?:\.\d+)*)""")

    /** Compares the numeric parts, so that 1.10 is newer than 1.9 and 1.0 equals 1.0.0. */
    fun isNewer(candidate: String, installed: String): Boolean {
        val new = parts(candidate) ?: return false
        val old = parts(installed) ?: return false
        for (i in 0 until maxOf(new.size, old.size)) {
            val difference = new.getOrElse(i) { 0L }.compareTo(old.getOrElse(i) { 0L })
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun parts(version: String): List<Long>? =
        NUMBER.find(version.trim())?.groupValues?.get(1)?.split('.')?.map { it.toLongOrNull() ?: return null }
}
