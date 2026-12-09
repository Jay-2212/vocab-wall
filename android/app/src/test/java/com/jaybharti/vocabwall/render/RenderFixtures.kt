package com.jaybharti.vocabwall.render

/** Words used by the renderer layout and screenshot tests. */
object RenderFixtures {

    val laconic = SampleWords.laconic
    val obsequious = SampleWords.obsequious
    val incontrovertible = SampleWords.incontrovertible

    val obsequiousness = RenderWord(
        word = "obsequiousness",
        partOfSpeech = "noun",
        definition = "The quality of being excessively eager to please or obey.",
        example = "His obsequiousness toward the manager embarrassed the whole team.",
    )

    val pusillanimous = RenderWord(
        word = "pusillanimous",
        partOfSpeech = "adjective",
        definition = "Showing a lack of courage or determination; timid.",
        example = "The pusillanimous committee postponed the decision yet again.",
    )

    val longDefinition = RenderWord(
        word = "verisimilitude",
        partOfSpeech = "noun",
        definition = "The appearance of being true or real, especially in a work of fiction, " +
            "achieved through convincing detail, consistent characters and a setting that feels " +
            "lived in rather than invented for the occasion.",
        example = "The novelist spent years in the archives so that every courtroom scene, every letter " +
            "and every half-remembered conversation would carry an unmistakable verisimilitude for readers.",
    )

    val noExample = RenderWord(
        word = "sanguine",
        partOfSpeech = null,
        definition = "Cheerfully optimistic, especially in a difficult situation.",
        example = null,
    )

    val twoWords = RenderWord(
        word = "non sequitur",
        partOfSpeech = "noun",
        definition = "A conclusion or statement that does not logically follow from what came before.",
        example = "His reply about the weather was a complete non sequitur.",
    )

    val hyphenated = RenderWord(
        word = "self-abnegation",
        partOfSpeech = "noun",
        definition = "The denial or abasement of oneself.",
        example = null,
    )

    /** The sample tip from the spec: short title, one-sentence body, no example. */
    val tip = SampleWords.tipDefinitely

    /** Server maxima: title 80 characters, body 220 characters, plus an example. */
    val tipLong = RenderWord(
        word = "Never trust an option that says always, never, only or definitely without checking",
        partOfSpeech = null,
        definition = "Absolute words make an option easy to break with a single counter-example. " +
            "Test the extreme claim against every case in the passage before you pick it, and keep " +
            "the moderate option for last.",
        example = "Option C says the author must always agree, but paragraph two shows one exception.",
        isTip = true,
        tag = "Grammar",
    )

    val tipNoTag = RenderWord(
        word = "Read the last line of the passage twice",
        partOfSpeech = null,
        definition = "Authors often hide the real conclusion in the closing sentence.",
        example = "Check it against each option before you eliminate anything.",
        isTip = true,
        tag = null,
    )

    val tipNoExample = RenderWord(
        word = "Eliminate before you choose",
        partOfSpeech = null,
        definition = "Cross out the two worst options first; the answer is usually easier to see among the rest.",
        example = null,
        isTip = true,
        tag = "Quant",
    )

    val tips: List<RenderWord> = listOf(tip, tipLong, tipNoTag, tipNoExample)

    val all: List<RenderWord> = listOf(
        laconic, obsequious, incontrovertible, obsequiousness, pusillanimous,
        longDefinition, noExample, twoWords, hyphenated,
    )
}
