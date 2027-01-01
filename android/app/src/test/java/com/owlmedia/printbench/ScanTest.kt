package com.owlmedia.printbench

import com.google.zxing.*
import org.junit.Assert.*
import org.junit.Test

class ScanTest {
    private class Picture(val width: Int, val height: Int, val dark: (Int, Int) -> Boolean) {
        fun turned() = Picture(height, width) { x, y -> dark(y, height - 1 - x) }

        /** Camera rows are often padded to a wider stride. */
        fun read(): String? {
            val stride = width + 24
            val luma = ByteArray(stride * height) { 90 }
            for (y in 0 until height) for (x in 0 until width)
                luma[y * stride + x] = if (dark(x, y)) 40 else -56
            return readCode(luma, stride, width, height)
        }
    }

    private fun picture(code: String, format: BarcodeFormat): Picture {
        val square = format == BarcodeFormat.QR_CODE
        val matrix = MultiFormatWriter().encode(code, format, 340, if (square) 340 else 120)
        return Picture(640, 480) { x, y ->
            val (left, top) = x - 150 to y - 70
            left in 0 until matrix.width && top in 0 until matrix.height && matrix.get(left, top)
        }
    }

    @Test
    fun codesAreReadHoweverThePhoneIsHeld() {
        val label = "https://bench.example.org/s/ABCDEF1"
        for ((code, format) in
            listOf(
                "5901234123457" to BarcodeFormat.EAN_13,
                "96385074" to BarcodeFormat.EAN_8,
                label to BarcodeFormat.QR_CODE,
            )) {
            var picture = picture(code, format)
            repeat(4) { turn ->
                assertEquals("$format turned $turn times", code, picture.read())
                picture = picture.turned()
            }
        }
        // A UPC barcode reads as the 13-digit form of the same number.
        assertEquals("0198973776067", picture("198973776067", BarcodeFormat.UPC_A).read())
    }

    @Test
    fun otherCodesOnABoxAreIgnored() {
        assertNull(picture("https://shop.example.org/pla", BarcodeFormat.QR_CODE).read())
        assertNull(picture("SN-0042", BarcodeFormat.QR_CODE).read())
        assertNull(Picture(640, 480) { _, _ -> false }.read())
    }
}
