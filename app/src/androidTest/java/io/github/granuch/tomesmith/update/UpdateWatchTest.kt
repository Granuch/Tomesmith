package io.github.granuch.tomesmith.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.granuch.tomesmith.settings.AppVersion
import io.github.granuch.tomesmith.settings.SettingsStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateWatchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val directory = File(instrumentation.targetContext.cacheDir, "watch-test-${System.nanoTime()}").apply { mkdirs() }
    private val settings = SettingsStore.open(File(directory, "test.preferences_pb"))
    private val hour = 60 * 60_000L
    private var time = 1_798_000_000_000L
    private var online = true

    /** What GitHub answers; null when it does not. */
    private var answer: String? = "0.11.1"
    private var asked = 0
    private var watch = start()

    @After fun close() {
        directory.deleteRecursively()
    }

    private val job = Job()

    private fun start(installed: String = "0.11.0", released: Boolean = true) = UpdateWatch(
        CoroutineScope(Dispatchers.Main + job), settings, installed, released, { online },
        latest = {
            asked++
            answer?.let(AppVersion::of) ?: throw IOException("No answer")
        },
        now = { time },
    )

    /** Returns how often GitHub was asked for it. */
    private fun open(): Int {
        val before = asked
        instrumentation.runOnMainSync { watch.checkIfDue() }
        runBlocking { while (job.children.any()) job.children.toList().joinAll() }
        return asked - before
    }

    private fun sign() = runBlocking { watch.sign.first()?.toString() }

    @Test fun itAsksOnceADayAndTheSignStays() {
        assertEquals(null, sign())
        assertEquals(1, open())
        assertEquals("0.11.1", sign())
        time += 23 * hour
        assertEquals(0, open())
        watch = start()
        assertEquals("Also not after a new start", 0, open())
        assertEquals("0.11.1", sign())
        time += hour
        answer = "0.11.2"
        assertEquals(1, open())
        assertEquals("0.11.2", sign())
        watch = start(installed = "0.11.2")
        assertEquals("After the update there is nothing to say", null, sign())
    }

    @Test fun withoutAnAnswerItTriesAgainLater() {
        online = false
        assertEquals("There is nothing to try", 0, open())
        online = true
        answer = null
        assertEquals("The internet is back", 1, open())
        assertEquals(null, sign())
        time += hour / 2
        assertEquals("GitHub is not asked over and over", 0, open())
        time += hour
        answer = "0.11.1"
        assertEquals(1, open())
        assertEquals("0.11.1", sign())
    }

    @Test fun aClockThatWasSetBackDoesNotStopIt() {
        open()
        time -= 400 * 24 * hour
        assertEquals(1, open())
    }

    @Test fun switchedOffItAsksOnlyWhenTheUserDoes() = runBlocking {
        settings.setCheckUpdates(false)
        assertEquals(0, open())
        assertEquals("0.11.1", watch.ask().toString())
        assertEquals("The settings tell it", "0.11.1", watch.known.first().toString())
        assertEquals("The library does not", null, sign())
        settings.setCheckUpdates(true)
        assertEquals("0.11.1", sign())
        assertEquals("The user has just asked", 0, open())
    }

    @Test fun testBuildsAndTheNewestVersionSayNothing() {
        watch = start("0.11.0-debug", released = false)
        assertEquals(0, open())
        watch = start("0.11.1")
        assertEquals(1, open())
        assertEquals(null, sign())
        watch = start("0.12.0-beta.1")
        assertEquals("A trial version is ahead", null, sign())
    }
}
