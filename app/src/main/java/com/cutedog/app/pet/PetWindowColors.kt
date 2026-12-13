package com.cutedog.app.pet

import android.content.res.Configuration

/** Native overlay windows live in the service, outside the Compose theme. */
internal class PetWindowColors private constructor(night: Boolean) {
    val ink = if (night) 0xFFFFF6EC.toInt() else 0xFF39261C.toInt()
    val muted = if (night) 0xFFE3CCBB.toInt() else 0xFF705647.toInt()
    val accent = if (night) 0xFFF0C198.toInt() else 0xFF70432D.toInt()
    val caramel = if (night) 0xFFF0C198.toInt() else 0xFFA86B42.toInt()
    val surface = if (night) intArrayOf(0xFF392921.toInt(), 0xFF291E19.toInt())
        else intArrayOf(0xFFFFFDF8.toInt(), 0xFFFAF5ED.toInt())
    val action = if (night) intArrayOf(0xFF574137.toInt(), 0xFF443127.toInt())
        else intArrayOf(0xFFFFFAF2.toInt(), 0xFFF2E3D2.toInt())
    val primary = if (night) intArrayOf(0xFFF4D4B2.toInt(), 0xFFE2B18A.toInt())
        else intArrayOf(0xFF89593D.toInt(), 0xFF70432D.toInt(), 0xFF5C3522.toInt())
    val onPrimary = if (night) 0xFF39261C.toInt() else 0xFFFFFAF2.toInt()
    val highlight = if (night) 0x407F6350 else 0xCCFFFFFF.toInt()
    val rim = if (night) 0x6077533E else 0x408E6247
    val bubbleShadow = if (night) 0x660E0703 else 0x38542F19
    val buttonShadow = if (night) 0xFF110702.toInt() else 0xFF76442A.toInt()
    val ripple = if (night) 0x39FFDFC4 else 0x3370432D
    val primaryRipple = if (night) 0x3370432D else 0x39FFDFC4

    companion object {
        private val cream = PetWindowColors(false)
        private val espresso = PetWindowColors(true)

        fun forConfig(config: Configuration): PetWindowColors =
            if (config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
                espresso else cream
    }
}
