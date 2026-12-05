package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Character

/** What a person is called wherever the cast tells a story: their name, else their role. */
public object EnsembleNames {
    public fun of(person: Character): String = EnsembleText.nameOf(person)
}
