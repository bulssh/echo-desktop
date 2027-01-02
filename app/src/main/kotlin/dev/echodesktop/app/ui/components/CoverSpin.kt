package dev.echodesktop.app.ui.components

/** How far the cover of the big player has turned: a function of time, still while paused. */
object CoverSpin {
    /** 33⅓ rpm: one turn in 1.8 s. */
    private const val DEGREES_PER_SECOND = 200f

    private var base = 0f
    private var since: Long? = null

    @Synchronized
    fun setPlaying(playing: Boolean, now: Long = System.nanoTime()) {
        if (playing && since == null) {
            since = now
        } else if (!playing && since != null) {
            base = turned(now)
            since = null
        }
    }

    /** Degrees turned since Echo started. */
    @Synchronized
    fun turned(now: Long = System.nanoTime()): Float = base + (since?.let { (now - it) / 1e9f * DEGREES_PER_SECOND } ?: 0f)
}
