package dev.jellyfinauto.app

/** What a steering-wheel media key asks of the car video: change video, or seek 10 s. */
internal enum class Wheel { NEXT, PREVIOUS, FORWARD, BACK }

/**
 * Steering-wheel next/previous (spec wheel-hold): a tap changes video on its up; held 500 ms (or as soon as the head
 * unit repeats the down) it seeks 10 s every 500 ms until the up. Head units that send down and up together (a
 * rotary wheel, the DHU) see no change. Two guards for odd ones: a hold with no repeat and no up stops after 3 s, and
 * a down while another is still pressed marks a unit that never sends the up, which then skips on every down.
 * The fast-forward and rewind keys seek once per press. Pure for the JVM tests: [schedule] asks for one [tick] after
 * that many ms, [cancel] drops it.
 */
internal class WheelKeys(private val schedule: (Long) -> Unit, private val cancel: () -> Unit, private val act: (Wheel) -> Unit) {
    private var pressed: Int? = null // next/previous key down and waiting for its up
    private var holding = false
    private var quiet = 0L // ms of hold since the last repeat
    private var downOnly = false

    /** Handles a media key; false leaves it to the session (play, pause...). */
    fun key(down: Boolean, code: Int, repeat: Int, longPress: Boolean): Boolean {
        when (code) {
            android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (down && repeat == 0) act(Wheel.FORWARD)
            android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> if (down && repeat == 0) act(Wheel.BACK)
            android.view.KeyEvent.KEYCODE_MEDIA_NEXT, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> wheel(down, code, repeat > 0 || longPress)
            else -> return false
        }
        return true
    }

    private fun wheel(down: Boolean, code: Int, repeated: Boolean) {
        when {
            !down -> if (code == pressed) {
                val tap = !holding
                release()
                if (tap) act(skip(code))
            }
            // A repeat is a hold, also when it is the first event the unit sends for this press.
            repeated -> if (code == pressed) {
                if (holding) quiet = 0 else { cancel(); hold() }
            } else if (pressed == null && !downOnly) {
                pressed = code
                hold()
            }
            downOnly || pressed != null -> {
                downOnly = true
                release()
                act(skip(code))
            }
            else -> {
                pressed = code
                schedule(HOLD_MS)
            }
        }
    }

    fun tick() {
        if (pressed == null) return
        if (!holding) return hold()
        quiet += HOLD_MS
        // Stops seeking but keeps the key pressed: its up is still due, and a down before it marks a down-only unit.
        if (quiet >= HOLD_STALE_MS) return
        seek()
    }

    private fun hold() {
        holding = true
        quiet = 0
        seek()
    }

    private fun seek() {
        act(if (pressed == android.view.KeyEvent.KEYCODE_MEDIA_NEXT) Wheel.FORWARD else Wheel.BACK)
        schedule(HOLD_MS)
    }

    private fun release() {
        cancel()
        pressed = null
        holding = false
    }

    private fun skip(code: Int) = if (code == android.view.KeyEvent.KEYCODE_MEDIA_NEXT) Wheel.NEXT else Wheel.PREVIOUS

    private companion object {
        const val HOLD_MS = 500L
        const val HOLD_STALE_MS = 3000L
    }
}
