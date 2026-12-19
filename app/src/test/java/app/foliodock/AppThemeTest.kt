package app.foliodock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemeTest {

    @Test
    fun themeModeRoundTripsAndFallsBackToDefault() {
        assertEquals(ThemeMode.DEFAULT, ThemeMode.fromId("default"))
        assertEquals(ThemeMode.LIQUID_GLASS, ThemeMode.fromId("liquid_glass"))
        assertEquals(ThemeMode.DEFAULT, ThemeMode.fromId(null))
        assertEquals(ThemeMode.DEFAULT, ThemeMode.fromId("unknown_theme"))
    }

    @Test
    fun themeModeIdsAndLabelsAreDistinct() {
        val modes = ThemeMode.values()
        assertEquals(modes.size, modes.map { it.id }.toSet().size)
        assertEquals(modes.size, modes.map { it.label }.toSet().size)
    }

    @Test
    fun accentColorRoundTripsAndFallsBackToBlue() {
        AccentColor.values().forEach { accent ->
            assertEquals(accent, AccentColor.fromId(accent.id))
        }
        assertEquals(AccentColor.BLUE, AccentColor.fromId(null))
        assertEquals(AccentColor.BLUE, AccentColor.fromId("neon_purple"))
    }

    @Test
    fun accentColorIdsAndLabelsAreDistinct() {
        val accents = AccentColor.values()
        assertEquals(accents.size, accents.map { it.id }.toSet().size)
        assertEquals(accents.size, accents.map { it.label }.toSet().size)
    }

    @Test
    fun isGlassReflectsSelectedMode() {
        val original = AppTheme.mode
        try {
            AppTheme.mode = ThemeMode.DEFAULT
            assertFalse(AppTheme.isGlass)
            AppTheme.mode = ThemeMode.LIQUID_GLASS
            assertTrue(AppTheme.isGlass)
        } finally {
            AppTheme.mode = original
        }
    }
}
