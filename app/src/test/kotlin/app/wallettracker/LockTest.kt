package app.wallettracker

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import app.wallettracker.data.AppTheme
import app.wallettracker.data.Prefs
import app.wallettracker.ui.AppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app lock, on the real start page: nothing behind it can be tapped or read (review of 30 Dec 2026). "2580" is a test PIN. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en-rUS-w400dp-h880dp-xxhdpi")
class LockTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val before = object : ExternalResource() {
        override fun before() {
            val app = walletApp()
            app.prefs.setOnboarded(true)
            app.prefs.setAllToursSeen(true)
            app.prefs.setTheme(AppTheme.LIME)
            app.prefs.setPin("2580")
        }
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(before).around(compose)

    private lateinit var app: WalletApp

    private companion object {
        /** The page model keeps the first test's app for every test of this class (a static in AndroidX): use that one. */
        var first: WalletApp? = null
        fun walletApp(): WalletApp = first ?: ApplicationProvider.getApplicationContext<WalletApp>().also { first = it }
    }

    @Before
    fun setUp() {
        app = walletApp()
        compose.waitUntil(20_000) { app.repo.data.value.loaded }
        compose.waitForIdle()
    }

    /** What a screen reader finds. */
    private fun shown(text: Int) = compose.onAllNodesWithText(app.getString(text), substring = true).fetchSemanticsNodes().size
    private fun type(pin: String) = pin.forEach { compose.onNodeWithText(it.toString()).performClick() }

    @Test
    fun aTapOnTheLockPageReachesNothingBehindIt() {
        assertEquals("the lock page", 1, shown(R.string.enter_pin))
        // Where Home has its gear (top right corner).
        compose.onRoot().performTouchInput { click(Offset(width - 28f * density, 48f * density)) }
        compose.onRoot().performTouchInput { click(Offset(width - 28f * density, 72f * density)) }
        compose.waitForIdle()
        type("2580")
        compose.waitForIdle()
        assertEquals("unlocked", 0, shown(R.string.enter_pin))
        assertEquals("Settings opened behind the lock", 0, shown(R.string.backup_export))
        assertTrue("Home", compose.onAllNodesWithContentDescription(app.getString(R.string.settings)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aScreenReaderFindsNothingBehindTheLockPage() {
        assertEquals("the lock page", 1, shown(R.string.enter_pin))
        assertEquals("the total balance can be read", 0, shown(R.string.total_balance))
        type("2580")
        compose.waitForIdle()
        assertTrue(shown(R.string.total_balance) > 0)
    }

    private fun leaveAndComeBack(seconds: Long = 1) {
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(seconds))
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.waitForIdle()
    }

    @Test
    fun turningThePhoneDoesNotAskForThePin() {
        val vm = AppViewModel(app)
        fun wait(minutes: Long) = org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMinutes(minutes))
        vm.unlock()
        vm.allowExternalActivity() // choosing a file, one minute
        vm.onAppStop(); wait(1); vm.onAppStart()
        assertEquals("back from choosing a file", false, vm.locked.value)
        wait(5)
        vm.onAppStart() // the phone is turned: the page starts again, without having been left
        assertEquals("locked by turning it", false, vm.locked.value)
        vm.allowExternalActivity()
        vm.onAppStop(); wait(5); vm.onAppStart()
        assertEquals("away for five minutes", true, vm.locked.value)
    }
    @Test
    fun backOnTheLockPageKeepsThePageBehindIt() {
        type("2580")
        compose.onAllNodesWithContentDescription(app.getString(R.string.add_entry))[0].performClick()
        compose.waitForIdle()
        assertEquals(1, shown(R.string.new_entry))
        leaveAndComeBack()
        compose.activityRule.scenario.recreate() // the phone is turned on the lock page
        compose.waitForIdle()
        assertEquals(1, shown(R.string.enter_pin))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        type("2580")
        compose.waitForIdle()
        assertEquals("the half-typed entry is gone", 1, shown(R.string.new_entry))
    }

    @Test
    fun tooManyWrongPinsHaveToWait() {
        repeat(5) { type("1111"); compose.waitForIdle() }
        assertTrue("no wait after 5 wrong PINs", app.prefs.pinWait() in 1..30_000)
        // The right PIN doesn't open it either, until the time is over.
        assertEquals(false, app.prefs.checkPin("2580"))
        type("2580")
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("0:", substring = true).fetchSemanticsNodes().isNotEmpty())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(31))
        assertEquals(0L, app.prefs.pinWait())
        assertEquals("still wrong", false, app.prefs.checkPin("1111"))
        assertTrue("the wait doubles", app.prefs.pinWait() > 30_000)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(61))
        assertEquals(true, app.prefs.checkPin("2580"))
        assertEquals("the count starts again", 0L, app.prefs.pinWait())
    }

    @Test
    fun aPinFromAnOlderVersionStillWorks() {
        // As 2.7.1 stored it: one round of SHA-256 with its salt.
        val salt = "00112233445566778899aabbccddeeff"
        val old = java.security.MessageDigest.getInstance("SHA-256").digest("$salt:4711".toByteArray()).joinToString("") { "%02x".format(it) }
        val sp = app.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE)
        sp.edit().putString("pin_salt", salt).putString("pin_hash", old).remove("pin_kind").commit()
        val prefs = Prefs(app)
        assertEquals(false, prefs.checkPin("4712"))
        assertEquals(true, prefs.checkPin("4711"))
        assertTrue("stored the new way from now on", sp.getString("pin_hash", old) != old)
        assertEquals(true, prefs.checkPin("4711"))
    }
}
