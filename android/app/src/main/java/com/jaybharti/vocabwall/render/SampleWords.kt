package com.jaybharti.vocabwall.render

/** Hand-picked samples for onboarding, previews and screenshot tests. */
object SampleWords {

    val laconic = RenderWord(
        word = "laconic",
        partOfSpeech = "adjective",
        definition = "Using very few words; concise to the point of seeming curt.",
        example = "His laconic reply, ‘Fine,’ ended the debate.",
    )

    val obsequious = RenderWord(
        word = "obsequious",
        partOfSpeech = "adjective",
        definition = "Excessively eager to please or obey; fawning.",
        example = "The obsequious waiter hovered at every table, praising each order.",
    )

    val incontrovertible = RenderWord(
        word = "incontrovertible",
        partOfSpeech = "adjective",
        definition = "Not able to be denied or disputed; beyond question.",
        example = "The fingerprints were incontrovertible proof that she had been there.",
    )

    val sanguine = RenderWord(
        word = "sanguine",
        partOfSpeech = "adjective",
        definition = "Cheerfully optimistic, especially in a difficult situation.",
        example = "She remained sanguine about the results despite the tough paper.",
    )

    val ephemeral = RenderWord(
        word = "ephemeral",
        partOfSpeech = "adjective",
        definition = "Lasting for a very short time.",
        example = "Fame on social media is often ephemeral.",
    )

    val alacrity = RenderWord(
        word = "alacrity",
        partOfSpeech = "noun",
        definition = "Brisk and cheerful readiness.",
        example = "He accepted the invitation with alacrity.",
    )

    val tipDefinitely = RenderWord(
        word = "'Definitely' options are usually traps",
        partOfSpeech = null,
        definition = "In Indian LR sets, an option claiming something must definitely be true " +
            "is rarely correct unless every case forces it.",
        example = null,
        isTip = true,
        tag = "LR",
    )

    val all: List<RenderWord> = listOf(laconic, obsequious, incontrovertible, sanguine, ephemeral, alacrity)
}
