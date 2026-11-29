import data.ArtworkSource
import exception.NetworkErrors
import exception.NetworkUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import service.FailedArtworkStore
import service.HistoryManager
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeBytes
import kotlin.random.Random

/**
 * The Art Institute of Chicago Open Access API (CC0, zero API key required).
 * Uses IIIF dynamic sizing so images download at exact display resolution in ~1-3s.
 */
class ArtInstituteChicagoSource(
    private val client: HttpClient,
    private val cacheDir: Path,
    private val historyManager: HistoryManager,
    private val failedArtworkStore: FailedArtworkStore = FailedArtworkStore(
        (cacheDir.parent ?: cacheDir).resolve("failed_artworks.json")
    ),
    private val imageProcessor: ImageProcessor = ImageProcessor()
) : ArtworkSource {
    override val sourceId: String = "aic"
    override val displayName: String = "The Art Institute of Chicago"

    private val logger = LoggerFactory.getLogger(ArtInstituteChicagoSource::class.java)
    private val baseUrl = "https://api.artic.edu/api/v1/artworks/search"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val searchTopics = listOf("painting", "landscape", "portrait", "watercolor", "woodblock", "oil+on+canvas")

    @Serializable
    internal data class AicConfig(
        val iiif_url: String = "https://www.artic.edu/iiif/2"
    )

    @Serializable
    internal data class AicSearchResponse(
        val config: AicConfig? = null,
        val data: List<AicArtwork> = emptyList()
    )

    @Serializable
    internal data class AicArtwork(
        val id: Int,
        val title: String = "",
        val artist_display: String? = null,
        val date_display: String? = null,
        val date_start: Int? = null,
        val medium_display: String? = null,
        val dimensions: String? = null,
        val department_title: String? = null,
        val credit_line: String? = null,
        val artwork_type_title: String? = null,
        val image_id: String? = null,
        val short_description: String? = null,
        val place_of_origin: String? = null,
        val main_reference_number: String? = null
    )

    override suspend fun fetchRandomArtwork(): Result<Pair<Path, ArtworkMetadata>> {
        return try {
            val result = withContext(Dispatchers.IO) {
                val topic = searchTopics.random()
                val page = Random.nextInt(1, 20)
                val fields = "id,title,artist_display,date_display,date_start,medium_display,dimensions," +
                    "department_title,credit_line,artwork_type_title,image_id,short_description," +
                    "place_of_origin,main_reference_number"
                val queryUrl = "$baseUrl?q=$topic&query[term][is_public_domain]=true&fields=$fields&limit=30&page=$page"
                logger.info("Selecting artwork from Art Institute of Chicago (topic=$topic, page=$page)")

                val req = HttpRequest.newBuilder()
                    .uri(URI.create(queryUrl))
                    .header("User-Agent", "ArtWallpaper-DesktopApp")
                    .header("AIC-User-Agent", "ArtWallpaper-DesktopApp (https://github.com/Princeyyyy/art-wallpaper)")
                    .timeout(Duration.ofSeconds(15))
                    .build()

                val resp = client.send(req, BodyHandlers.ofString(Charsets.UTF_8))
                if (resp.statusCode() != 200) {
                    throw IllegalStateException("AIC search HTTP ${resp.statusCode()}")
                }

                val parsed = json.decodeFromString<AicSearchResponse>(resp.body())
                val iiifBase = parsed.config?.iiif_url?.trimEnd('/') ?: "https://www.artic.edu/iiif/2"
                val targetWidth = imageProcessor.getScreenDimensions().first

                for (item in parsed.data.shuffled()) {
                    val namespacedId = "aic_${item.id}"
                    if (historyManager.isInHistory(namespacedId) || failedArtworkStore.isFailed(namespacedId)) {
                        continue
                    }
                    if (!isPictorialCandidate(item)) {
                        failedArtworkStore.markFailed(namespacedId)
                        continue
                    }
                    val imageId = item.image_id?.trim().orEmpty()
                    if (imageId.isBlank()) {
                        failedArtworkStore.markFailed(namespacedId)
                        continue
                    }

                    val candidateUrls = listOf(
                        buildIiifImageUrl(iiifBase, imageId, targetWidth),
                        "${iiifBase.trimEnd('/')}/$imageId/full/843,/0/default.jpg"
                    ).distinct()

                    var winningUrl: String? = null
                    var bytes: ByteArray? = null
                    for (url in candidateUrls) {
                        val imgReq = HttpRequest.newBuilder()
                            .uri(URI.create(url))
                            .header("User-Agent", "ArtWallpaper-DesktopApp")
                            .header("AIC-User-Agent", "ArtWallpaper-DesktopApp (https://github.com/Princeyyyy/art-wallpaper)")
                            .timeout(Duration.ofSeconds(20))
                            .build()
                        val imgResp = client.send(imgReq, BodyHandlers.ofByteArray())
                        if (imgResp.statusCode() == 200) {
                            val body = imgResp.body()
                            if (body != null && body.isNotEmpty()) {
                                winningUrl = url
                                bytes = body
                                break
                            }
                        }
                    }
                    if (winningUrl == null || bytes == null) {
                        failedArtworkStore.markFailed(namespacedId)
                        continue
                    }

                    cacheDir.createDirectories()
                    val tempFile = kotlin.io.path.createTempFile(cacheDir, "cand-raw-$namespacedId-", ".jpg")
                    try {
                        tempFile.writeBytes(bytes)
                        val activeSettings = Settings.currentSettings.value
                        val metadata = buildArtworkMetadata(item, winningUrl)
                        runCatching {
                            val originalsDir = (cacheDir.parent ?: cacheDir).resolve("originals")
                            originalsDir.createDirectories()
                            java.nio.file.Files.copy(
                                tempFile,
                                originalsDir.resolve("${metadata.id}.jpg"),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                            )
                        }
                        val processed = imageProcessor.processImage(
                            imagePath = tempFile,
                            fitMode = activeSettings.wallpaperFitMode,
                            frameStyle = activeSettings.frameStyle,
                            plaqueMetadata = if (activeSettings.showMuseumPlaque) metadata else null
                        )
                        return@withContext processed to metadata
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.debug("AIC candidate $namespacedId failed processing: ${e.message}")
                        failedArtworkStore.markFailed(namespacedId)
                    } finally {
                        tempFile.deleteIfExists()
                    }
                }
                throw IllegalStateException("No usable artwork found in AIC page $page")
            }
            Result.success(result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (NetworkErrors.isNetworkFailure(e)) {
                Result.failure(NetworkUnavailableException(NetworkErrors.describe(e), e))
            } else {
                Result.failure(e)
            }
        }
    }

    companion object {
        private val allowedTypes = setOf(
            "painting", "print", "drawing and watercolor", "photograph", "miniature"
        )

        internal fun isPictorialCandidate(item: AicArtwork): Boolean {
            if (item.image_id.isNullOrBlank()) return false
            val type = item.artwork_type_title?.trim()?.lowercase().orEmpty()
            return type in allowedTypes
        }

        internal fun buildIiifImageUrl(iiifBase: String, imageId: String, targetWidth: Int): String {
            // AIC IIIF caches 843px and 1686px tiers natively at CDN edge for ultra-fast delivery
            val width = if (targetWidth <= 1280) 843 else 1686
            return "${iiifBase.trimEnd('/')}/$imageId/full/$width,/0/default.jpg"
        }

        internal fun buildArtworkMetadata(item: AicArtwork, imageUrl: String): ArtworkMetadata {
            val rawArtist = item.artist_display?.trim().orEmpty()
            val artistLines = rawArtist.lines().map { it.trim() }.filter { it.isNotBlank() }
            val artistName = artistLines.firstOrNull()?.ifBlank { "Unknown Artist" } ?: "Unknown Artist"
            val artistBio = artistLines.drop(1).joinToString(", ").takeIf { it.isNotBlank() }
            val cleanShortDesc = item.short_description
                ?.replace(Regex("<[^>]+>"), "")
                ?.trim()
                ?.takeIf { it.isNotBlank() }

            val descriptionParts = buildList {
                cleanShortDesc?.let { add(it) }
                item.medium_display?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
                item.dimensions?.takeIf { it.isNotBlank() }?.let { add("Dimensions: ${it.trim()}") }
                item.place_of_origin?.takeIf { it.isNotBlank() }?.let { add("Origin: ${it.trim()}") }
                add("Collection: The Art Institute of Chicago, Chicago, IL")
            }

            return ArtworkMetadata(
                id = "aic_${item.id}",
                title = item.title.ifBlank { "Untitled" },
                artist = artistName,
                year = item.date_start,
                description = descriptionParts.joinToString("\n"),
                source = "The Art Institute of Chicago",
                imageUrl = imageUrl,
                artistBio = artistBio,
                objectDate = item.date_display?.takeIf { it.isNotBlank() },
                medium = item.medium_display?.takeIf { it.isNotBlank() },
                dimensions = item.dimensions?.takeIf { it.isNotBlank() },
                department = item.department_title?.takeIf { it.isNotBlank() },
                classification = item.artwork_type_title?.takeIf { it.isNotBlank() },
                culture = item.place_of_origin?.takeIf { it.isNotBlank() },
                creditLine = item.credit_line?.takeIf { it.isNotBlank() },
                accessionNumber = item.main_reference_number?.takeIf { it.isNotBlank() },
                objectUrl = "https://www.artic.edu/artworks/${item.id}",
                tags = listOfNotNull(item.artwork_type_title?.takeIf { it.isNotBlank() }, item.department_title?.takeIf { it.isNotBlank() })
            )
        }
    }
}
