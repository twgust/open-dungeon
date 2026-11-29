package dev.opendungeon.tools.continuity.context

/**
 * [inner], with every in-story beat narrated in voices: the narrator writes the beat but not what the people in
 * the scene say, and each of them answers in a call of their own, built from what [inner] gives that person. It
 * tests whether a narrator that knows everything stops leaking through the people it voices (finding 4 of the
 * context write-up) once it no longer voices them.
 */
internal class VoicedPolicy(val inner: ContextPolicy) : ContextPolicy by inner {
    override val name: String = inner.name + SUFFIX

    companion object {
        const val SUFFIX = "!voices"
    }
}
