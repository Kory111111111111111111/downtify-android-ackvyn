package com.henriquesebastiao.downtify.core.data.mixes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MixSaveDecodeTest {
    @Test
    fun corruptCheckpointDoesNotThrow() {
        assertNull(decodeMixSave("not json"))
        assertNull(decodeMixSave("{}"))
        assertNull(decodeMixSave("{\"name\":false}"))
        assertEquals(MixSaveState("Mix", emptyList()), decodeMixSave("{\"name\":\"Mix\",\"songs\":[]}"))
    }
}
