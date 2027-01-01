package org.parkjw.apps.toktok

/** How long the last dictation took, in seconds. */
data class Timing(
    val speech: Float,
    val stt: Float,
    val corr: Float,
    val correction: Correction
) {
    enum class Correction { DONE, SKIPPED, FAILED }

    fun encode() = "$speech|$stt|$corr|$correction"

    companion object {
        fun decode(text: String): Timing? {
            val p = text.split('|')
            if (p.size != 4) return null
            return Timing(
                p[0].toFloatOrNull() ?: return null,
                p[1].toFloatOrNull() ?: return null,
                p[2].toFloatOrNull() ?: return null,
                Correction.values().find { it.name == p[3] } ?: return null
            )
        }
    }
}
