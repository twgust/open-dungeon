package dev.opendungeon.core.model

/**
 * The use cases OpenRouter keeps a usage shortlist for (`category` on `GET /models`). Only the ones the app asks for
 * are listed.
 */
public enum class ModelCategory(public val wireName: String) {
    Roleplay("roleplay"),
}
