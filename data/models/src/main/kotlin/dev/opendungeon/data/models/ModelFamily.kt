package dev.opendungeon.data.models

import dev.opendungeon.core.model.ModelId

/** A family of models: one author's, whose model slugs match [slug]. */
internal class ModelFamily(private val author: String, slug: String) {
    private val slug = Regex(slug)

    /** Whether [id] is one of the family's, `:variant` suffix included. */
    fun includes(id: ModelId): Boolean {
        val parts = id.value.split('/', limit = 2)
        return parts.size == 2 && parts[0] == author && slug.containsMatchIn(parts[1])
    }
}

/** The families worth writing stories with, whatever OpenRouter's usage says this week. */
internal val StoryFamilies: List<ModelFamily> = listOf(
    ModelFamily("anthropic", "sonnet"),
    ModelFamily("anthropic", "haiku"),
    ModelFamily("deepseek", "^deepseek-"),
    // Not glm-…-legal, tuned for legal work.
    ModelFamily("z-ai", "^glm-(?!.*legal)"),
    // Hy3, Hy4 and their flash versions; not hy-mt, which only translates.
    ModelFamily("tencent", "^hy\\d"),
    ModelFamily("minimax", "^minimax-"),
    // Not gemini-…-customtools, tuned for tool calls.
    ModelFamily("google", "^gemini-(?!.*customtools)"),
    // Not kimi-…-code.
    ModelFamily("moonshotai", "^kimi-(?!.*code)"),
)
