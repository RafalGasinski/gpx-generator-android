package pl.example.gpxgenerator.model

import org.junit.Assert.*
import org.junit.Test

class CoordinateInputTest {
    @Test fun `coordinate pairs accept dot decimal comma decimal and common separators`() {
        for (text in listOf("49.5, 20.25", "49.5 20.25", "49,5;20,25", "49,5 20,25")) {
            assertEquals(GeoPoint(49.5,20.25), CoordinateInput.parseOrNull(text))
        }
    }
    @Test fun `addresses with numbers are not parsed as coordinates`() {
        assertNull(CoordinateInput.parseOrNull("Kraków 50, ulica 20"))
        assertNull(CoordinateInput.parseOrNull("32-400 Myślenice"))
        assertNull(CoordinateInput.parseOrNull("49.5,20.2,30.0"))
    }
    @Test fun `out of range coordinate pair reports error instead of becoming a place query`() {
        assertThrows(IllegalArgumentException::class.java) { CoordinateInput.parseOrNull("91, 20") }
    }
}
