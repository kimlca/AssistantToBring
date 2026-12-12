package io.github.kimlca.assistanttobring.bring

import io.github.kimlca.assistanttobring.bring.BringItemMapper.Mapped
import org.junit.Assert.assertEquals
import org.junit.Test

class BringItemMapperTest {

    private val de = BringCatalog.Dictionary(
        "de-DE",
        mapOf("Rahm" to "Sahne", "Milch" to "Milch", "Eier" to "Eier", "Rüebli" to "Karotten", "Tomaten" to "Tomaten"),
    )

    private fun map(text: String, extra: String? = null) = BringItemMapper.map(text, extra, de)

    @Test
    fun `a catalog article in any case`() {
        assertEquals(Mapped("Rahm", "", true), map("sahne"))
        assertEquals(Mapped("Rüebli", "", true), map("  Karotten "))
        assertEquals(Mapped("Milch", "", true), map("MILCH"))
    }

    @Test
    fun `quantity before or after a catalog article becomes the specification`() {
        assertEquals(Mapped("Milch", "2 Liter", true), map("2 Liter Milch"))
        assertEquals(Mapped("Milch", "2 l", true), map("2 l milch"))
        assertEquals(Mapped("Eier", "10", true), map("10 Eier"))
        assertEquals(Mapped("Tomaten", "500g", true), map("500g Tomaten"))
        assertEquals(Mapped("Milch", "1,5 Liter", true), map("Milch 1,5 Liter"))
        assertEquals(Mapped("Eier", "6 Stk.", true), map("6 Stk. Eier"))
    }

    @Test
    fun `comma and parenthesis split off details`() {
        assertEquals(Mapped("Milch", "laktosefrei", true), map("Milch, laktosefrei"))
        assertEquals(Mapped("Rahm", "zum Kochen", true), map("Sahne (zum Kochen)"))
    }

    @Test
    fun `anything else goes over whole, without guessing`() {
        assertEquals(Mapped("2 Avocados", "", false), map("2 Avocados"))
        assertEquals(Mapped("Hafermilch Barista", "", false), map("Hafermilch  Barista"))
        assertEquals(Mapped("Brot, dunkel", "", false), map("Brot, dunkel"))
        assertEquals(Mapped("Bio Milch", "", false), map("Bio Milch"))
    }

    @Test
    fun `details from the source are kept`() {
        assertEquals(Mapped("Milch", "2", true), map("Milch", "2"))
        assertEquals(Mapped("Milch", "2 Liter, frisch", true), map("2 Liter Milch", "frisch"))
        assertEquals(Mapped("Avocados", "reif", false), map("Avocados", " reif "))
    }

    @Test
    fun `without dictionary the text goes over unchanged`() {
        assertEquals(Mapped("2 Liter Milch", "", false), BringItemMapper.map("2 Liter Milch", null, BringCatalog.Dictionary.EMPTY))
    }
}
