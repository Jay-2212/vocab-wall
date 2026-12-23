package com.jaybharti.vocabwall.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure JVM test of the impression report body sent to `POST /api/words/{id}/shown`. */
class ShownBodyTest {

    @Test fun emptyWhenNothingGiven() {
        assertEquals("{}", VocabApi.shownBody(null, null))
    }

    @Test fun carriesVisibleMsAndIsoTime() {
        assertEquals(
            "{\"visible_ms\":12345,\"shown_at\":\"2026-12-23T10:00:00Z\"}",
            VocabApi.shownBody(12_345L, 1_798_020_000_000L),
        )
    }

    @Test fun clampsVisibleMs() {
        assertEquals("{\"visible_ms\":0}", VocabApi.shownBody(-5L, null))
        assertEquals("{\"visible_ms\":${VocabApi.MAX_VISIBLE_MS}}", VocabApi.shownBody(Long.MAX_VALUE, null))
    }
}
