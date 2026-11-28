package data

import ArtworkMetadata
import java.nio.file.Path

interface ArtworkSource {
    val sourceId: String
    val displayName: String
    suspend fun fetchRandomArtwork(): Result<Pair<Path, ArtworkMetadata>>
}