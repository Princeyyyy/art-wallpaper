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
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.writeBytes
import kotlin.random.Random

/**
 * The Cleveland Museum of Art Open Access API (CC0, zero API key required).
 * Returns rich curatorial metadata + 3400px `.print` image URLs in a single paginated request.
 */
class ClevelandMuseumSource(
    private val client: HttpClient,
    private val cacheDir: Path,
    private val historyManager: HistoryManager,
    private val failedArtworkStore: FailedArtworkStore = FailedArtworkStore(
        (cacheDir.parent ?: cacheDir).resolve("failed_artworks.json")
    ),
    private val imageProcessor: ImageProcessor = ImageProcessor()
) : ArtworkSource {
    override val sourceId: String = "cma"
    override val displayName: String = "The Cleveland Museum of Art"

    private val logger = LoggerFactory.getLogger(ClevelandMuseumSource::class.java)
    private val baseUrl = "https://openaccess-api.clevelandart.org/api/artworks/"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val pictorialTypes = listOf("Painting", "Print", "Drawing", "Photograph")

    @Serializable
    internal data class CmaSearchResponse(
        val info: CmaInfo? = null,
        val data: List<CmaArtwork> = emptyList()
    )

    @Serializable
    internal data class CmaInfo(
        val total: Int = 0
    )

    @Serializable
    internal data class CmaCreator(
        val description: String = "",
        val biography: String? = null
    )

    @Serializable
    internal data class CmaImageVariant(
        val url: String = "",
        val width: String? = null,
        val height: String? = null
    )

    @Serializable
    internal data class CmaImages(
        val web: CmaImageVariant? = null,
        val print: CmaImageVariant? = null
    )

    @Serializable
    internal data class CmaArtwork(
        val id: Int,
        val title: String = "",
        val creation_date: String? = null,
        val creation_date_earliest: Int? = null,
        val technique: String? = null,
        val measurements: String? = null,
        val department: String? = null,
        val type: String? = null,
        val culture: List<String> = emptyList(),
        val creditline: String? = null,
        val accession_number: String? = null,
        val url: String? = null,
        val wall_description: String? = null,
        val fun_fact: String? = null,
        val creators: List<CmaCreator> = emptyList(),
        val images: CmaImages? = null
    )

    override suspend fun fetchRandomArtwork(): Result<Pair<Path, ArtworkMetadata>> {
        return try {
            val result = withContext(Dispatchers.IO) {
                val chosenType = pictorialTypes.random()
                val encodedType = URLEncoder.encode(chosenType, StandardCharsets.UTF_8)
                val skip = Random.nextInt(0, 600)
                val queryUrl = "$baseUrl?cc0=1&has_image=1&type=$encodedType&limit=20&skip=$skip"
                logger.info("Selecting artwork from Cleveland Museum of Art (type=$chosenType, skip=$skip)")

                val req = HttpRequest.newBuilder()
                    .uri(URI.create(queryUrl))
                    .header("User-Agent", "ArtWallpaper-DesktopApp")
                    .timeout(Duration.ofSeconds(15))
                    .build()

                val resp = client.send(req, BodyHandlers.ofString(Charsets.UTF_8))
                if (resp.statusCode() != 200) {
                    throw IllegalStateException("CMA search HTTP ${resp.statusCode()}")
                }

                val parsed = json.decodeFromString<CmaSearchResponse>(resp.body())
                val candidates = parsed.data.shuffled()
                val targetWidth = imageProcessor.getScreenDimensions().first

                for (item in candidates) {
                    val namespacedId = "cma_${item.id}"
                    if (historyManager.isInHistory(namespacedId) || failedArtworkStore.isFailed(namespacedId)) {
                        continue
                    }
                    val imgUrl = selectImageUrl(item, targetWidth)
                    if (imgUrl.isBlank()) {
                        failedArtworkStore.markFailed(namespacedId)
                        continue
                    }

                    val imgReq = HttpRequest.newBuilder()
                        .uri(URI.create(imgUrl))
                        .header("User-Agent", "ArtWallpaper-DesktopApp")
                        .timeout(Duration.ofSeconds(20))
                        .build()

                    val imgResp = client.send(imgReq, BodyHandlers.ofByteArray())
                    if (imgResp.statusCode() == 404 || imgResp.statusCode() == 410) {
                        failedArtworkStore.markFailed(namespacedId)
                        continue
                    }
                    if (imgResp.statusCode() != 200) {
                        continue
                    }
                    val bytes = imgResp.body()
                    if (bytes == null || bytes.isEmpty()) {
                        failedArtworkStore.markFailed(namespacedId)
                        continue
                    }

                    cacheDir.createDirectories()
                    val tempFile = kotlin.io.path.createTempFile(cacheDir, "cand-raw-$namespacedId-", ".jpg")
                    try {
                        tempFile.writeBytes(bytes)
                        val activeSettings = Settings.currentSettings.value
                        val metadata = buildArtworkMetadata(item, imgUrl)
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
                        logger.debug("CMA candidate $namespacedId failed processing: ${e.message}")
                        failedArtworkStore.markFailed(namespacedId)
                    } finally {
                        tempFile.deleteIfExists()
                    }
                }
                throw IllegalStateException("No usable artwork found in CMA batch (type=$chosenType)")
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
        internal fun selectImageUrl(item: CmaArtwork, targetWidth: Int): String {
            val printUrl = item.images?.print?.url?.trim().orEmpty()
            val webUrl = item.images?.web?.url?.trim().orEmpty()
            // CMA .print is ~3400px (1-3 MB); .web is ~900px. Prefer .print for sharp museum framing.
            return when {
                printUrl.isNotBlank() -> printUrl
                webUrl.isNotBlank() && targetWidth <= 1920 -> webUrl
                else -> webUrl
            }
        }

        internal fun buildArtworkMetadata(item: CmaArtwork, imageUrl: String): ArtworkMetadata {
            val primaryCreator = item.creators.firstOrNull()
            val artistRaw = primaryCreator?.description?.substringBefore("(")?.trim().orEmpty()
            val artistName = artistRaw.ifBlank { "Unknown Artist" }
            val artistBio = primaryCreator?.biography?.takeIf { it.isNotBlank() }
                ?: primaryCreator?.description?.substringAfter("(", "")?.substringBefore(")")?.trim()?.takeIf { it.isNotBlank() }
            val cultureStr = item.culture.firstOrNull { it.isNotBlank() }
            val descriptionParts = buildList {
                item.wall_description?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
                item.fun_fact?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
                item.technique?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
                item.measurements?.takeIf { it.isNotBlank() }?.let { add("Dimensions: ${it.trim()}") }
                cultureStr?.let { add("Culture: $it") }
                add("Collection: The Cleveland Museum of Art, Cleveland, OH")
            }

            return ArtworkMetadata(
                id = "cma_${item.id}",
                title = item.title.ifBlank { "Untitled" },
                artist = artistName,
                year = item.creation_date_earliest,
                description = descriptionParts.joinToString("\n"),
                source = "The Cleveland Museum of Art",
                imageUrl = imageUrl,
                artistBio = artistBio,
                objectDate = item.creation_date?.takeIf { it.isNotBlank() },
                medium = item.technique?.takeIf { it.isNotBlank() },
                dimensions = item.measurements?.takeIf { it.isNotBlank() },
                department = item.department?.takeIf { it.isNotBlank() },
                classification = item.type?.takeIf { it.isNotBlank() },
                culture = cultureStr,
                creditLine = item.creditline?.takeIf { it.isNotBlank() },
                accessionNumber = item.accession_number?.takeIf { it.isNotBlank() },
                objectUrl = item.url?.takeIf { it.isNotBlank() }
                    ?: "https://www.clevelandart.org/art/${item.accession_number ?: item.id}",
                tags = listOfNotNull(item.type?.takeIf { it.isNotBlank() }, cultureStr)
            )
        }
    }
}
