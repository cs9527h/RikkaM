package me.rerere.rikkahub.data.model

/**
 * Configurable protection rules for bulk cleanup of trashed memories.
 * High-importance, high-confidence and pinned facts are never removed by a bulk purge;
 * the user can still explicitly purge an individual trashed file after reviewing it.
 */
data class MemoryRetentionPolicy(
    val minProtectedImportance: Int = 3,
    val minProtectedConfidence: Double = 0.8,
    val protectPinnedPaths: Set<String> = setOf(MemoryFile.PROFILE_PATH, MemoryFile.PREFERENCES_PATH),
    val protectFactsWithSource: Boolean = true,
) {
    fun isProtected(file: MemoryFile): Boolean {
        if (file.importance >= minProtectedImportance.coerceIn(1, 5)) return true
        val confidence = file.confidence
        if (confidence != null && confidence >= minProtectedConfidence.coerceIn(0.0, 1.0)) return true
        if (file.path in protectPinnedPaths) return true
        if (protectFactsWithSource && file.kind == MemoryKind.FACT && !file.source.isNullOrBlank()) return true
        return false
    }

    fun partitionTrashed(files: List<MemoryFile>): Pair<List<MemoryFile>, List<MemoryFile>> =
        files.partition { isProtected(it) }
}
