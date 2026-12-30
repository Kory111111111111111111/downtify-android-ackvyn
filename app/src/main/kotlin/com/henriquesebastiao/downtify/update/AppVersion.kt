package com.henriquesebastiao.downtify.update

/**
 * Semantic version parser/comparator for GitHub release tags (e.g. `v0.4.1`, `0.4.1`, `0.4.2-beta1`).
 */
object AppVersion {
    data class Parsed(val major: Int, val minor: Int, val patch: Int, val isPreRelease: Boolean) : Comparable<Parsed> {
        override fun compareTo(other: Parsed): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            if (patch != other.patch) return patch.compareTo(other.patch)
            // Stable release is newer than a pre-release with the same numeric version.
            return when {
                isPreRelease == other.isPreRelease -> 0
                isPreRelease -> -1
                else -> 1
            }
        }
    }

    fun parse(raw: String): Parsed? {
        val trimmed = raw.trim().removePrefix("v").removePrefix("V")
        if (trimmed.isEmpty()) return null
        val core = trimmed.substringBefore('-').substringBefore('+')
        val parts = core.split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return Parsed(major, minor, patch, isPreRelease = '-' in trimmed)
    }

    fun isNewer(candidate: String, current: String): Boolean {
        val c = parse(candidate) ?: return false
        val cur = parse(current) ?: return false
        return c > cur
    }
}
