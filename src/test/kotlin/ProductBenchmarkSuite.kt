import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume
import org.junit.Test
import service.FailedArtworkStore
import service.HistoryManager
import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.net.http.HttpClient
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import javax.imageio.ImageIO
import kotlin.io.path.fileSize
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.system.measureNanoTime

/**
 * Comprehensive, isolated product benchmark suite for Art Wallpaper.
 *
 * Skipped during normal `./gradlew test` runs to keep CI fast.
 * Run explicitly with:
 *   ./gradlew test --tests ProductBenchmarkSuite -DrunBenchmarks=true --rerun-tasks
 *
 * Strictly uses temporary isolated directories (never touches ~/.artwallpaper).
 */
class ProductBenchmarkSuite {

    @Serializable
    private data class BenchDeptCache(val fetchedAt: Long, val objectIDs: List<Int>)

    private fun percentile(sortedMs: List<Double>, p: Double): Double {
        if (sortedMs.isEmpty()) return 0.0
        val idx = (ceil(p * sortedMs.size).toInt() - 1).coerceIn(0, sortedMs.lastIndex)
        return sortedMs[idx]
    }

    private fun generateSyntheticPainting(path: Path, width: Int, height: Int) {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        // Rich painterly gradient + brushstrokes so JPEG compression & Lanczos/blur do real work
        g.paint = GradientPaint(0f, 0f, Color(38, 56, 82), width.toFloat(), height.toFloat(), Color(196, 142, 78))
        g.fillRect(0, 0, width, height)
        for (i in 0 until 120) {
            g.color = Color((i * 37) % 255, (i * 73) % 255, (i * 19) % 255, 110)
            val x = (i * 97) % width
            val y = (i * 53) % height
            val w = (width / 8).coerceAtLeast(24)
            val h = (height / 10).coerceAtLeast(24)
            g.fillOval(x - w / 2, y - h / 2, w, h)
        }
        g.dispose()
        ImageIO.write(img, "jpg", path.toFile())
        img.flush()
    }

    private fun usedHeapMb(): Double {
        val rt = Runtime.getRuntime()
        return (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0)
    }

    @Test
    fun runComprehensiveBenchmark() {
        Assume.assumeTrue("Pass -DrunBenchmarks=true to execute benchmarks", System.getProperty("runBenchmarks") == "true")

        val tempDir = Files.createTempDirectory("artwallpaper-bench")
        try {
            println("==========================================================================")
            println("ART WALLPAPER v${AppInfo.version} — COMPREHENSIVE CODE BENCHMARK")
            println("JVM: ${System.getProperty("java.version")} (${System.getProperty("java.vm.name")})")
            println("OS: ${System.getProperty("os.name")} ${System.getProperty("os.arch")}")
            println("Cores: ${Runtime.getRuntime().availableProcessors()} | Max Heap: ${Runtime.getRuntime().maxMemory() / (1024 * 1024)} MB")
            println("==========================================================================")

            benchmarkImageEngine(tempDir)
            benchmarkStorageAndState(tempDir)
            benchmarkCuratorialFilterAndSerialization()
            benchmarkLiveMetPipeline(tempDir)
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    private fun benchmarkImageEngine(tempDir: Path) {
        println("\n--- 1. IMAGE ENGINE (ImageProcessor.processImage: Decode + Bokeh + Frame + Shadow + JPEG) ---")
        data class Case(val label: String, val srcW: Int, val srcH: Int, val dstW: Int, val dstH: Int)
        val cases = listOf(
            Case("Portrait 1200x1600 -> 1080p", 1200, 1600, 1920, 1080),
            Case("Landscape 2400x1800 -> 1080p", 2400, 1800, 1920, 1080),
            Case("Landscape 2400x1800 -> 1440p", 2400, 1800, 2560, 1440),
            Case("Portrait 1200x1600 -> 4K UHD", 1200, 1600, 3840, 2160),
            Case("Master Scan 3600x2700 -> 4K UHD", 3600, 2700, 3840, 2160)
        )

        val imgDir = tempDir.resolve("img-bench").also { Files.createDirectories(it) }
        val processor = ImageProcessor()

        println(String.format("%-34s | %8s | %8s | %8s | %8s | %8s | %8s", "Scenario", "Min(ms)", "p50(ms)", "p95(ms)", "Max(ms)", "Out(KB)", "MPix/s"))
        println("-".repeat(98))

        for (c in cases) {
            val srcFile = imgDir.resolve("src_${c.srcW}x${c.srcH}.jpg")
            if (!Files.exists(srcFile)) {
                generateSyntheticPainting(srcFile, c.srcW, c.srcH)
            }
            val outFile = imgDir.resolve("out_${c.srcW}x${c.srcH}_to_${c.dstW}x${c.dstH}.jpg")

            // 2 warmup runs
            repeat(2) {
                processor.processImage(srcFile, WallpaperFitMode.AMBIENT_BLUR, c.dstW to c.dstH, outFile)
            }

            // 5 measured runs
            val samplesMs = mutableListOf<Double>()
            repeat(5) {
                val ns = measureNanoTime {
                    processor.processImage(srcFile, WallpaperFitMode.AMBIENT_BLUR, c.dstW to c.dstH, outFile)
                }
                samplesMs.add(ns / 1_000_000.0)
            }
            val sorted = samplesMs.sorted()
            val p50 = percentile(sorted, 0.50)
            val p95 = percentile(sorted, 0.95)
            val outKb = outFile.fileSize() / 1024.0
            val mpix = (c.dstW.toDouble() * c.dstH.toDouble()) / 1_000_000.0
            val mpixPerSec = mpix / (p50 / 1000.0)

            println(
                String.format(
                    "%-34s | %8.1f | %8.1f | %8.1f | %8.1f | %8.1f | %8.2f",
                    c.label, sorted.first(), p50, p95, sorted.last(), outKb, mpixPerSec
                )
            )
        }
        System.gc()
        println(String.format("Post-render JVM Heap Used: %.1f MB", usedHeapMb()))
    }

    private fun benchmarkStorageAndState(tempDir: Path) {
        println("\n--- 2. STORAGE & STATE SUBSYSTEMS (Isolated Temp Dir) ---")
        val storageDir = tempDir.resolve("storage-bench")
        val sampleImg = tempDir.resolve("sample_store.jpg")
        generateSyntheticPainting(sampleImg, 1920, 1080)

        val storage = ArtworkStorageManager(storageDir, maxStoredArtworks = 20)
        val saveTimes = mutableListOf<Double>()
        for (i in 1..20) {
            val meta = ArtworkMetadata(
                id = (10000 + i).toString(),
                title = "Bench Artwork #$i",
                artist = "Benchmark Master",
                year = 1880 + i,
                description = "Oil on canvas — benchmark metadata entry",
                source = "The Metropolitan Museum of Art",
                imageUrl = "https://images.metmuseum.org/bench/$i.jpg",
                fetchedAt = System.currentTimeMillis(),
                artistBio = "French, 1840–1920",
                objectDate = "ca. ${1880 + i}",
                medium = "Oil on canvas",
                dimensions = "24 × 36 in. (61 × 91.4 cm)",
                department = "European Paintings",
                tags = listOf("Landscapes", "Paintings")
            )
            val ns = measureNanoTime { storage.saveArtwork(sampleImg, meta) }
            saveTimes.add(ns / 1_000_000.0)
        }

        // Cold scan on a fresh manager
        val freshStorage = ArtworkStorageManager(storageDir, maxStoredArtworks = 20)
        val coldScanMs = measureNanoTime { freshStorage.getStoredArtworks() } / 1_000_000.0

        // Warm cached reads (10,000 calls)
        val warmReadsNs = measureNanoTime {
            repeat(10_000) { freshStorage.getStoredArtworks() }
        }

        // FailedArtworkStore (2,000 max entries)
        val failedFile = tempDir.resolve("failed_bench.json")
        val failedStore = FailedArtworkStore(failedFile, maxEntries = 2000)
        val ids2000 = (1..2000).map { (500000 + it).toString() }
        val failedPersistMs = measureNanoTime { failedStore.markFailedBatch(ids2000) } / 1_000_000.0
        val failedColdLoadMs = measureNanoTime { FailedArtworkStore(failedFile, maxEntries = 2000) } / 1_000_000.0
        val failedLookupNs = measureNanoTime {
            repeat(100_000) { i -> failedStore.isFailed((500000 + (i % 2500)).toString()) }
        }

        // HistoryManager (100 max entries)
        val historyDir = tempDir.resolve("history-bench")
        val history = HistoryManager(historyDir)
        val historyWriteNs = measureNanoTime {
            runBlocking {
                for (i in 1..100) {
                    history.addToHistory(
                        ArtworkMetadata(
                            id = i.toString(), title = "T$i", artist = "A$i",
                            year = 1800, description = "", source = "Met", imageUrl = ""
                        )
                    )
                }
            }
        }
        val historyColdLoadMs = measureNanoTime { HistoryManager(historyDir) } / 1_000_000.0
        val historyLookupNs = measureNanoTime {
            repeat(100_000) { i -> history.isInHistory((i % 150).toString()) }
        }

        println(String.format("ArtworkStorageManager.saveArtwork (20 items) : p50=%.2f ms, max=%.2f ms", percentile(saveTimes.sorted(), 0.50), saveTimes.max()))
        println(String.format("ArtworkStorageManager.getStoredArtworks cold : %.2f ms (20 JPGs + 20 JSONs)", coldScanMs))
        println(String.format("ArtworkStorageManager.getStoredArtworks warm : %.1f ns/op (10k calls in %.2f ms)", warmReadsNs / 10_000.0, warmReadsNs / 1_000_000.0))
        println(String.format("FailedArtworkStore batch persist (2000 IDs)  : %.2f ms (%.1f KB on disk)", failedPersistMs, failedFile.fileSize() / 1024.0))
        println(String.format("FailedArtworkStore cold load (2000 IDs)      : %.2f ms", failedColdLoadMs))
        println(String.format("FailedArtworkStore.isFailed (100k lookups)   : %.1f ns/op (%.2f ms total)", failedLookupNs / 100_000.0, failedLookupNs / 1_000_000.0))
        println(String.format("HistoryManager 100 writes (avg/write)        : %.2f ms/write", (historyWriteNs / 1_000_000.0) / 100.0))
        println(String.format("HistoryManager cold load (100 IDs)           : %.2f ms", historyColdLoadMs))
        println(String.format("HistoryManager.isInHistory (100k lookups)    : %.1f ns/op (%.2f ms total)", historyLookupNs / 100_000.0, historyLookupNs / 1_000_000.0))
    }

    private fun benchmarkCuratorialFilterAndSerialization() {
        println("\n--- 3. CURATORIAL FILTER & LARGE CACHE JSON PARSING ---")
        val sampleCandidates = listOf(
            MetMuseumSource.ArtworkResponse(1, "Starry Night", "Vincent van Gogh", classification = "Paintings", medium = "Oil on canvas", primaryImage = "https://img/1.jpg"),
            MetMuseumSource.ArtworkResponse(2, "Marble Bust", "Unknown", classification = "Sculpture", medium = "Marble", primaryImage = "https://img/2.jpg"),
            MetMuseumSource.ArtworkResponse(3, "Great Wave", "Hokusai", classification = "Prints", medium = "Polychrome woodblock print", primaryImage = "https://img/3.jpg"),
            MetMuseumSource.ArtworkResponse(4, "Bronze Coin", "Roman", classification = "Metalwork", medium = "Bronze", primaryImage = "https://img/4.jpg"),
            MetMuseumSource.ArtworkResponse(5, "Woman Walking", "John Singer Sargent", classification = "Drawings", medium = "Charcoal on wove paper", primaryImage = "https://img/5.jpg")
        )
        // Warmup
        repeat(5_000) { i -> MetMuseumSource.isFineArtWallpaperCandidate(sampleCandidates[i % sampleCandidates.size]) }
        val filterNs = measureNanoTime {
            repeat(100_000) { i -> MetMuseumSource.isFineArtWallpaperCandidate(sampleCandidates[i % sampleCandidates.size]) }
        }

        // Large dept cache JSON parse (150,000 IDs ~ 1.3 MB, matching dept_9.json)
        val json = Json { ignoreUnknownKeys = true }
        val largeDept = BenchDeptCache(System.currentTimeMillis(), (1..150_000).toList())
        val encoded = json.encodeToString(largeDept)
        // Warmup
        json.decodeFromString<BenchDeptCache>(encoded)
        val parseTimes = (1..5).map {
            measureNanoTime { json.decodeFromString<BenchDeptCache>(encoded) } / 1_000_000.0
        }.sorted()

        println(String.format("isFineArtWallpaperCandidate (100k calls)     : %.1f ns/op (%.2f ms total)", filterNs / 100_000.0, filterNs / 1_000_000.0))
        println(String.format("Dept Cache JSON parse (150k IDs, %.2f MB)    : p50=%.2f ms, max=%.2f ms", encoded.length / (1024.0 * 1024.0), percentile(parseTimes, 0.50), parseTimes.last()))
    }

    private fun benchmarkLiveMetPipeline(tempDir: Path) {
        println("\n--- 4. LIVE REAL-WORLD NETWORK PIPELINE (Met Museum API -> Download -> Frame Render) ---")
        val liveDir = tempDir.resolve("live-met").also { Files.createDirectories(it) }
        val client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
        val history = HistoryManager(liveDir)
        val failed = FailedArtworkStore(liveDir.resolve("failed.json"))
        val source = MetMuseumSource(
            client = client,
            cacheDir = liveDir.resolve("cache"),
            historyManager = history,
            failedArtworkStore = failed,
            parallelBatchSize = 4,
            departments = listOf(11) // European Paintings for deterministic cold vs warm test
        )

        runBlocking {
            // Run 1: Cold department search + parallel candidate race + download + render
            var coldTitle = "FAILED"
            var coldError: String? = null
            val coldMs = measureNanoTime {
                val res = source.fetchRandomArtwork()
                if (res.isSuccess) {
                    val (path, meta) = res.getOrThrow()
                    coldTitle = "${meta.title} (${meta.artist}) [${(path.fileSize() / 1024.0).roundToInt()} KB]"
                    history.addToHistory(meta)
                } else {
                    coldError = res.exceptionOrNull()?.message
                }
            } / 1_000_000.0

            // Run 2 & 3: Warm department ID cache + parallel candidate race + download + render
            val warmResults = mutableListOf<Pair<Double, String>>()
            repeat(2) {
                var label = "FAILED"
                val ms = measureNanoTime {
                    val res = source.fetchRandomArtwork()
                    if (res.isSuccess) {
                        val (path, meta) = res.getOrThrow()
                        label = "${meta.title} (${meta.artist}) [${(path.fileSize() / 1024.0).roundToInt()} KB]"
                        history.addToHistory(meta)
                    } else {
                        label = "ERROR: ${res.exceptionOrNull()?.message}"
                    }
                } / 1_000_000.0
                warmResults.add(ms to label)
            }

            println(String.format("Cold Met Fetch (search + race + dl + render) : %.0f ms -> %s", coldMs, coldError ?: coldTitle))
            warmResults.forEachIndexed { idx, (ms, label) ->
                println(String.format("Warm Met Fetch #%d (cached dept + dl + render): %.0f ms -> %s", idx + 1, ms, label))
            }
            println("Filtered/Rejected IDs recorded during live run: ${failed.size()}")

            // Live Cleveland Museum of Art fetch
            val cmaSource = ClevelandMuseumSource(client, liveDir.resolve("cache-cma"), history, failed)
            var cmaLabel = "FAILED"
            val cmaMs = measureNanoTime {
                val res = cmaSource.fetchRandomArtwork()
                cmaLabel = if (res.isSuccess) {
                    val (p, m) = res.getOrThrow()
                    "${m.title} (${m.artist}) [${(p.fileSize() / 1024.0).roundToInt()} KB]"
                } else {
                    "ERROR: ${res.exceptionOrNull()?.message}"
                }
            } / 1_000_000.0
            println(String.format("Live Cleveland Museum Fetch (1-shot + render): %.0f ms -> %s", cmaMs, cmaLabel))

            // Live Art Institute of Chicago fetch
            val aicSource = ArtInstituteChicagoSource(client, liveDir.resolve("cache-aic"), history, failed)
            var aicLabel = "FAILED"
            val aicMs = measureNanoTime {
                val res = aicSource.fetchRandomArtwork()
                aicLabel = if (res.isSuccess) {
                    val (p, m) = res.getOrThrow()
                    "${m.title} (${m.artist}) [${(p.fileSize() / 1024.0).roundToInt()} KB]"
                } else {
                    "ERROR: ${res.exceptionOrNull()?.message}"
                }
            } / 1_000_000.0
            println(String.format("Live Art Institute Chicago (IIIF + render)   : %.0f ms -> %s", aicMs, aicLabel))

            // Instant Prefetch Swap benchmark
            val provider = ArtworkProvider(
                client = client,
                cacheDir = liveDir.resolve("cache-prefetch"),
                artworksDir = liveDir.resolve("artworks-prefetch"),
                historyManager = history,
                sources = listOf(cmaSource, aicSource, source)
            )
            val prefetchOk = provider.prefetchNextArtwork()
            var swapLabel = "SKIPPED"
            val swapMs = measureNanoTime {
                if (prefetchOk) {
                    val res = provider.fetchArtwork()
                    swapLabel = if (res.isSuccess) res.getOrThrow().second.title else "FAILED"
                }
            } / 1_000_000.0
            println(String.format("Prefetched Instant Swap ('Next Artwork')     : %.2f ms -> %s", swapMs, swapLabel))
        }
    }
}
