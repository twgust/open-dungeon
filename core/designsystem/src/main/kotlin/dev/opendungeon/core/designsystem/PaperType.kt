package dev.opendungeon.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Newsreader for the app's headings and pills, Literata for the story's own words, and DM Sans for the small
 * things the app says. Newsreader is a variable face with an optical size axis: headings take its display cut,
 * finer and tighter, and pills its text cut, sturdier at small sizes.
 */
public object PaperFonts {
    /** Newsreader's display cut, for prompts, names and other words set large. */
    public val Display: FontFamily = newsreader(DISPLAY_OPTICAL_SIZE)

    /** Newsreader's text cut, for pills and the short lines set at reading sizes. */
    public val Serif: FontFamily = newsreader(TEXT_OPTICAL_SIZE)

    /** Literata, made for reading at length on a screen: open, sturdy letters that hold up in long passages. */
    public val Reading: FontFamily = FontFamily(
        Font(R.font.literata, FontWeight.Normal, FontStyle.Normal, variationSettings = weight(REGULAR)),
        Font(R.font.literata_italic, FontWeight.Normal, FontStyle.Italic, variationSettings = weight(REGULAR)),
    )

    public val Sans: FontFamily = FontFamily(
        Font(R.font.dm_sans, FontWeight.Normal, variationSettings = weight(REGULAR)),
        Font(R.font.dm_sans, FontWeight.Medium, variationSettings = weight(MEDIUM)),
    )

    private fun newsreader(opticalSize: Float) = FontFamily(
        Font(R.font.newsreader, FontWeight.Normal, FontStyle.Normal, variationSettings = cut(REGULAR, opticalSize)),
        Font(R.font.newsreader, FontWeight.Medium, FontStyle.Normal, variationSettings = cut(MEDIUM, opticalSize)),
        Font(
            R.font.newsreader_italic,
            FontWeight.Normal,
            FontStyle.Italic,
            variationSettings = cut(REGULAR, opticalSize),
        ),
    )

    private fun weight(value: Int) = FontVariation.Settings(FontVariation.weight(value))

    private fun cut(weight: Int, opticalSize: Float) = FontVariation.Settings(
        FontVariation.weight(weight),
        FontVariation.Setting(OPTICAL_SIZE_AXIS, opticalSize),
    )
}

@Immutable
public data class PaperType(
    /** A step's prompt: "twisted by", "Maturity". */
    val prompt: TextStyle,
    val pill: TextStyle,
    /** The player's own pill and anything else in their voice. */
    val own: TextStyle,
    val body: TextStyle,
    /** The story's own words as they are read: its beats, and the player's turns among them. */
    val story: TextStyle,
    val cardName: TextStyle,
    val cardText: TextStyle,
    /** Small capitals over a value: "YOU", "WANTS". */
    val label: TextStyle,
    val button: TextStyle,
    val caption: TextStyle,
) {
    /** The sentence so far, smaller the longer it gets so it never crowds the prompt. */
    public fun lead(length: Int): TextStyle = serif(
        size = when {
            length < SHORT_LEAD -> 30.sp
            length < MEDIUM_LEAD -> 23.sp
            else -> 19.sp
        },
        lineHeight = 1.25.em,
        family = PaperFonts.Display,
    )

    public companion object {
        private const val SHORT_LEAD = 30
        private const val MEDIUM_LEAD = 90

        public val Default: PaperType = PaperType(
            prompt = serif(40.sp, 1.1.em, italic = true, family = PaperFonts.Display),
            pill = serif(20.sp, 1.15.em),
            own = serif(18.sp, 1.25.em, italic = true),
            body = serif(18.sp, 1.3.em),
            story = TextStyle(fontFamily = PaperFonts.Reading, fontSize = 18.sp, lineHeight = 1.6.em),
            cardName = serif(30.sp, 1.05.em, family = PaperFonts.Display),
            cardText = serif(15.sp, 1.35.em),
            label = TextStyle(fontFamily = PaperFonts.Sans, fontSize = 10.5.sp, letterSpacing = 0.18.em),
            button = TextStyle(fontFamily = PaperFonts.Sans, fontSize = 14.sp),
            caption = TextStyle(fontFamily = PaperFonts.Sans, fontSize = 12.sp),
        )

        private fun serif(
            size: TextUnit,
            lineHeight: TextUnit,
            italic: Boolean = false,
            family: FontFamily = PaperFonts.Serif,
        ) = TextStyle(
            fontFamily = family,
            fontSize = size,
            lineHeight = lineHeight,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        )
    }
}

private const val REGULAR = 400
private const val MEDIUM = 500
private const val OPTICAL_SIZE_AXIS = "opsz"

/** Newsreader's largest optical size, drawn for headlines. */
private const val DISPLAY_OPTICAL_SIZE = 72f

/** An optical size for words set around 18 to 20sp. */
private const val TEXT_OPTICAL_SIZE = 20f
