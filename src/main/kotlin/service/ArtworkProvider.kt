import data.ArtworkSource
import exception.NetworkErrors
import exception.NetworkUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Path
import kotlin.io.path.*
import org.slf4j.LoggerFactory
import service.ConnectivityChecker
import service.HistoryManager
import java.net.http.HttpClient
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

class ArtworkProvider(
    client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(30))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build(),
    private val cacheDir: Path = Path.of(System.getProperty("user.home"), ".artwallpaper", "cache"),
    // FIX #7: artworksDir is now used by getRandomCachedArtwork() (was silently ignored before).
    private val artworksDir: Path = Path.of(System.getProperty("user.home"), ".artwallpaper", "artworks"),
    private val connectivityChecker: ConnectivityChecker = ConnectivityChecker(),
    historyManager: HistoryManager,
    private val maxRetries: Int = 3,
    private val sources: List<ArtworkSource> = listOf(
        MetMuseumSource(client, cacheDir, historyManager),
        ClevelandMuseumSource(client, cacheDir, historyManager),
        ArtInstituteChicagoSource(client, cacheDir, historyManager)
    )
) {
    private val logger = LoggerFactory.getLogger(ArtworkProvider::class.java)
    private val json = Json { ignoreUnknownKeys = true }
    private val prefetchDir: Path = cacheDir.resolve("prefetch")
    private val prefetchImgFile: Path = prefetchDir.resolve("next_artwork.jpg")
    private val prefetchMetaFile: Path = prefetchDir.resolve("next_artwork.json")
    private val prefetchInFlight = AtomicBoolean(false)

    init {
        cacheDir.createDirectories()
        artworksDir.createDirectories()
    }

    fun hasPrefetchedArtwork(): Boolean = prefetchImgFile.exists() && prefetchMetaFile.exists()

    fun clearPrefetch() {
        runCatching { prefetchImgFile.deleteIfExists() }
        runCatching { prefetchMetaFile.deleteIfExists() }
    }

    /**
     * Atomically consumes a pre-rendered artwork from the background prefetch buffer if available.
     * Turns manual "Next Artwork" clicks from 26-32s into < 100ms.
     */
    internal fun consumePrefetchedArtwork(): Pair<Path, ArtworkMetadata>? {
        synchronized(this) {
            if (!prefetchImgFile.exists() || !prefetchMetaFile.exists()) return null
            return try {
                val meta = json.decodeFromString<ArtworkMetadata>(prefetchMetaFile.readText(Charsets.UTF_8))
                val handoffImg = cacheDir.resolve("processed_artwork-${meta.id}.jpg")
                prefetchImgFile.copyTo(handoffImg, overwrite = true)
                prefetchImgFile.deleteIfExists()
                prefetchMetaFile.deleteIfExists()
                logger.info("Consumed prefetched artwork for instant swap: ${meta.title} (${meta.source})")
                handoffImg to meta
            } catch (e: Exception) {
                logger.warn("Prefetch cache unreadable, discarding: ${e.message}")
                clearPrefetch()
                null
            }
        }
    }

    /**
     * Silently prefetches and pre-renders 1 next artwork into `cache/prefetch/` in the background
     * so the next rotation or manual click completes instantaneously.
     */
    suspend fun prefetchNextArtwork(): Boolean {
        if (hasPrefetchedArtwork()) return true
        if (!connectivityChecker.isNetworkAvailable()) return false
        if (!prefetchInFlight.compareAndSet(false, true)) return false

        return try {
            val fetched = fetchFromEnabledSources()
            if (fetched.isSuccess) {
                val (renderedPath, meta) = fetched.getOrThrow()
                synchronized(this) {
                    prefetchDir.createDirectories()
                    renderedPath.copyTo(prefetchImgFile, overwrite = true)
                    prefetchMetaFile.writeText(json.encodeToString(meta), Charsets.UTF_8)
                }
                if (renderedPath.parent == cacheDir) {
                    runCatching { renderedPath.deleteIfExists() }
                }
                logger.info("Prefetched next artwork in background: ${meta.title} (${meta.source})")
                true
            } else {
                logger.debug("Background prefetch skipped/failed: ${fetched.exceptionOrNull()?.message}")
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.debug("Background prefetch error: ${e.message}")
            false
        } finally {
            prefetchInFlight.set(false)
        }
    }

    suspend fun fetchArtwork(): Result<Pair<Path, ArtworkMetadata>> {
        return try {
            // 1. Instant path: consume pre-rendered background prefetch if ready
            consumePrefetchedArtwork()?.let { return Result.success(it) }

            if (!connectivityChecker.isNetworkAvailable()) {
                logger.info("Offline mode - using cached artwork")
                return getRandomCachedArtwork()
            }

            var lastError: Exception? = null
            repeat(maxRetries) { attempt ->
                try {
                    return Result.success(fetchFromEnabledSources().getOrThrow())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (NetworkErrors.isNetworkFailure(e)) {
                        val reason = NetworkErrors.describe(e)
                        logger.warn("Network unreachable ($reason); falling back to cached artwork")
                        val cached = getRandomCachedArtwork()
                        if (cached.isSuccess) {
                            return cached
                        }
                        throw NetworkUnavailableException(reason, e)
                    }
                    if (attempt < maxRetries - 1) {
                        logger.warn("Fetch attempt ${attempt + 1}/$maxRetries failed (${e.message}); retrying...")
                    } else {
                        logger.error("All $maxRetries fetch attempts failed", e)
                    }
                    lastError = e
                }
            }

            throw lastError ?: IllegalStateException("Failed to fetch artwork after $maxRetries attempts")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun fetchFromEnabledSources(): Result<Pair<Path, ArtworkMetadata>> {
        val enabledIds = Settings.currentSettings.value.enabledSources
        val activeSources = sources.filter { it.sourceId in enabledIds }.ifEmpty { sources }.shuffled()
        var lastError: Exception? = null
        for (source in activeSources) {
            val res = source.fetchRandomArtwork()
            if (res.isSuccess) {
                return res
            }
            val err = res.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err != null && NetworkErrors.isNetworkFailure(err)) {
                return Result.failure(err)
            }
            logger.warn("Source '${source.displayName}' failed (${err?.message}); failing over to next museum...")
            lastError = (err as? Exception) ?: IllegalStateException(err?.message ?: "Unknown source error")
        }
        return Result.failure(lastError ?: IllegalStateException("All museum sources failed"))
    }

    // FIX #17: Use artworksDir (the permanent store) for offline fallback, not cacheDir.
    // Also look for processed_ prefixed files that ImageProcessor actually produces.
    private fun getRandomCachedArtwork(): Result<Pair<Path, ArtworkMetadata>> = runCatching {
        // Prefer the permanent artworks directory first.
        val artworkFiles = artworksDir.listDirectoryEntries("*.jpg")
            .ifEmpty { cacheDir.listDirectoryEntries("processed_*.jpg") }

        if (artworkFiles.isEmpty()) {
            throw IllegalStateException("No cached artworks available")
        }

        val artworkPath = artworkFiles.random()
        val id = artworkPath.nameWithoutExtension

        // Look for metadata next to the artwork file, then in cacheDir.
        val metadataPath = artworksDir.parent.resolve("metadata").resolve("$id.json")
            .takeIf { it.exists() }
            ?: cacheDir.resolve("processed_artwork-$id.json")
                .takeIf { it.exists() }

        if (metadataPath == null) {
            throw IllegalStateException("Metadata not found for cached artwork: $id")
        }

        val metadata = json.decodeFromString<ArtworkMetadata>(metadataPath.readText(Charsets.UTF_8))
        artworkPath to metadata
    }

    fun cleanupCacheFiles(exceptId: String? = null) {
        try {
            logger.info("Starting cache cleanup")
            cacheDir.listDirectoryEntries().forEach { file ->
                try {
                    if (file.name.startsWith("dept_") || file.name == "prefetch" || file.isDirectory()) return@forEach
                    val artworkId = when {
                        file.name.startsWith("processed_cand-raw-") -> {
                            file.name.substringAfter("processed_cand-raw-")
                                .substringBefore("-")
                        }
                        file.name.startsWith("cand-raw-") -> {
                            file.name.substringAfter("cand-raw-")
                                .substringBefore("-")
                        }
                        file.name.startsWith("processed_artwork-") -> {
                            file.name.substringAfter("processed_artwork-")
                                .substringBefore("-")
                        }
                        else -> file.nameWithoutExtension.substringBefore('.')
                    }

                    val isStoredInArtworks = artworksDir.resolve("$artworkId.jpg").exists()

                    if (exceptId != null && artworkId == exceptId && !isStoredInArtworks) {
                        logger.debug("Skipping cleanup of unstored active artwork: ${file.name}")
                        return@forEach
                    }

                    file.deleteIfExists()
                    cacheDir.resolve("processed_artwork-$artworkId.json").deleteIfExists()
                    logger.info("Cleaned up cache file: ${file.name}")
                } catch (e: Exception) {
                    logger.error("Failed to delete cache file: ${file.name}", e)
                }
            }
            logger.info("Cache cleanup completed")
        } catch (e: Exception) {
            logger.error("Failed to cleanup cache files", e)
        }
    }
}
