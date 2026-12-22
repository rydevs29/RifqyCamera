package com.rifqydev.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

class GcamConfigManager(private val context: Context) {

    data class GcamConfigProfile(
        val configName: String = "Default",
        val isLoaded: Boolean = false,
        val hdrPlusEnabled: Boolean = true,
        val frameCount: Int = 7,
        val exposureCompensation: Int = 0,
        val antiBandingMode: Int = 3,
        val useHevcVideo: Boolean = false,
        val manualFocusNear: Float = 0.833f,
        val awbProfile: String = "AUTO",
        val dirtyLensDetector: Boolean = true,
        val selfieMirror: Boolean = true,
        val libPatcherEnabled: Boolean = false,
        val sharpnessBoost: Float = 1.0f,
        val saturationBoost: Float = 1.0f,
        val lumaDenoiseStrength: Float = 0.0f,
        val dehazeContrast: Float = 1.0f,
        val lightShadowLift: Boolean = false,
        val rawKeyCount: Int = 0
    )

    private val prefs = context.getSharedPreferences("RifqyGcamConfigPrefs", Context.MODE_PRIVATE)
    private val configDir = File(context.filesDir, "gcam_configs").apply { mkdirs() }
    private val activeConfigFile = File(configDir, "active_gcam_config.xml")

    var activeProfile: GcamConfigProfile = GcamConfigProfile()
        private set

    init {
        loadSavedConfig()
    }

    /**
     * Mengimpor file Config GCam (.xml) dari penyimpanan perangkat (termasuk format pixel(dft).xml)
     */
    fun importFromUri(uri: Uri): Result<GcamConfigProfile> {
        return try {
            val fileName = resolveDisplayName(uri) ?: "CustomConfig.xml"
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return Result.failure(IllegalArgumentException("Tidak dapat membaca file XML"))

            inputStream.use { input ->
                FileOutputStream(activeConfigFile).use { output ->
                    input.copyTo(output)
                }
            }

            val parsed = FileInputStream(activeConfigFile).use { stream ->
                parseGcamXml(stream, fileName)
            }

            activeProfile = parsed
            prefs.edit().putString("active_config_name", fileName).apply()
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Memuat ulang Config GCam tersimpan saat aplikasi dibuka
     */
    fun loadSavedConfig(): GcamConfigProfile {
        val savedName = prefs.getString("active_config_name", null)
        if (savedName != null && activeConfigFile.exists()) {
            try {
                FileInputStream(activeConfigFile).use { stream ->
                    activeProfile = parseGcamXml(stream, savedName)
                }
            } catch (_: Exception) {
                activeProfile = GcamConfigProfile()
            }
        } else {
            activeProfile = GcamConfigProfile()
        }
        return activeProfile
    }

    /**
     * Menghapus Config GCam aktif dan kembali ke profil bawaan RifqyCamera
     */
    fun resetConfig(): GcamConfigProfile {
        if (activeConfigFile.exists()) {
            activeConfigFile.delete()
        }
        prefs.edit().remove("active_config_name").apply()
        activeProfile = GcamConfigProfile()
        return activeProfile
    }

    /**
     * Parser XML standar GCam (<map> -> <string>, <int>, <boolean>, <long>)
     */
    private fun parseGcamXml(inputStream: InputStream, configName: String): GcamConfigProfile {
        val stringMap = HashMap<String, String>()
        val boolMap = HashMap<String, Boolean>()
        val intMap = HashMap<String, Int>()

        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, "UTF-8")

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                val tag = parser.name
                val keyName = parser.getAttributeValue(null, "name")
                if (!keyName.isNullOrEmpty()) {
                    when (tag) {
                        "string" -> {
                            val text = parser.nextText()?.trim() ?: ""
                            stringMap[keyName] = text
                        }
                        "boolean" -> {
                            val value = parser.getAttributeValue(null, "value")
                            boolMap[keyName] = value.equals("true", ignoreCase = true)
                        }
                        "int" -> {
                            val value = parser.getAttributeValue(null, "value")?.toIntOrNull()
                            if (value != null) intMap[keyName] = value
                        }
                    }
                }
            }
            eventType = parser.next()
        }

        val totalKeys = stringMap.size + boolMap.size + intMap.size
        if (totalKeys == 0) {
            throw IllegalArgumentException("File XML tidak berisi konfigurasi kamera yang valid")
        }

        val hdrPlus = (stringMap["pref_camera_hdr_plus_key"] ?: "on").equals("on", ignoreCase = true)
        val frameCount = (stringMap["frame_count_key_0"]
            ?: stringMap["frame_count_key"]
            ?: "7").toIntOrNull()?.coerceIn(1, 45) ?: 7

        val expComp = (stringMap["expcomp_key_0"]
            ?: stringMap["expcomp_key"]
            ?: "0").toIntOrNull()?.coerceIn(-6, 6) ?: 0

        val antiBanding = (stringMap["a_banding_key"] ?: "3").toIntOrNull() ?: 3
        val hevc = (stringMap["pref_video_hevc_setting_key"] ?: "0") == "1"
        val mfNear = (stringMap["manual_focus_near_key"] ?: "0.833").toFloatOrNull()?.coerceIn(0.1f, 10.0f) ?: 0.833f
        val awbProfile = stringMap["gawb_key_0"]
            ?: stringMap["gawb_key"]
            ?: "AUTO"

        val dirtyLens = (stringMap["pref_dirty_lens_detector_key"] ?: "1") == "1"
        val selfieMirror = (stringMap["pref_camera_selfie_mirror_key"] ?: "1") == "1"

        val libPatcherOn = (stringMap["ptchr_enable_key_0"] == "1") ||
            (stringMap["ptchr_main_global_settings_key_0"] == "1")

        // Pemetaan parameter Lib Patcher GCam ke skala pemrosesan gambar RifqyCamera
        val sharpKey = stringMap["ptchr_sharpness_key_0"] ?: stringMap["ptchr_sharpness_key"] ?: "OFF"
        val satKey = stringMap["ptchr_saturation_key_0"] ?: stringMap["ptchr_saturation2_key_0"] ?: "OFF"
        val lumaNoiseKey = stringMap["ptchr_lumanoise_key_0"] ?: stringMap["ptchr_noisereduction_key_0"] ?: "OFF"
        val dehazeKey = stringMap["ptchr_dehazedexpo_key_0"] ?: stringMap["ptchr_dehazedexpo_key"] ?: "OFF"
        val lightShadowOn = (stringMap["ptchr_light_shadow_key_0"] == "1") ||
            (stringMap["ptchr_ldr_hdr_key_0"] == "1")

        val sharpnessBoost = if (libPatcherOn && sharpKey.isNotEmpty() && !sharpKey.equals("OFF", true)) {
            1.18f
        } else {
            1.0f
        }

        val saturationBoost = if (libPatcherOn && satKey.isNotEmpty() && !satKey.equals("OFF", true)) {
            1.12f
        } else {
            1.0f
        }

        val denoiseStrength = if (libPatcherOn && lumaNoiseKey.isNotEmpty() && !lumaNoiseKey.equals("OFF", true)) {
            0.35f
        } else {
            0.0f
        }

        val dehazeContrast = if (libPatcherOn && dehazeKey.isNotEmpty() && !dehazeKey.equals("OFF", true)) {
            1.10f
        } else {
            1.0f
        }

        return GcamConfigProfile(
            configName = configName,
            isLoaded = true,
            hdrPlusEnabled = hdrPlus,
            frameCount = frameCount,
            exposureCompensation = expComp,
            antiBandingMode = antiBanding,
            useHevcVideo = hevc,
            manualFocusNear = mfNear,
            awbProfile = awbProfile,
            dirtyLensDetector = dirtyLens,
            selfieMirror = selfieMirror,
            libPatcherEnabled = libPatcherOn,
            sharpnessBoost = sharpnessBoost,
            saturationBoost = saturationBoost,
            lumaDenoiseStrength = denoiseStrength,
            dehazeContrast = dehazeContrast,
            lightShadowLift = lightShadowOn,
            rawKeyCount = totalKeys
        )
    }

    /**
     * Menerapkan profil warna, kontras dehaze, dan HDR shadow-lift dari Config GCam XML ke hasil foto
     */
    fun applyConfigToBitmap(source: Bitmap): Bitmap {
        val profile = activeProfile
        if (!profile.isLoaded || !profile.libPatcherEnabled) return source

        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val combinedMatrix = ColorMatrix()

        // 1. Saturasi dari Lib Patcher GCam
        if (profile.saturationBoost != 1.0f) {
            val satMatrix = ColorMatrix()
            satMatrix.setSaturation(profile.saturationBoost)
            combinedMatrix.postConcat(satMatrix)
        }

        // 2. Kontras Dehaze & Light/Shadow HDR+
        val contrast = profile.dehazeContrast
        val lift = if (profile.lightShadowLift) 6f else 0f
        val offset = (-0.5f * contrast + 0.5f) * 255f + lift
        val toneMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, offset,
                0f, contrast, 0f, 0f, offset,
                0f, 0f, contrast, 0f, offset,
                0f, 0f, 0f, 1f, 0f
            )
        )
        combinedMatrix.postConcat(toneMatrix)

        paint.colorFilter = ColorMatrixColorFilter(combinedMatrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    /**
     * Ringkasan singkat status Config GCam untuk ditampilkan di menu Pengaturan (tanpa emoji)
     */
    fun getSummaryText(): String {
        val p = activeProfile
        if (!p.isLoaded) return "Config GCam: Default (Belum ada XML)"
        val hevcTag = if (p.useHevcVideo) "HEVC" else "H.264"
        val patchTag = if (p.libPatcherEnabled) "LibPatcher ON" else "Standard"
        return "${p.configName} (${p.rawKeyCount} keys | HDR+ ${p.frameCount}f | $patchTag | $hevcTag)"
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
