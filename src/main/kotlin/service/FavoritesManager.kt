package service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * Persists user-pinned favorite artwork IDs so they are protected from automatic cache eviction
 * and available for Favorites-Only rotation.
 */
class FavoritesManager(
    baseDir: Path = Path.of(System.getProperty("user.home"), ".artwallpaper")
) {
    private val logger = LoggerFactory.getLogger(FavoritesManager::class.java)
    private val favoritesFile = baseDir.resolve("favorites.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val pinnedIds = LinkedHashSet<String>()

    private val _favorites = MutableStateFlow<Set<String>>(emptySet())
    val favorites: StateFlow<Set<String>> = _favorites.asStateFlow()

    init {
        baseDir.createDirectories()
        load()
    }

    private fun load() {
        synchronized(this) {
            try {
                if (!favoritesFile.exists()) return
                val content = favoritesFile.readText(Charsets.UTF_8)
                if (content.isBlank() || content == "[]") return
                val ids = json.decodeFromString(ListSerializer(String.serializer()), content)
                pinnedIds.clear()
                pinnedIds.addAll(ids.filter { it.isNotBlank() })
                _favorites.value = pinnedIds.toSet()
                logger.info("Loaded ${pinnedIds.size} favorite artworks")
            } catch (e: Exception) {
                logger.warn("Could not load favorites.json, starting empty: ${e.message}")
            }
        }
    }

    fun isFavorite(id: String): Boolean = synchronized(this) { pinnedIds.contains(id) }

    fun getFavoriteIds(): Set<String> = synchronized(this) { pinnedIds.toSet() }

    fun toggleFavorite(id: String): Boolean {
        if (id.isBlank()) return false
        return synchronized(this) {
            val nowPinned = if (pinnedIds.contains(id)) {
                pinnedIds.remove(id)
                false
            } else {
                pinnedIds.add(id)
                true
            }
            _favorites.value = pinnedIds.toSet()
            persist()
            nowPinned
        }
    }

    fun pin(id: String) {
        if (id.isBlank()) return
        synchronized(this) {
            if (pinnedIds.add(id)) {
                _favorites.value = pinnedIds.toSet()
                persist()
            }
        }
    }

    fun unpin(id: String) {
        synchronized(this) {
            if (pinnedIds.remove(id)) {
                _favorites.value = pinnedIds.toSet()
                persist()
            }
        }
    }

    private fun persist() {
        try {
            favoritesFile.parent?.createDirectories()
            favoritesFile.writeText(
                json.encodeToString(ListSerializer(String.serializer()), pinnedIds.toList()),
                Charsets.UTF_8
            )
        } catch (e: Exception) {
            logger.warn("Could not persist favorites.json: ${e.message}")
        }
    }
}
