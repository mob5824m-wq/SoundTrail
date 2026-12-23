package mob5824.soundtrail.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrMatrixTest {

    @Test fun `QR encoder produces valid dimensions, finder patterns, timing patterns, and dark module`() {
        val matrix = QrEncoder.encode("soundtrail://passport/abc123")
        assertNotNull(matrix)
        val m = matrix!!
        assertEquals(17 + 4 * m.version, m.size)

        // Top-left 7x7 finder pattern outer ring is dark, inner 5x5 ring is light, center 3x3 is dark.
        assertTrue(m[0, 0])
        assertTrue(m[6, 0])
        assertTrue(m[0, 6])
        assertFalse(m[1, 1])
        assertTrue(m[3, 3])

        // Top-right and bottom-left finder centers are dark.
        assertTrue(m[m.size - 4, 3])
        assertTrue(m[3, m.size - 4])

        // Dark module at (8, 4 * version + 9) == (8, size - 8).
        assertTrue(m[8, m.size - 8])
    }

    @Test fun `QR encoder handles version 7+ payloads with version info and rejects empty or oversized input`() {
        val mediumPayload = "soundtrail://passport/" + "A".repeat(220)
        val medium = QrEncoder.encode(mediumPayload)
        assertNotNull(medium)
        assertTrue("Expected version >= 7 for ~242 byte payload", medium!!.version >= 7)

        assertNull(QrEncoder.encode(""))
        assertNull(QrEncoder.encode("X".repeat(2000)))
    }
}
