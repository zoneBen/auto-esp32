package com.mrcong.amapbridge.amap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BroadcastParserTest {
    @Test
    fun parsesKeyTypeAndKeepsAllValueTypes() {
        val extras = mapOf<String, Any?>(
            "KEY_TYPE" to 10001,
            "SEG_REMAIN_DIS" to 36,
            "SEG_REMAIN_DIS_AUTO" to "36米",
            "CAR_LATITUDE" to 30.2741,
            "NEW_ICON" to 3,
            "flag" to true,
            "big" to 4294967296L,
            "SAPA_NAME" to "null",
            "list" to listOf(1, 2),
        )
        val event = BroadcastParser.parseExtras(AmapActions.ACTION_SEND, extras, 1234L)
        assertEquals(1234L, event.ts)
        assertEquals(10001, event.keyType)
        assertEquals("AUTONAVI_STANDARD_BROADCAST_SEND", event.action)

        val typed = event.typedExtras().associateBy { it.key }
        assertEquals(9, typed.size)
        assertEquals("int", typed.getValue("KEY_TYPE").type)
        assertEquals("int", typed.getValue("SEG_REMAIN_DIS").type)
        assertEquals("String", typed.getValue("SEG_REMAIN_DIS_AUTO").type)
        assertEquals("36米", typed.getValue("SEG_REMAIN_DIS_AUTO").value)
        assertEquals("double", typed.getValue("CAR_LATITUDE").type)
        assertEquals("boolean", typed.getValue("flag").type)
        assertEquals("long", typed.getValue("big").type)
        assertEquals("4294967296", typed.getValue("big").value)
        assertEquals("[1, 2]", typed.getValue("list").value)
    }

    @Test
    fun missingKeyTypeDefaultsToZero() {
        val e = BroadcastParser.parseExtras("SOME_ACTION", mapOf("X" to 1), 5L)
        assertEquals(0, e.keyType)
    }

    @Test
    fun typeNamesCoverArraysAndNull() {
        assertEquals("null", AmapEvent.typeName(null))
        assertEquals("int[]", AmapEvent.typeName(intArrayOf(1, 2)))
        assertEquals("byte[]", AmapEvent.typeName(byteArrayOf(1)))
        assertEquals("Array", AmapEvent.typeName(arrayOf("a")))
        assertEquals("[1, 2]", AmapEvent.valueToString(intArrayOf(1, 2)))
        assertEquals("null", AmapEvent.valueToString(null))
    }

    @Test
    fun extraMapConversions() {
        val t = ExtraMap(
            mapOf(
                "SAPA_NAME" to "null",
                "NEXT_ROAD_NAME" to "人民路",
                "EMPTY" to "",
                "SPEED_STR" to "42",
                "D" to 1.5,
                "L" to 9L,
                "B" to true,
                "BAD" to "abc",
            ),
        )
        assertEquals("null", t.string("SAPA_NAME"))
        assertEquals("人民路", t.string("NEXT_ROAD_NAME"))
        assertNull(t.string("EMPTY"))
        assertEquals(42, t.int("SPEED_STR"))
        assertEquals(1, t.int("D"))
        assertEquals(9L, t.long("L"))
        assertEquals(1, t.int("B"))
        assertNull(t.int("BAD"))
        assertNull(t.int("MISSING"))
        assertEquals(1.5, t.double("D")!!, 1e-9)
        assertEquals(true, t.bool("B"))
        assertEquals(true, t.bool("BAD") != true)
    }
}
