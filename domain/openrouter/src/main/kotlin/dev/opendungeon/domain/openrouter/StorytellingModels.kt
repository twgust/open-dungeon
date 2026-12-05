package dev.opendungeon.domain.openrouter

import dev.opendungeon.core.model.ModelId

/**
 * Which of a catalog's models are worth writing stories with: the focused list the picker opens on. Where that judgement
 * comes from, be it named families, OpenRouter's categories or anything later, is the implementation's business.
 */
public interface StorytellingModels {

    /**
     * The ids, out of [catalog], worth writing stories with. Never fails: a source out of reach only leaves its own
     * suggestions out, so a later call may answer with more.
     */
    public suspend fun among(catalog: Catalog): Set<ModelId>
}
