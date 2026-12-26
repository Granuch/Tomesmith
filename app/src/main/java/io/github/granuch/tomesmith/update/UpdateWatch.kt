package io.github.granuch.tomesmith.update

import android.util.Log
import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Knows whether there is a newer version. It asks GitHub by itself at most once a day, unless the user has switched that
 * off, and it only tells: nothing is loaded before the user wants it. Everything has to be called from the main thread.
 */
class UpdateWatch(
    private val scope: CoroutineScope,
    private val settings: SettingsStore,
    /** The version of this app, as Android knows it. */
    installed: String,
    /** False for a test build: a release cannot be put over it, and tests must not ask GitHub. */
    private val released: Boolean,
    /** Without internet there is nothing to try, and the next opening of the app is not too early. */
    private val isOnline: () -> Boolean,
    private val latest: () -> AppVersion,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val own = AppVersion.of(installed)

    /** A version newer than this one, as far as it is known. After the update it is not newer any more. */
    val known: Flow<AppVersion?> = settings.newestVersion.map { it?.let(AppVersion::of)?.takeIf { newest -> own == null || newest > own } }.distinctUntilChanged()

    /** The same for the sign in the library, which nobody sees who does not want to be told. */
    val sign: Flow<AppVersion?> = combine(known, settings.checkUpdates) { version, wanted -> version.takeIf { wanted && released } }.distinctUntilChanged()

    private var work: Job? = null
    private var triedAt: Long? = null

    /** The app is opened. */
    fun checkIfDue() {
        if (!released || work?.isActive == true) return
        work = scope.launch {
            val time = now()
            if (!settings.checkUpdates.first() || !isLater(time, settings.updatesCheckedAt.first(), DAY_MS) || !isLater(time, triedAt, HOUR_MS) || !isOnline()) return@launch
            triedAt = time
            try {
                ask()
            } catch (e: IOException) {
                // Nobody has asked for this, so nobody is told. It is tried again when the app is opened later.
                Log.i("UpdateWatch", "The newest version is not known", e)
            }
        }
    }

    /** Asks GitHub now, and remembers the answer. */
    suspend fun ask(): AppVersion {
        val newest = withContext(Dispatchers.IO) { latest() }
        settings.setNewestVersion(newest.toString(), checkedAt = now())
        return newest
    }

    /** Also when the clock was set back: otherwise it could take years. */
    private fun isLater(time: Long, last: Long?, span: Long) = last == null || time - last >= span || time < last

    private companion object {
        const val HOUR_MS = 60 * 60_000L
        const val DAY_MS = 24 * HOUR_MS
    }
}
