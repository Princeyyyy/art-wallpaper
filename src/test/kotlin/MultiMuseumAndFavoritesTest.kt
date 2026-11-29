import data.ArtworkSource
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import service.ConnectivityChecker
import service.FavoritesManager
import service.HistoryManager
import java.awt.Color
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MultiMuseumAndFavoritesTest {
    private lateinit var tempDir: Path

    @BeforeTest
    fun setUp() {
        tempDir = Files.createTempDirectory("multi-museum-fav-test")
    }

    @AfterTest
    fun tearDown() {
        tempDir.toFile().deleteRecursively()
    }

    private fun writeSolidImage(path: Path, color: Color, w: Int = 320, h: Int = 240): Path {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = color
        g.fillRect(0, 0, w, h)
        g.dispose()
        ImageIO.write(img, "jpg", path.toFile())
        img.flush()
        return path
    }

    @Test
    fun `ClevelandMuseumSource selects print tier and maps curatorial metadata with cma prefix`() {
        val item = ClevelandMuseumSource.CmaArtwork(
            id = 94979,
            title = "Twilight in the Wilderness",
            creation_date = "1860",
            creation_date_earliest = 1860,
            technique = "Oil on canvas",
            measurements = "40 x 64 in.",
            department = "American Painting and Sculpture",
            type = "Painting",
            culture = listOf("America"),
            creditline = "Mr. and Mrs. William H. Marlatt Fund",
            accession_number = "1965.233",
            wall_description = "A dramatic Hudson River School sunset.",
            creators = listOf(ClevelandMuseumSource.CmaCreator("Frederic Edwin Church (American, 1826-1900)")),
            images = ClevelandMuseumSource.CmaImages(
                web = ClevelandMuseumSource.CmaImageVariant("https://openaccess-cdn.clevelandart.org/web.jpg"),
                print = ClevelandMuseumSource.CmaImageVariant("https://openaccess-cdn.clevelandart.org/print.jpg")
            )
        )

        val url = ClevelandMuseumSource.selectImageUrl(item, 1920)
        assertEquals("https://openaccess-cdn.clevelandart.org/print.jpg", url)

        val meta = ClevelandMuseumSource.buildArtworkMetadata(item, url)
        assertEquals("cma_94979", meta.id)
        assertEquals("Frederic Edwin Church", meta.artist)
        assertEquals("The Cleveland Museum of Art", meta.source)
        assertEquals(1860, meta.year)
        assertTrue(meta.description?.contains("Hudson River School") == true)
    }

    @Test
    fun `ArtInstituteChicagoSource filters pictorial types, builds exact IIIF URLs, and strips HTML`() {
        val painting = ArtInstituteChicagoSource.AicArtwork(
            id = 27992,
            title = "A Sunday on La Grande Jatte",
            artist_display = "Georges Seurat\nFrench, 1859-1891",
            date_display = "1884-86",
            date_start = 1884,
            medium_display = "Oil on canvas",
            artwork_type_title = "Painting",
            image_id = "2d484387-2509-5e8e-2c43-22f9981972eb",
            short_description = "<p>Seurat's masterpiece of <em>pointillism</em>.</p>"
        )
        val sculpture = painting.copy(id = 999, artwork_type_title = "Sculpture")

        assertTrue(ArtInstituteChicagoSource.isPictorialCandidate(painting))
        assertFalse(ArtInstituteChicagoSource.isPictorialCandidate(sculpture))

        assertEquals(
            "https://www.artic.edu/iiif/2/2d484387-2509-5e8e-2c43-22f9981972eb/full/1686,/0/default.jpg",
            ArtInstituteChicagoSource.buildIiifImageUrl("https://www.artic.edu/iiif/2", painting.image_id!!, 1920)
        )
        assertEquals(
            "https://www.artic.edu/iiif/2/2d484387-2509-5e8e-2c43-22f9981972eb/full/843,/0/default.jpg",
            ArtInstituteChicagoSource.buildIiifImageUrl("https://www.artic.edu/iiif/2", painting.image_id!!, 1280)
        )

        val meta = ArtInstituteChicagoSource.buildArtworkMetadata(painting, "https://img/aic.jpg")
        assertEquals("aic_27992", meta.id)
        assertEquals("Georges Seurat", meta.artist)
        assertEquals("French, 1859-1891", meta.artistBio)
        assertEquals("The Art Institute of Chicago", meta.source)
        assertTrue(meta.description?.contains("Seurat's masterpiece of pointillism.") == true)
        assertFalse(meta.description?.contains("<p>") == true)
    }

    @Test
    fun `ArtworkProvider fails over across museums and serves prefetched artwork instantaneously`() = runTest {
        val cacheDir = tempDir.resolve("cache")
        val artworksDir = tempDir.resolve("artworks")
        val sampleImg = writeSolidImage(tempDir.resolve("rendered.jpg"), Color(40, 60, 90))
        val meta = ArtworkMetadata(
            id = "aic_27992",
            title = "La Grande Jatte",
            artist = "Georges Seurat",
            year = 1884,
            description = "Oil on canvas",
            source = "The Art Institute of Chicago",
            imageUrl = "https://img/aic.jpg"
        )

        val failingMet = mockk<ArtworkSource> {
            every { sourceId } returns "met"
            every { displayName } returns "The Met"
            coEvery { fetchRandomArtwork() } returns Result.failure(IllegalStateException("Metadata HTTP 403"))
        }
        val workingAic = mockk<ArtworkSource> {
            every { sourceId } returns "aic"
            every { displayName } returns "AIC"
            coEvery { fetchRandomArtwork() } returns Result.success(sampleImg to meta)
        }
        val checker = mockk<ConnectivityChecker> {
            every { isNetworkAvailable() } returns true
        }

        val provider = ArtworkProvider(
            cacheDir = cacheDir,
            artworksDir = artworksDir,
            connectivityChecker = checker,
            historyManager = HistoryManager(tempDir),
            sources = listOf(failingMet, workingAic)
        )

        // Prefetch succeeds via failover from failingMet -> workingAic
        assertTrue(provider.prefetchNextArtwork())
        assertTrue(provider.hasPrefetchedArtwork())

        // Even if network goes offline now, fetchArtwork consumes prefetch instantaneously
        every { checker.isNetworkAvailable() } returns false
        val fetched = provider.fetchArtwork()
        assertTrue(fetched.isSuccess)
        assertEquals("aic_27992", fetched.getOrThrow().second.id)
        assertFalse(provider.hasPrefetchedArtwork())
    }

    @Test
    fun `FavoritesManager protects pinned artworks from eviction and supports export`() {
        val favs = FavoritesManager(tempDir)
        favs.pin("art_1")
        assertTrue(favs.isFavorite("art_1"))

        val storage = ArtworkStorageManager(
            baseDir = tempDir,
            maxStoredArtworks = 2,
            favoritesProvider = { favs.getFavoriteIds() }
        )

        val src = writeSolidImage(tempDir.resolve("src.jpg"), Color(90, 80, 70))
        for (i in 1..4) {
            val meta = ArtworkMetadata(
                id = "art_$i", title = "Art $i", artist = "Artist", year = 1900,
                description = "", source = "Met", imageUrl = ""
            )
            storage.saveArtwork(src, meta)
            Thread.sleep(15)
        }

        val remainingIds = storage.getStoredArtworks().map { it.second.id }.toSet()
        // art_1 is pinned so it must survive eviction; plus 2 most recent non-pinned (art_3, art_4)
        assertTrue("art_1" in remainingIds, "Pinned favorite must never be evicted")
        assertEquals(3, remainingIds.size)

        val exported = tempDir.resolve("exports/framed_art_1.jpg")
        val exportRes = storage.exportArtwork("art_1", exported)
        assertTrue(exportRes.isSuccess)
        assertTrue(exported.exists() && exported.fileSize() > 0)
    }

    @Test
    fun `ImageProcessor renders all 4 FrameStyle presets with optional museum plaque and measures luminance`() {
        val darkImg = BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply { color = Color(15, 15, 20); fillRect(0, 0, 128, 128); dispose() }
        }
        val brightImg = BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply { color = Color(240, 240, 235); fillRect(0, 0, 128, 128); dispose() }
        }
        assertTrue(ImageProcessor.computeAverageLuminance(darkImg) < 0.15)
        assertTrue(ImageProcessor.computeAverageLuminance(brightImg) > 0.85)
        darkImg.flush()
        brightImg.flush()

        val src = writeSolidImage(tempDir.resolve("frame_src.jpg"), Color(80, 110, 140), 640, 480)
        val processor = ImageProcessor()
        val meta = ArtworkMetadata(
            id = "test_1", title = "Starry Night", artist = "Vincent van Gogh", year = 1889,
            description = "Oil on canvas", source = "Museum", imageUrl = ""
        )

        for (style in FrameStyle.entries) {
            val out = tempDir.resolve("out_${style.name}.jpg")
            processor.processImage(
                imagePath = src,
                targetDimensions = 800 to 600,
                outputPath = out,
                frameStyle = style,
                plaqueMetadata = if (style == FrameStyle.GALLERY_BLACK) meta else null
            )
            assertTrue(out.exists() && out.fileSize() > 10_000, "Expected rendered output for $style")
        }
    }

    @Test
    fun `fresh install initializes all v5 subsystems cleanly on an empty directory`() {
        val freshDir = tempDir.resolve("fresh-install")
        val favs = FavoritesManager(freshDir)
        val history = HistoryManager(freshDir)
        val storage = ArtworkStorageManager(freshDir, favoritesProvider = { favs.getFavoriteIds() })

        assertTrue(favs.getFavoriteIds().isEmpty())
        assertTrue(history.getHistory().isEmpty())
        assertTrue(storage.getStoredArtworks().isEmpty())
        assertEquals("5.0.4", AppInfo.version)
    }

    @Test
    fun `in-place upgrade from v4_3_2 settings and legacy numeric history preserves all user state`() {
        val upgradeDir = tempDir.resolve("upgrade-from-432")
        Files.createDirectories(upgradeDir)

        // Exact v4.3.2 settings.json payload (lacking all new v5.0.0 fields)
        val legacySettingsJson = """{"changeIntervalHours":24,"updateTimeHour":7,"updateTimeMinute":0,"startWithSystem":false,"showNotifications":true,"displayStyle":"FILL","offlineRotationStrategy":"RANDOM","hasEnabledAutoStart":true,"isFirstRun":false,"notificationsEnabled":true,"autoCheckUpdates":true,"dismissedUpdateVersion":null,"hasSetUpdateTime":true,"themeMode":"SYSTEM","wallpaperFitMode":"AMBIENT_BLUR","syncLockScreen":true}"""
        val json = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
            encodeDefaults = true
        }
        val upgraded = json.decodeFromString<Settings>(legacySettingsJson)

        // Preserved v4.3.2 user preferences
        assertFalse(upgraded.isFirstRun)
        assertFalse(upgraded.startWithSystem)
        assertTrue(upgraded.syncLockScreen)
        assertEquals(7, upgraded.updateTimeHour)

        // Newly populated v5.0.0 defaults
        assertEquals(setOf("met", "cma", "aic"), upgraded.enabledSources)
        assertEquals(FrameStyle.CLASSIC_WALNUT, upgraded.frameStyle)
        assertFalse(upgraded.showMuseumPlaque)
        assertFalse(upgraded.rotateFavoritesOnly)
        assertFalse(upgraded.rotationPaused)

        // Legacy v4.3.2 numeric Met history.json + missing favorites.json upgrade cleanly
        upgradeDir.resolve("history.json").toFile().writeText("""["12145","436170","39767"]""")
        val history = HistoryManager(upgradeDir)
        val favs = FavoritesManager(upgradeDir)
        assertTrue(history.isInHistory("12145"))
        assertTrue(history.isInHistory("436170"))
        assertTrue(favs.getFavoriteIds().isEmpty())
    }

    @Test
    fun `reprocessCurrentWallpaper always renders from clean unframed original and never nests frames`() = runTest {
        val dir = tempDir.resolve("reframe-no-nesting")
        val storage = ArtworkStorageManager(dir)
        val history = HistoryManager(dir)

        // Create a distinct bright-red unframed original
        val rawOriginal = writeSolidImage(dir.resolve("raw_unframed.jpg"), Color(220, 30, 30), 600, 400)
        val meta = ArtworkMetadata(
            id = "test_reframe_1",
            title = "Agra Taj Mahal",
            artist = "Samuel Bourne",
            year = 1865,
            description = "Albumen print",
            source = "The Metropolitan Museum of Art",
            imageUrl = ""
        )
        storage.saveOriginal(meta.id, rawOriginal)

        val initialFramed = ImageProcessor(800 to 600).processImage(
            imagePath = rawOriginal,
            outputPath = dir.resolve("initial_framed.jpg"),
            frameStyle = FrameStyle.CLASSIC_WALNUT
        )
        val storedPath = storage.saveArtwork(initialFramed, meta)

        val fakeService = mockk<WallpaperService>(relaxed = true) {
            every { setWallpaper(any()) } returns Result.success(Unit)
            every { setLockScreenWallpaper(any()) } returns Result.success(Unit)
        }
        val fakeProvider = mockk<ArtworkProvider>(relaxed = true)
        val fakeConnectivity = mockk<ConnectivityChecker> { every { isNetworkAvailable() } returns false }

        val manager = service.WallpaperManager(
            wallpaperService = fakeService,
            artworkProvider = fakeProvider,
            artworkStorage = storage,
            historyManager = history,
            connectivityChecker = fakeConnectivity,
            settings = Settings(isFirstRun = false, frameStyle = FrameStyle.CLASSIC_WALNUT),
            stateFile = dir.resolve("wallpaper_state.json")
        )
        manager.setWallpaperManually(storedPath, meta)
        val initialRev = manager.artworkRevision.value
        assertTrue(initialRev >= 1L, "Expected artworkRevision to increment on setWallpaperManually")

        // Reprocess across all 4 Frame Studio presets in sequence
        var prevRev = initialRev
        for (style in listOf(
            FrameStyle.GALLERY_BLACK,
            FrameStyle.ARCHIVAL_WHITE_MAT,
            FrameStyle.FRAMELESS_AMBIENT,
            FrameStyle.CLASSIC_WALNUT
        )) {
            val updatedSettings = Settings(isFirstRun = false, frameStyle = style, showMuseumPlaque = true)
            manager.updateSettings(updatedSettings)
            val res = manager.reprocessCurrentWallpaper(WallpaperFitMode.AMBIENT_BLUR)
            assertTrue(res.isSuccess, "Expected clean reprocess for $style, got: ${res.exceptionOrNull()}")
            assertTrue(manager.artworkRevision.value > prevRev, "Expected artworkRevision to advance on reprocess for $style")
            prevRev = manager.artworkRevision.value
            // The clean unframed original must remain untouched and identical in size
            assertEquals(rawOriginal.fileSize(), storage.getOriginalPath(meta.id)!!.fileSize())
        }

        // Verify guardrail: if original is deleted and imageUrl is blank, reprocess fails cleanly
        // instead of EVER re-framing the already-framed artworks/{id}.jpg
        Files.deleteIfExists(storage.getOriginalPath(meta.id)!!)
        val blocked = manager.reprocessCurrentWallpaper(WallpaperFitMode.AMBIENT_BLUR)
        assertTrue(blocked.isFailure, "Must refuse to re-frame already-framed wallpaper when original is missing")
    }
}
