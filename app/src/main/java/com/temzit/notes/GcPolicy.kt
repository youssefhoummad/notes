package com.temzit.notes

/** Pure decision logic for media garbage collection, unit-testable without Android. */
object GcPolicy {
    /** Files younger than this are never collected: they may belong to a note not yet saved. */
    const val MIN_AGE_MS = 10L * 60L * 1000L

    /**
     * Names eligible for deletion: not referenced by any note AND older than MIN_AGE_MS.
     * files = (name, lastModifiedMillis) pairs, now = current time in millis.
     */
    fun deletable(files: List<Pair<String, Long>>, used: Set<String>, now: Long): List<String> =
        files.filter { (name, ts) -> name !in used && now - ts > MIN_AGE_MS }.map { it.first }
}
