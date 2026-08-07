package com.dc34.imageapp.image

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

enum class GrayscaleMode(val displayName: String) {
    LUMINANCE("Luminance (ITU-R BT.601)"),
    AVERAGE("Average (R+G+B)/3"),
    DESATURATION("Desaturation (Min+Max)/2"),
    RED_CHANNEL("Red Channel"),
    GREEN_CHANNEL("Green Channel"),
    BLUE_CHANNEL("Blue Channel")
}

enum class DitherAlgorithm(val displayName: String) {
    FLOYD_STEINBERG("Floyd-Steinberg"),
    ATKINSON("Atkinson"),
    BURKES("Burkes"),
    STUCKI("Stucki"),
    BAYER_4X4("Bayer Ordered 4x4"),
    THRESHOLD("Threshold (50%)")
}

object ImageProcessor {

    const val EXPECTED_WIDTH = 128
    const val EXPECTED_HEIGHT = 128
    const val TOTAL_PIXELS = EXPECTED_WIDTH * EXPECTED_HEIGHT // 16384
    const val TOTAL_BYTES = TOTAL_PIXELS / 8 // 2048
    const val CHUNK_DATA_SIZE = 64
    const val NUM_CHUNKS = TOTAL_BYTES / CHUNK_DATA_SIZE // 32
    const val CHUNK_HDR_SIZE = 2 // u16 index
    const val CHUNK_CRC_SIZE = 4 // u32 crc32
    const val CHUNK_WIRE_SIZE = CHUNK_HDR_SIZE + CHUNK_DATA_SIZE + CHUNK_CRC_SIZE // 70

    // 4x4 Bayer Dithering Matrix normalized to 0..255
    private val BAYER_MATRIX_4X4 = arrayOf(
        intArrayOf(  0, 128,  32, 160),
        intArrayOf(192,  64, 224,  96),
        intArrayOf( 48, 176,  16, 144),
        intArrayOf(240, 112, 208,  80)
    )

    /**
     * Resizes and converts a given bitmap to a 128x128 1-bit black & white bitmap
     * using the specified grayscaling technique and dithering algorithm.
     */
    fun processAndDither(
        input: Bitmap,
        grayscaleMode: GrayscaleMode = GrayscaleMode.LUMINANCE,
        ditherAlgorithm: DitherAlgorithm = DitherAlgorithm.FLOYD_STEINBERG
    ): Bitmap {
        val scaled = Bitmap.createScaledBitmap(input, EXPECTED_WIDTH, EXPECTED_HEIGHT, true)
        val width = EXPECTED_WIDTH
        val height = EXPECTED_HEIGHT

        // Extract pixels & compute grayscale buffer according to requested mode
        val gray = FloatArray(width * height)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)

            gray[i] = when (grayscaleMode) {
                GrayscaleMode.LUMINANCE -> 0.299f * r + 0.587f * g + 0.114f * b
                GrayscaleMode.AVERAGE -> (r + g + b) / 3f
                GrayscaleMode.DESATURATION -> (maxOf(r, g, b) + minOf(r, g, b)) / 2f
                GrayscaleMode.RED_CHANNEL -> r.toFloat()
                GrayscaleMode.GREEN_CHANNEL -> g.toFloat()
                GrayscaleMode.BLUE_CHANNEL -> b.toFloat()
            }
        }

        val bwPixels = IntArray(width * height)

        when (ditherAlgorithm) {
            DitherAlgorithm.THRESHOLD -> {
                for (i in gray.indices) {
                    bwPixels[i] = if (gray[i] < 128f) Color.BLACK else Color.WHITE
                }
            }
            DitherAlgorithm.BAYER_4X4 -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        val idx = y * width + x
                        val threshold = BAYER_MATRIX_4X4[y % 4][x % 4]
                        bwPixels[idx] = if (gray[idx] < threshold) Color.BLACK else Color.WHITE
                    }
                }
            }
            DitherAlgorithm.FLOYD_STEINBERG -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        val idx = y * width + x
                        val oldPixel = gray[idx].coerceIn(0f, 255f)
                        val newPixel = if (oldPixel < 128f) 0f else 255f
                        val err = oldPixel - newPixel

                        bwPixels[idx] = if (newPixel == 0f) Color.BLACK else Color.WHITE

                        if (x + 1 < width) gray[idx + 1] += err * (7f / 16f)
                        if (x - 1 >= 0 && y + 1 < height) gray[idx + width - 1] += err * (3f / 16f)
                        if (y + 1 < height) gray[idx + width] += err * (5f / 16f)
                        if (x + 1 < width && y + 1 < height) gray[idx + width + 1] += err * (1f / 16f)
                    }
                }
            }
            DitherAlgorithm.ATKINSON -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        val idx = y * width + x
                        val oldPixel = gray[idx].coerceIn(0f, 255f)
                        val newPixel = if (oldPixel < 128f) 0f else 255f
                        val err = (oldPixel - newPixel) / 8f

                        bwPixels[idx] = if (newPixel == 0f) Color.BLACK else Color.WHITE

                        if (x + 1 < width) gray[idx + 1] += err
                        if (x + 2 < width) gray[idx + 2] += err
                        if (x - 1 >= 0 && y + 1 < height) gray[idx + width - 1] += err
                        if (y + 1 < height) gray[idx + width] += err
                        if (x + 1 < width && y + 1 < height) gray[idx + width + 1] += err
                        if (y + 2 < height) gray[idx + 2 * width] += err
                    }
                }
            }
            DitherAlgorithm.BURKES -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        val idx = y * width + x
                        val oldPixel = gray[idx].coerceIn(0f, 255f)
                        val newPixel = if (oldPixel < 128f) 0f else 255f
                        val err = oldPixel - newPixel

                        bwPixels[idx] = if (newPixel == 0f) Color.BLACK else Color.WHITE

                        if (x + 1 < width) gray[idx + 1] += err * (8f / 32f)
                        if (x + 2 < width) gray[idx + 2] += err * (4f / 32f)
                        if (x - 2 >= 0 && y + 1 < height) gray[idx + width - 2] += err * (2f / 32f)
                        if (x - 1 >= 0 && y + 1 < height) gray[idx + width - 1] += err * (4f / 32f)
                        if (y + 1 < height) gray[idx + width] += err * (8f / 32f)
                        if (x + 1 < width && y + 1 < height) gray[idx + width + 1] += err * (4f / 32f)
                        if (x + 2 < width && y + 1 < height) gray[idx + width + 2] += err * (2f / 32f)
                    }
                }
            }
            DitherAlgorithm.STUCKI -> {
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        val idx = y * width + x
                        val oldPixel = gray[idx].coerceIn(0f, 255f)
                        val newPixel = if (oldPixel < 128f) 0f else 255f
                        val err = oldPixel - newPixel

                        bwPixels[idx] = if (newPixel == 0f) Color.BLACK else Color.WHITE

                        // Row y
                        if (x + 1 < width) gray[idx + 1] += err * (8f / 42f)
                        if (x + 2 < width) gray[idx + 2] += err * (4f / 42f)

                        // Row y+1
                        if (y + 1 < height) {
                            if (x - 2 >= 0) gray[idx + width - 2] += err * (2f / 42f)
                            if (x - 1 >= 0) gray[idx + width - 1] += err * (4f / 42f)
                            gray[idx + width] += err * (8f / 42f)
                            if (x + 1 < width) gray[idx + width + 1] += err * (4f / 42f)
                            if (x + 2 < width) gray[idx + width + 2] += err * (2f / 42f)
                        }

                        // Row y+2
                        if (y + 2 < height) {
                            if (x - 2 >= 0) gray[idx + 2 * width - 2] += err * (1f / 42f)
                            if (x - 1 >= 0) gray[idx + 2 * width - 1] += err * (2f / 42f)
                            gray[idx + 2 * width] += err * (4f / 42f)
                            if (x + 1 < width) gray[idx + 2 * width + 1] += err * (2f / 42f)
                            if (x + 2 < width) gray[idx + 2 * width + 2] += err * (1f / 42f)
                        }
                    }
                }
            }
        }

        val resultBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        resultBitmap.setPixels(bwPixels, 0, width, 0, 0, width, height)
        return resultBitmap
    }

    /**
     * Converts 128x128 B&W bitmap into 2048 bytes payload matching send_image.py:
     * 1. Flip horizontally
     * 2. Convert to 1-bit (black -> 1, white -> 0)
     * 3. Pack MSB-first into 512 u32s
     * 4. Reverse each group-of-4 words
     * 5. Serialize as big-endian u32 bytes
     */
    fun imageToBytes(bwBitmap: Bitmap): ByteArray {
        val width = EXPECTED_WIDTH
        val height = EXPECTED_HEIGHT

        val pixels = IntArray(width * height)
        bwBitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        // 1. Flip horizontally
        val flippedPixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val srcIdx = y * width + x
                val dstIdx = y * width + (width - 1 - x)
                flippedPixels[dstIdx] = pixels[srcIdx]
            }
        }

        // 2 & 3. Convert to 1-bit (black -> 1, white -> 0) and pack MSB-first into 512 u32s
        val packed = IntArray(512)
        var current = 0
        var count = 0
        var packedIdx = 0

        for (p in flippedPixels) {
            // Check if pixel is black (or near black)
            val isBlack = (Color.red(p) < 128)
            val bit = if (isBlack) 1 else 0
            current = current or (bit shl (31 - count))
            count++
            if (count == 32) {
                packed[packedIdx++] = current
                current = 0
                count = 0
            }
        }
        if (count > 0 && packedIdx < 512) {
            packed[packedIdx] = current
        }

        // 4. Reverse each group-of-4 words: packed[i*4+3], packed[i*4+2], packed[i*4+1], packed[i*4+0]
        val reordered = IntArray(512)
        for (i in 0 until (512 / 4)) {
            val base = i * 4
            reordered[base + 0] = packed[base + 3]
            reordered[base + 1] = packed[base + 2]
            reordered[base + 2] = packed[base + 1]
            reordered[base + 3] = packed[base + 0]
        }

        // 5. Serialize as big-endian u32 bytes
        val buffer = ByteBuffer.allocate(TOTAL_BYTES)
        buffer.order(ByteOrder.BIG_ENDIAN)
        for (word in reordered) {
            buffer.putInt(word)
        }
        return buffer.array()
    }

    /**
     * Build a 70-byte chunk: u16 index (big-endian) || 64-byte data || u32 crc32 (big-endian).
     */
    fun makeChunk(index: Int, chunkData: ByteArray): ByteArray {
        require(chunkData.size == CHUNK_DATA_SIZE) { "Chunk data must be 64 bytes" }

        val payload = ByteArray(CHUNK_HDR_SIZE + CHUNK_DATA_SIZE)
        // Header: u16 index big-endian
        payload[0] = ((index shr 8) and 0xFF).toByte()
        payload[1] = (index and 0xFF).toByte()

        System.arraycopy(chunkData, 0, payload, CHUNK_HDR_SIZE, CHUNK_DATA_SIZE)

        // CRC-32 over bytes [0:66]
        val crc = CRC32()
        crc.update(payload)
        val crcValue = crc.value and 0xFFFFFFFFL

        val wire = ByteArray(CHUNK_WIRE_SIZE)
        System.arraycopy(payload, 0, wire, 0, payload.size)

        // CRC u32 big-endian
        wire[66] = ((crcValue shr 24) and 0xFF).toByte()
        wire[67] = ((crcValue shr 16) and 0xFF).toByte()
        wire[68] = ((crcValue shr 8) and 0xFF).toByte()
        wire[69] = (crcValue and 0xFF).toByte()

        return wire
    }

    /**
     * Build base64 formatted "image <base64>\n" string for a chunk.
     */
    fun formatChunkCommand(index: Int, chunkData: ByteArray): String {
        val wire = makeChunk(index, chunkData)
        val encoded = Base64.encodeToString(wire, Base64.NO_WRAP)
        return "image $encoded\n"
    }

    /**
     * Clear command string.
     */
    fun formatClearCommand(): String {
        return "image clear\n"
    }
}
