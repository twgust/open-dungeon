package dev.opendungeon.core.model

/**
 * How a story set up by the old creation wizard reads as plot essentials. The wizard kept its genres, twist, tone,
 * setting and premise apart; a story now keeps what is always true of it as one text, so stored stories, backups and
 * synced copies from before are read into one in the same words wherever they are read.
 */
public object LegacySetup {

    /** The essentials for the old choices: a labelled line for each one made, then the premise. */
    public fun essentials(
        genres: List<String>,
        twist: String?,
        tone: String?,
        setting: String?,
        premise: String?,
    ): String {
        val lines = listOfNotNull(
            genres.map(String::trim).filter(String::isNotEmpty).takeIf { it.isNotEmpty() }?.let {
                "Genre: ${it.joinToString(", ")}"
            },
            twist.line("Twist"),
            tone.line("Tone"),
            setting.line("Setting"),
        )
        val about = premise?.trim()?.takeIf(String::isNotEmpty)
        return listOfNotNull(lines.joinToString("\n").takeIf(String::isNotEmpty), about).joinToString("\n\n")
    }

    private fun String?.line(label: String): String? = this?.trim()?.takeIf(String::isNotEmpty)?.let { "$label: $it" }
}
