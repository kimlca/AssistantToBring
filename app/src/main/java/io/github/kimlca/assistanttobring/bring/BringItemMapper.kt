package io.github.kimlca.assistanttobring.bring

/**
 * Turns a line from Keep or Alexa into a Bring! item: catalog article plus
 * specification where that is clear, otherwise the whole text as a free item.
 * Deliberately cautious: a text is only split when the remaining name is a
 * catalog article, so nothing gets cut off by guesswork.
 */
object BringItemMapper {

    data class Mapped(
        /** What goes to Bring! as `itemId`: a catalog key, or the text itself. */
        val itemId: String,
        val spec: String,
        /** [itemId] is a catalog article (Bring! shows it with an icon). */
        val catalog: Boolean,
    )

    private const val NUMBER = """\d+(?:[.,/]\d+)?"""
    private const val UNIT =
        """(?:x|×|g|gr|gramm|kg|kilo|l|ltr|liter|ml|cl|dl|stk|stück|st|pck|pack|packs?|packung(?:en)?|""" +
            """dosen?|flaschen?|becher|glas|gläser|bund|beutel|tüten?|kisten?|rollen?|tafeln?|netze?|schalen?|""" +
            """lb|lbs|oz|pcs|pieces?|bottles?|cans?|bags?|boxe?s?|jars?|cartons?)"""
    private val QUANTITY = Regex("""$NUMBER\s*(?:$UNIT\.?)?""", RegexOption.IGNORE_CASE)
    private val LEADING = Regex("""^(${QUANTITY.pattern})\s+(.+)$""", RegexOption.IGNORE_CASE)
    private val TRAILING = Regex("""^(.+?)\s+(${QUANTITY.pattern})$""", RegexOption.IGNORE_CASE)
    private val PARENTHESIS = Regex("""^(.+?)\s*\((.+)\)$""")
    private val SPACES = Regex("""\s+""")

    /** [extraSpec]: details the source keeps apart, such as Alexa's quantity or note. */
    fun map(text: String, extraSpec: String?, dictionary: BringCatalog.Dictionary): Mapped {
        val clean = text.trim().replace(SPACES, " ")
        val extra = extraSpec?.trim().orEmpty()
        dictionary.catalogKey(clean)?.let { return Mapped(it, extra, catalog = true) }

        fun tryPair(name: String, spec: String): Mapped? =
            dictionary.catalogKey(name)?.let { Mapped(it, join(spec, extra), catalog = true) }

        LEADING.matchEntire(clean)?.let { m -> tryPair(m.groupValues[2], m.groupValues[1])?.let { return it } }
        TRAILING.matchEntire(clean)?.let { m -> tryPair(m.groupValues[1], m.groupValues[2])?.let { return it } }
        PARENTHESIS.matchEntire(clean)?.let { m -> tryPair(m.groupValues[1], m.groupValues[2])?.let { return it } }
        val comma = clean.indexOf(',')
        if (comma > 0) tryPair(clean.substring(0, comma), clean.substring(comma + 1))?.let { return it }
        return Mapped(clean, extra, catalog = false)
    }

    private fun join(vararg parts: String) = parts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
}
