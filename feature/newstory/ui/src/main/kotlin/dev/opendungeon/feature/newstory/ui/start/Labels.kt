package dev.opendungeon.feature.newstory.ui.start

import androidx.annotation.StringRes
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.feature.newstory.domain.CardKind
import dev.opendungeon.feature.newstory.domain.TextPart
import dev.opendungeon.feature.newstory.ui.R

@StringRes
internal fun TextPart.labelRes(): Int = when (this) {
    TextPart.Instructions -> R.string.part_instructions
    TextPart.AuthorsNote -> R.string.part_authors_note
    TextPart.Essentials -> R.string.part_essentials
}

@StringRes
internal fun CardKind.labelRes(): Int = when (this) {
    CardKind.You -> R.string.card_you
    CardKind.Person -> R.string.card_person
    CardKind.Place -> R.string.card_place
    CardKind.Group -> R.string.card_group
    CardKind.Thing -> R.string.card_thing
    CardKind.Lore -> R.string.card_lore
}

@StringRes
internal fun CardTemplate.Kind.labelRes(): Int = when (this) {
    CardTemplate.Kind.You -> R.string.card_you
    CardTemplate.Kind.Person -> R.string.card_person
    CardTemplate.Kind.Place -> R.string.card_place
    CardTemplate.Kind.Faction -> R.string.card_group
    CardTemplate.Kind.Thing -> R.string.card_thing
    CardTemplate.Kind.Species -> R.string.card_species
    CardTemplate.Kind.WorldRule -> R.string.card_world_rule
}

@StringRes
internal fun ContentLimits.Desire.labelRes(): Int = when (this) {
    ContentLimits.Desire.Unspoken -> R.string.desire_unspoken
    ContentLimits.Desire.Close -> R.string.desire_close
    ContentLimits.Desire.AllTheWay -> R.string.desire_all_the_way
}

@StringRes
internal fun ContentLimits.Violence.labelRes(): Int = when (this) {
    ContentLimits.Violence.Offstage -> R.string.violence_offstage
    ContentLimits.Violence.Felt -> R.string.violence_felt
    ContentLimits.Violence.Shown -> R.string.violence_shown
}
