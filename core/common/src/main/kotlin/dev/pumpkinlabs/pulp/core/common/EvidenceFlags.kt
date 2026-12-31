package dev.pumpkinlabs.pulp.core.common

/**
 * Runtime toggles used only by the automated evidence harness. Release builds never set them and
 * every flag defaults to off, so normal app behaviour is unchanged.
 */
object EvidenceFlags {
    /** Keeps the reader's floating chrome on screen so scripted taps are deterministic. */
    @Volatile
    var pinReaderChrome: Boolean = false
}
