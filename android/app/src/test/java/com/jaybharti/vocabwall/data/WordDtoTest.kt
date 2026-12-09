package com.jaybharti.vocabwall.data

import com.jaybharti.vocabwall.render.toRenderWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Pure JVM tests of the REST payload parsing and the DTO to entity to render mapping. */
class WordDtoTest {

    private fun parse(body: String) = VocabApi.parseWords(body)

    @Test
    fun itemWithoutKindIsAWord() {
        val body = """{"count":1,"words":[{"id":1,"word":"laconic","definition":"Using few words.","part_of_speech":"adjective"}]}"""
        val dto = parse(body).words.single()
        assertEquals("word", dto.kind)
        val entity = dto.toEntity()
        assertEquals(KIND_WORD, entity.kind)
        assertFalse(entity.isTip)
    }

    @Test
    fun itemWithKindWordIsAWord() {
        val body = """{"words":[{"id":1,"kind":"word","word":"laconic","definition":"d"}]}"""
        assertEquals("word", parse(body).words.single().kind)
    }

    @Test
    fun itemWithKindTipIsATip() {
        val body = """
            {"count":1,"words":[{"id":7,"kind":"tip","word":"'Definitely' options are usually traps",
            "definition":"Rarely correct unless every case forces it.","part_of_speech":"LR","example":null}]}
        """.trimIndent()
        val dto = parse(body).words.single()
        assertEquals("tip", dto.kind)
        val entity = dto.toEntity()
        assertTrue(entity.isTip)
        assertEquals("LR", entity.partOfSpeech)
        assertNull(entity.example)
    }

    @Test
    fun nullOrUnknownKindFallsBackToWord() {
        val nullKind = parse("""{"words":[{"id":1,"kind":null,"word":"a","definition":"b"}]}""").words.single()
        assertEquals("word", nullKind.kind)
        val unknown = parse("""{"words":[{"id":2,"kind":"quote","word":"a","definition":"b"}]}""").words.single()
        assertFalse(unknown.toEntity().isTip)
    }

    @Test
    fun mixedListKeepsOrderAndKinds() {
        val body = """
            {"count":3,"words":[
              {"id":1,"word":"a","definition":"b"},
              {"id":2,"kind":"tip","word":"t","definition":"u"},
              {"id":3,"kind":"word","word":"c","definition":"d","unknown_field":true}]}
        """.trimIndent()
        val kinds = parse(body).words.map { it.toEntity().kind }
        assertEquals(listOf("word", "tip", "word"), kinds)
    }

    @Test(expected = IOException::class)
    fun malformedBodyThrowsIoException() {
        parse("not json")
    }

    @Test
    fun tipMapsToRenderTipWithTag() {
        val tip = WordEntity(
            id = 9, word = " Title ", definition = " Body ", example = " Eg ", partOfSpeech = " LR ",
            source = null, addedAt = "", timesShown = 0, known = false, score = 1.0, kind = KIND_TIP,
        ).toRenderWord()
        assertTrue(tip.isTip)
        assertEquals("LR", tip.tag)
        assertNull(tip.partOfSpeech)
        assertEquals("Title", tip.word)
        assertEquals("Body", tip.definition)
        assertEquals("Eg", tip.example)
    }

    @Test
    fun wordMapsToRenderWordWithPartOfSpeechAndNoTag() {
        val word = WordEntity(
            id = 1, word = "laconic", definition = "d", example = null, partOfSpeech = "adjective",
            source = null, addedAt = "", timesShown = 0, known = false, score = 1.0,
        ).toRenderWord()
        assertFalse(word.isTip)
        assertNull(word.tag)
        assertEquals("adjective", word.partOfSpeech)
    }
}
