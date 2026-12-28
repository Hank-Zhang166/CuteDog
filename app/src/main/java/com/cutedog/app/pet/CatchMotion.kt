package com.cutedog.app.pet

/** All coordinates are in the original 512 px illustration. The lip samples
 * refer to the actual drawing at each frame, before the coat mesh is applied. */
internal object CatchMotion {
    const val TAKEOFF_CLIP = 13
    const val CONTACT = TAKEOFF_CLIP + 12
    const val RELEASE = TAKEOFF_CLIP + 26 + 6
    const val RADIUS = 18f
    private val lipX = intArrayOf(102,102,101,100,100,102,106,110,111,110,107,104,101,
        100,100,99,97,94,93,95,98,101,102,102,102,102,102,102,102,103,103,103,103,103)
    private val lipY = intArrayOf(195,195,204,209,209,201,189,182,161,148,140,136,134,
        134,136,143,155,171,188,205,203,204,207,207,203,195,195,195,195,196,196,196,195,192)
    fun lipX(index: Int) = lipX[(index - TAKEOFF_CLIP).coerceIn(lipX.indices)].toFloat()
    fun lipY(index: Int) = lipY[(index - TAKEOFF_CLIP).coerceIn(lipY.indices)].toFloat()
    private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    fun openJaw(f: Float) = ease((f - CONTACT + 5f) / 4f) *
        (13f - 5f * ease((f - CONTACT) / 2.7f)) * ease((RELEASE + 3f - f) / 3f)

    data class Ball(val x: Float, val y: Float, val angle: Float, val held: Float)

    // The ball enters from the front, strikes the floor, rebounds into the
    // airborne mouth, stays seated through landing, then bounces away in front.
    // Subtracting window travel from the catch height keeps physics independent
    // of the view moving up. The projected lip itself already includes that lift.
    fun sample(f: Float, x: Float, y: Float, lift: Float): Ball? {
        val ground = 428f - RADIUS
        val meet = y + 4f
        return when {
            f < TAKEOFF_CLIP -> {
                val t = f / TAKEOFF_CLIP
                Ball(-21f + 45f * t, 62f + 63f * t + 285f * t * t, 170f * t, 0f)
            }
            f < CONTACT -> {
                val t = (f - TAKEOFF_CLIP) / (CONTACT - TAKEOFF_CLIP)
                val attach = ease((t - .835f) / .165f)
                val bx = 24f + 46f * t
                val by = ground - 334f * t * (2f - t) + lift
                Ball(bx + (x - bx) * attach, by + (meet - by) * attach, 170f + 148f * t, attach)
            }
            f < RELEASE -> Ball(x, meet, 318f, 1f)
            f < RELEASE + 16f -> {
                val t = (f - RELEASE) / 16f
                val launch = ease(t * 8f)
                val bx = 103f - 70f * t
                val by = 199f + 16f * t + (ground - 215f) * t * t
                Ball(x + launch * (bx - x), meet + launch * (by - meet), 318f - 187f * t, 1f - launch)
            }
            f < RELEASE + 26f -> {
                val t = (f - RELEASE - 16f) / 10f
                Ball(33f - 57f * t, ground - 165f * t * (1f - t), 131f - 184f * t, 0f)
            }
            else -> null
        }
    }
}
