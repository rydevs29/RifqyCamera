package com.rifqydev.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.floor

class LutManager(private val context: Context) {

    enum class LutPreset(val label: String, val previewOverlayColor: Int) {
        NONE("NONE", Color.TRANSPARENT),
        CINEMA_TEAL("CINEMA", Color.argb(26, 0, 145, 165)),
        FUJI_CLASSIC("FUJI", Color.argb(24, 45, 130, 95)),
        KODAK_WARM("KODAK", Color.argb(30, 235, 165, 55)),
        LEICA_CONTRAST("LEICA", Color.argb(26, 35, 35, 45)),
        LOG_FLAT("LOG", Color.argb(30, 140, 140, 140)),
        CUSTOM_CUBE("CUSTOM", Color.argb(18, 255, 214, 0))
    }

    data class CubeLutData(
        val title: String,
        val size: Int,
        val table: FloatArray
    )

    private val prefs = context.getSharedPreferences("RifqyLutPrefs", Context.MODE_PRIVATE)
    private val lutDir = File(context.filesDir, "luts").apply { mkdirs() }
    private val customLutFile = File(lutDir, "active_custom.cube")

    var activePreset: LutPreset = LutPreset.NONE
        private set

    var customLut: CubeLutData? = null
        private set

    init {
        loadSavedState()
    }

    private fun loadSavedState() {
        val savedName = prefs.getString("custom_lut_name", null)
        if (savedName != null && customLutFile.exists()) {
            try {
                FileInputStream(customLutFile).use { stream ->
                    customLut = parseCubeStream(stream, savedName)
                }
            } catch (_: Exception) {
                customLut = null
            }
        }
        val savedPresetName = prefs.getString("active_lut_preset", LutPreset.NONE.name)
        activePreset = try {
            val preset = LutPreset.valueOf(savedPresetName ?: LutPreset.NONE.name)
            if (preset == LutPreset.CUSTOM_CUBE && customLut == null) LutPreset.NONE else preset
        } catch (_: Exception) {
            LutPreset.NONE
        }
    }

    fun selectPreset(preset: LutPreset) {
        activePreset = if (preset == LutPreset.CUSTOM_CUBE && customLut == null) {
            LutPreset.NONE
        } else {
            preset
        }
        prefs.edit().putString("active_lut_preset", activePreset.name).apply()
    }

    fun cycleNextPreset(): LutPreset {
        val available = if (customLut != null) {
            LutPreset.values().toList()
        } else {
            LutPreset.values().filter { it != LutPreset.CUSTOM_CUBE }
        }
        val nextIdx = (available.indexOf(activePreset) + 1) % available.size
        selectPreset(available[nextIdx])
        return activePreset
    }

    /**
     * Mengimpor file Adobe 3D LUT (.cube) dari penyimpanan HP (mendukung grid 17x17x17, 33x33x33, dll.)
     */
    fun importCubeFromUri(uri: Uri): Result<CubeLutData> {
        return try {
            val fileName = resolveDisplayName(uri) ?: "Custom.cube"
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return Result.failure(IllegalArgumentException("Tidak dapat membuka file .cube"))

            inputStream.use { input ->
                FileOutputStream(customLutFile).use { output ->
                    input.copyTo(output)
                }
            }

            val parsed = FileInputStream(customLutFile).use { stream ->
                parseCubeStream(stream, fileName.removeSuffix(".cube"))
            }

            customLut = parsed
            prefs.edit().putString("custom_lut_name", parsed.title).apply()
            selectPreset(LutPreset.CUSTOM_CUBE)
            Result.success(parsed)
        } catch (e: Exception) {
            if (customLutFile.exists()) customLutFile.delete()
            Result.failure(e)
        }
    }

    fun clearCustomLut() {
        if (customLutFile.exists()) customLutFile.delete()
        customLut = null
        prefs.edit().remove("custom_lut_name").apply()
        if (activePreset == LutPreset.CUSTOM_CUBE) {
            selectPreset(LutPreset.NONE)
        }
    }

    fun getActiveLabel(): String {
        return if (activePreset == LutPreset.CUSTOM_CUBE && customLut != null) {
            val title = customLut!!.title
            if (title.length > 8) title.substring(0, 8).uppercase() else title.uppercase()
        } else {
            activePreset.label
        }
    }

    fun getSummaryText(): String {
        val custom = customLut
        return if (custom != null) {
            "Custom LUT: ${custom.title} (${custom.size}x${custom.size}x${custom.size})"
        } else {
            "Custom LUT: Belum ada file .cube diimpor"
        }
    }

    /**
     * Parser standar Adobe 3D LUT (.cube)
     */
    private fun parseCubeStream(inputStream: InputStream, fallbackTitle: String): CubeLutData {
        var title = fallbackTitle
        var lutSize = 0
        val values = ArrayList<Float>()

        BufferedReader(InputStreamReader(inputStream)).use { reader ->
            var line: String? = reader.readLine()
            while (line != null) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    line = reader.readLine()
                    continue
                }

                when {
                    trimmed.startsWith("TITLE", ignoreCase = true) -> {
                        val extracted = trimmed.substringAfter("TITLE", "")
                            .trim()
                            .trim('"')
                        if (extracted.isNotEmpty()) title = extracted
                    }
                    trimmed.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                        lutSize = trimmed.split(Regex("\\s+")).getOrNull(1)?.toIntOrNull() ?: 0
                    }
                    trimmed.startsWith("DOMAIN_MIN", ignoreCase = true) ||
                        trimmed.startsWith("DOMAIN_MAX", ignoreCase = true) ||
                        trimmed.startsWith("LUT_1D_SIZE", ignoreCase = true) -> {
                        // Metadata opsional diabaikan untuk grid 3D standar [0.0..1.0]
                    }
                    else -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.size >= 3) {
                            val r = parts[0].toFloatOrNull()
                            val g = parts[1].toFloatOrNull()
                            val b = parts[2].toFloatOrNull()
                            if (r != null && g != null && b != null) {
                                values.add(r.coerceIn(0f, 1f))
                                values.add(g.coerceIn(0f, 1f))
                                values.add(b.coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                line = reader.readLine()
            }
        }

        if (lutSize !in 2..65) {
            throw IllegalArgumentException("Ukuran LUT_3D_SIZE tidak valid ($lutSize)")
        }

        val expectedFloats = lutSize * lutSize * lutSize * 3
        if (values.size < expectedFloats) {
            throw IllegalArgumentException("Data warna .cube tidak lengkap (${values.size / 3} dari ${lutSize * lutSize * lutSize})")
        }

        val table = FloatArray(expectedFloats) { idx -> values[idx] }
        return CubeLutData(title = title, size = lutSize, table = table)
    }

    /**
     * Menerapkan Preset LUT Sinematik atau 3D LUT (.cube) kustom dengan Trilinear Interpolation ke Bitmap
     */
    fun applyLutToBitmap(
        source: Bitmap,
        preset: LutPreset = activePreset,
        intensity: Float = 1.0f
    ): Bitmap {
        if (preset == LutPreset.NONE || intensity <= 0.01f) return source

        if (preset == LutPreset.CUSTOM_CUBE) {
            val lut = customLut ?: return source
            return applyCube3DLut(source, lut, intensity.coerceIn(0f, 1f))
        }

        return applyBuiltinCinemaPreset(source, preset)
    }

    /**
     * Interpolasi Trilinear 3D untuk file Adobe .cube (urutan R tercepat -> G -> B)
     */
    private fun applyCube3DLut(source: Bitmap, lut: CubeLutData, intensity: Float): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)

        val size = lut.size
        val maxIdx = size - 1
        val table = lut.table
        val inv255 = 1f / 255f
        val invIntensity = 1f - intensity

        for (i in pixels.indices) {
            val pixel = pixels[i]
            val a = pixel ushr 24
            val origR = ((pixel ushr 16) and 0xFF) * inv255
            val origG = ((pixel ushr 8) and 0xFF) * inv255
            val origB = (pixel and 0xFF) * inv255

            val rScaled = origR * maxIdx
            val gScaled = origG * maxIdx
            val bScaled = origB * maxIdx

            val r0 = floor(rScaled).toInt().coerceIn(0, maxIdx)
            val g0 = floor(gScaled).toInt().coerceIn(0, maxIdx)
            val b0 = floor(bScaled).toInt().coerceIn(0, maxIdx)
            val r1 = (r0 + 1).coerceAtMost(maxIdx)
            val g1 = (g0 + 1).coerceAtMost(maxIdx)
            val b1 = (b0 + 1).coerceAtMost(maxIdx)

            val dr = rScaled - r0
            val dg = gScaled - g0
            val db = bScaled - b0

            val idx000 = ((b0 * size + g0) * size + r0) * 3
            val idx100 = ((b0 * size + g0) * size + r1) * 3
            val idx010 = ((b0 * size + g1) * size + r0) * 3
            val idx110 = ((b0 * size + g1) * size + r1) * 3
            val idx001 = ((b1 * size + g0) * size + r0) * 3
            val idx101 = ((b1 * size + g0) * size + r1) * 3
            val idx011 = ((b1 * size + g1) * size + r0) * 3
            val idx111 = ((b1 * size + g1) * size + r1) * 3

            // Trilinear Red
            val c00r = table[idx000] + (table[idx100] - table[idx000]) * dr
            val c10r = table[idx010] + (table[idx110] - table[idx010]) * dr
            val c01r = table[idx001] + (table[idx101] - table[idx001]) * dr
            val c11r = table[idx011] + (table[idx111] - table[idx011]) * dr
            val lutR = (c00r + (c10r - c00r) * dg) * (1f - db) + (c01r + (c11r - c01r) * dg) * db

            // Trilinear Green
            val c00g = table[idx000 + 1] + (table[idx100 + 1] - table[idx000 + 1]) * dr
            val c10g = table[idx010 + 1] + (table[idx110 + 1] - table[idx010 + 1]) * dr
            val c01g = table[idx001 + 1] + (table[idx101 + 1] - table[idx001 + 1]) * dr
            val c11g = table[idx011 + 1] + (table[idx111 + 1] - table[idx011 + 1]) * dr
            val lutG = (c00g + (c10g - c00g) * dg) * (1f - db) + (c01g + (c11g - c01g) * dg) * db

            // Trilinear Blue
            val c00b = table[idx000 + 2] + (table[idx100 + 2] - table[idx000 + 2]) * dr
            val c10b = table[idx010 + 2] + (table[idx110 + 2] - table[idx010 + 2]) * dr
            val c01b = table[idx001 + 2] + (table[idx101 + 2] - table[idx001 + 2]) * dr
            val c11b = table[idx011 + 2] + (table[idx111 + 2] - table[idx011 + 2]) * dr
            val lutB = (c00b + (c10b - c00b) * dg) * (1f - db) + (c01b + (c11b - c01b) * dg) * db

            val outR = ((origR * invIntensity + lutR * intensity) * 255f).toInt().coerceIn(0, 255)
            val outG = ((origG * invIntensity + lutG * intensity) * 255f).toInt().coerceIn(0, 255)
            val outB = ((origB * invIntensity + lutB * intensity) * 255f).toInt().coerceIn(0, 255)

            pixels[i] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
        }

        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        output.setPixels(pixels, 0, width, 0, 0, width, height)
        return output
    }

    private fun applyBuiltinCinemaPreset(source: Bitmap, preset: LutPreset): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val matrix = ColorMatrix()
        when (preset) {
            LutPreset.CINEMA_TEAL -> {
                matrix.set(
                    floatArrayOf(
                        1.12f, -0.04f, -0.04f, 0f, 4f,
                        -0.02f, 1.06f, 0.04f, 0f, 2f,
                        -0.06f, 0.08f, 1.14f, 0f, 10f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            LutPreset.FUJI_CLASSIC -> {
                matrix.set(
                    floatArrayOf(
                        1.04f, 0.02f, -0.02f, 0f, 4f,
                        -0.01f, 1.08f, 0.02f, 0f, 6f,
                        0.02f, 0.04f, 0.96f, 0f, 4f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            LutPreset.KODAK_WARM -> {
                matrix.set(
                    floatArrayOf(
                        1.18f, 0.04f, -0.02f, 0f, 10f,
                        0.02f, 1.06f, -0.02f, 0f, 4f,
                        -0.04f, -0.02f, 0.86f, 0f, -8f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            LutPreset.LEICA_CONTRAST -> {
                val c = 1.24f
                val t = (-0.5f * c + 0.5f) * 255f
                matrix.set(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            LutPreset.LOG_FLAT -> {
                val c = 0.78f
                val t = (-0.5f * c + 0.5f) * 255f + 8f
                val sat = ColorMatrix().apply { setSaturation(0.72f) }
                matrix.set(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                matrix.postConcat(sat)
            }
            else -> {}
        }

        paint.colorFilter = ColorMatrixColorFilter(matrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(nameIdx)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
