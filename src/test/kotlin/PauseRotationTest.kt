import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import service.ConnectivityChecker
import service.HistoryManager
import service.WallpaperManager
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PauseRotationTest {
    private lateinit var tempDir: Path

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("pause-rotation-test")
    }

    @AfterTest
    fun tearDown() {
        tempDir.toFile().deleteRecursively()
    }

    @Test
    fun `paused manager never rotates on startup catch-up or scheduled tick`() = runTest {
        val storage = ArtworkStorageManager(tempDir)
        val history = HistoryManager(tempDir)
        val provider = mockk<ArtworkProvider>(relaxed = true)
        val wallpaperService = mockk<WallpaperService>(relaxed = true)
        val connectivity = mockk<ConnectivityChecker> { every { isNetworkAvailable() } returns true }

        val paused = Settings(isFirstRun = false, rotationPaused = true, updateTimeHour = 0, updateTimeMinute = 0)
        val manager = WallpaperManager(
            wallpaperService = wallpaperService,
            artworkProvider = provider,
            artworkStorage = storage,
            historyManager = history,
            connectivityChecker = connectivity,
            settings = paused,
            stateFile = tempDir.resolve("wallpaper_state.json")
        )
        manager.updateSettings(paused)

        // Startup catch-up path (no state, no active artwork: would normally fetch a new wallpaper)
        manager.checkAndUpdateIfNeeded()
        // Periodic scheduled tick (schedule time 00:00 is always already past today)
        manager.checkAndUpdate()
        Thread.sleep(400)

        coVerify(exactly = 0) { provider.fetchArtwork() }
        verify(exactly = 0) { wallpaperService.setWallpaper(any()) }
        assertFalse(manager.isPendingScheduledRetry)
    }

    @Test
    fun `rotationPaused persists in settings json and defaults to false for older installs`() {
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }
        val encoded = json.encodeToString(Settings(rotationPaused = true))
        assertTrue(json.decodeFromString<Settings>(encoded).rotationPaused)
        assertFalse(json.decodeFromString<Settings>("{}").rotationPaused)
    }

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Test
    fun `fresh install defaults are unpaused with lock screen sync off until the user opts in`() {
        val fresh = Settings()
        assertFalse(fresh.rotationPaused)
        assertFalse(fresh.syncLockScreen)
        assertTrue(fresh.isFirstRun)
    }

    @Test
    fun `settings from a v4_3_2 install upgrade cleanly and keep lock screen sync while staying unpaused`() {
        // Exact v4.3.2 settings.json payload: predates rotationPaused and every other v5 field
        val legacy = """{"changeIntervalHours":24,"updateTimeHour":7,"updateTimeMinute":0,"startWithSystem":false,"showNotifications":true,"displayStyle":"FILL","offlineRotationStrategy":"RANDOM","hasEnabledAutoStart":true,"isFirstRun":false,"notificationsEnabled":true,"autoCheckUpdates":true,"dismissedUpdateVersion":null,"hasSetUpdateTime":true,"themeMode":"SYSTEM","wallpaperFitMode":"AMBIENT_BLUR","syncLockScreen":true}"""
        val upgraded = lenientJson.decodeFromString<Settings>(legacy)
        assertTrue(upgraded.syncLockScreen, "Lock screen sync preference must survive the upgrade")
        assertFalse(upgraded.isFirstRun, "Upgrade must not re-trigger onboarding")
        assertFalse(upgraded.rotationPaused, "Upgraded installs start unpaused")
    }

    @Test
    fun `pause and lock screen sync survive an app restart and the restarted manager still never rotates`() = runTest {
        // Persist as the app would, then reload as a fresh process would
        val saved = lenientJson.encodeToString(
            Settings(isFirstRun = false, rotationPaused = true, syncLockScreen = true, updateTimeHour = 0, updateTimeMinute = 0)
        )
        val reloaded = lenientJson.decodeFromString<Settings>(saved)
        assertTrue(reloaded.rotationPaused)
        assertTrue(reloaded.syncLockScreen)

        val storage = ArtworkStorageManager(tempDir)
        val provider = mockk<ArtworkProvider>(relaxed = true)
        val wallpaperService = mockk<WallpaperService>(relaxed = true)
        val connectivity = mockk<ConnectivityChecker> { every { isNetworkAvailable() } returns true }
        val restarted = WallpaperManager(
            wallpaperService = wallpaperService,
            artworkProvider = provider,
            artworkStorage = storage,
            historyManager = HistoryManager(tempDir),
            connectivityChecker = connectivity,
            settings = reloaded,
            stateFile = tempDir.resolve("wallpaper_state.json")
        )
        restarted.updateSettings(reloaded)

        restarted.checkAndUpdateIfNeeded()
        restarted.checkAndUpdate()
        Thread.sleep(400)

        coVerify(exactly = 0) { provider.fetchArtwork() }
        verify(exactly = 0) { wallpaperService.setWallpaper(any()) }
    }
}
