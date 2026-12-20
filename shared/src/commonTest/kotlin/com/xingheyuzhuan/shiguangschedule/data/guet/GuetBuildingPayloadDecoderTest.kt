package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GuetBuildingPayloadDecoderTest {
    @Test fun decodesOnlyTheObservedBuildingFieldsAndKeepsSourceCrsUnknown() {
        // Synthetic protobuf fixture: tags 3 (name), 11/12 (double latitude/longitude).
        val building = byteArrayOf(0x1a, 0x05, 0x47, 0x55, 0x45, 0x54, 0x31,
            0x59, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x24, 0x40,
            0x61, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x4e, 0x40)
        val payload = byteArrayOf(0x0a, building.size.toByte()) + building + byteArrayOf(0x10, 0x01)

        val decoded = GuetBuildingPayloadDecoder.decode(payload)
        assertEquals(1, decoded.reportedTotal)
        assertEquals(listOf(GuetRawBuildingPoint("GUET1", 10.0, 60.0)), decoded.buildings)
    }

    @Test fun rejectsEmptyTransportBodyBeforeTreatingItAsZeroBuildings() {
        assertFailsWith<IllegalArgumentException> {
            GuetBuildingPayloadDecoder.decode(byteArrayOf())
        }
        assertEquals(0, GuetBuildingPayloadDecoder.decode(byteArrayOf(0x10, 0x00)).reportedTotal)
    }

    @Test fun rejectsBadCoordinateAndTruncatedWireData() {
        val invalidLatitude = byteArrayOf(0x1a, 0x01, 0x58, 0x59,
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x59, 0x40,
            0x61, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x4e, 0x40)
        assertFailsWith<IllegalArgumentException> {
            GuetBuildingPayloadDecoder.decode(byteArrayOf(0x0a, invalidLatitude.size.toByte()) + invalidLatitude)
        }
        assertFailsWith<IllegalArgumentException> { GuetBuildingPayloadDecoder.decode(byteArrayOf(0x0a, 0x05, 0x1a)) }
    }
}
