package com.rifqydev.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class LivePhotoHelper(private val context: Context) {

    private var activeLiveRecording: Recording? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    // Bersih 100% dari emoji (Ikon menggunakan Vector SVG ic_filter di XML)
    enum class ColorFilterType(val label: String, val overlayColor: Int) {
        NONE("NONE", Color.TRANSPARENT),
        VIVID("VIVID", Color.argb(22, 255, 110, 0)),
        WARM("WARM", Color.argb(38, 255, 160, 40)),
        COOL("COOL", Color.argb(38, 40, 150, 255)),
        MONO("MONO", Color.argb(85, 30, 30, 30))
    }

    enum class AspectRatioMode(val label: String) {
        RATIO_4_3("4:3"),
        RATIO_16_9("16:9"),
        RATIO_1_1("1:1"),
        RATIO_FULL("FULL")
    }

    // Free Frame Orientation untuk Foto, Portrait, & Night (bisa pilih arah horizontal/cinema meski HP dipegang tegak)
    enum class FreeFrameMode(val label: String, val guideLabel: String) {
        AUTO("FRAME", "AUTO FRAME"),
        HORIZ_16_9("16:9 H", "HORIZONTAL 16:9"),
        HORIZ_4_3("4:3 H", "HORIZONTAL 4:3"),
        CINEMA_21_9("21:9", "CINEMA 21:9 XPAN"),
        VERT_9_16("9:16 V", "VERTICAL 9:16"),
        SQUARE_1_1("1:1", "SQUARE 1:1")
    }

    /**
     * Mengambil Foto Biasa, Single-File Motion Photo (Live Photo 1 File Gabungan ala iPhone/Pixel),
     * Document Scan, Night Boost, atau Portrait Bokeh.
     */
    @SuppressLint("MissingPermission")
    fun capturePhotoOrLivePhoto(
        imageCapture: ImageCapture,
        videoCapture: VideoCapture<Recorder>?,
        isLivePhotoEnabled: Boolean,
        enableWatermark: Boolean = true,
        customWatermarkText: String = "Shot on RifqyCamera",
        jpegQuality: Int = 95,
        isFrontCamera: Boolean = false,
        extraDigitalZoom: Float = 1.0f,
        colorFilter: ColorFilterType = ColorFilterType.NONE,
        aspectRatioMode: AspectRatioMode = AspectRatioMode.RATIO_4_3,
        freeFrameMode: FreeFrameMode = FreeFrameMode.AUTO,
        isDocumentScanMode: Boolean = false,
        isNightMode: Boolean = false,
        isPortraitMode: Boolean = false,
        portraitBokehStrength: Float = 0.72f,
        focusNormX: Float = 0.5f,
        focusNormY: Float = 0.5f,
        lutManager: LutManager? = null,
        gcamConfigManager: GcamConfigManager? = null,
        onShutterEffect: () -> Unit,
        onStatusMessage: (String) -> Unit,
        onMediaSaved: ((Uri) -> Unit)? = null
    ) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val shouldEmbedMotionPhoto = isLivePhotoEnabled && !isDocumentScanMode && videoCapture != null
        val photoFileName = when {
            isDocumentScanMode -> "RIFQY_DOC_$timestamp"
            isNightMode -> "RIFQY_NIGHT_$timestamp"
            isPortraitMode -> "RIFQY_PORTRAIT_$timestamp"
            shouldEmbedMotionPhoto -> "MVIMG_$timestamp"
            else -> "RIFQY_IMG_$timestamp"
        }

        onShutterEffect()

        val mergeLock = Any()
        var pendingJpegBytes: ByteArray? = null
        var pendingMp4File: File? = null
        var videoFinished = !shouldEmbedMotionPhoto
        var photoFinished = false
        var finalized = false

        fun trySaveMergedMotionPhoto() {
            val jpegData: ByteArray?
            val mp4File: File?
            synchronized(mergeLock) {
                if (finalized || !photoFinished || !videoFinished) return
                finalized = true
                jpegData = pendingJpegBytes
                mp4File = pendingMp4File
            }

            if (jpegData == null) {
                mp4File?.delete()
                return
            }

            try {
                val mp4Bytes = if (mp4File != null && mp4File.exists() && mp4File.length() > 0L) {
                    mp4File.readBytes()
                } else {
                    null
                }

                val savedUri = if (mp4Bytes != null) {
                    val combinedBytes = buildSingleFileMotionPhoto(jpegData, mp4Bytes)
                    saveRawJpegBytesToGallery(combinedBytes, photoFileName)
                } else {
                    saveRawJpegBytesToGallery(jpegData, photoFileName)
                }

                if (savedUri != null) {
                    onMediaSaved?.invoke(savedUri)
                    if (mp4Bytes != null) {
                        onStatusMessage("Live Photo (1 File Motion Photo) Tersimpan!")
                    } else {
                        onStatusMessage("Foto tersimpan (${jpegQuality}%)")
                    }
                }
            } catch (e: Exception) {
                onStatusMessage("Gagal menyimpan Live Photo: ${e.localizedMessage}")
            } finally {
                mp4File?.delete()
            }
        }

        // 1. JIKA LIVE PHOTO AKTIF: Rekam klip video 2.4 detik ke file cache sementara untuk digabung ke JPEG
        if (shouldEmbedMotionPhoto && videoCapture != null) {
            onStatusMessage("LIVE PHOTO CAPTURING...")
            val tempMp4 = File(context.cacheDir, "rifqy_live_tmp_$timestamp.mp4")
            startTempMotionClip(
                videoCapture = videoCapture,
                outputFile = tempMp4,
                onClipComplete = { fileOrNull ->
                    synchronized(mergeLock) {
                        pendingMp4File = fileOrNull
                        videoFinished = true
                    }
                    trySaveMergedMotionPhoto()
                }
            )
        }

        // 2. AMBIL FOTO UTAMA & PROSES PIPELINE COMPUTATIONAL
        imageCapture.takePicture(
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        var bitmap = imageProxyToBitmap(image, isFrontCamera)

                        if (isDocumentScanMode) {
                            bitmap = applyDocumentScanCropAndEnhance(bitmap)
                        } else if (freeFrameMode != FreeFrameMode.AUTO) {
                            bitmap = applyFreeFrameCrop(bitmap, freeFrameMode)
                        } else {
                            bitmap = applyAspectRatioCrop(bitmap, aspectRatioMode)
                        }

                        if (extraDigitalZoom > 1.02f) {
                            bitmap = applySuperZoomCrop(bitmap, extraDigitalZoom)
                        }

                        if (isNightMode) {
                            bitmap = applyComputationalNightBoost(bitmap)
                        }

                        if (isPortraitMode && portraitBokehStrength > 0.05f) {
                            bitmap = applyPortraitBokehBlur(
                                source = bitmap,
                                strength = portraitBokehStrength,
                                focusX = focusNormX,
                                focusY = focusNormY
                            )
                        }

                        if (gcamConfigManager != null) {
                            bitmap = gcamConfigManager.applyConfigToBitmap(bitmap)
                        }

                        if (lutManager != null && lutManager.activePreset != LutManager.LutPreset.NONE) {
                            bitmap = lutManager.applyLutToBitmap(bitmap)
                        }

                        if (colorFilter != ColorFilterType.NONE) {
                            bitmap = applyColorFilterToBitmap(bitmap, colorFilter)
                        }

                        val finalBitmap = if (enableWatermark) {
                            val titleText = if (customWatermarkText.isBlank()) {
                                "Shot on RifqyCamera"
                            } else {
                                customWatermarkText.trim()
                            }
                            drawRifqyWatermark(bitmap, titleText)
                        } else {
                            bitmap
                        }

                        if (shouldEmbedMotionPhoto) {
                            val baos = ByteArrayOutputStream()
                            finalBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(70, 100), baos)
                            synchronized(mergeLock) {
                                pendingJpegBytes = baos.toByteArray()
                                photoFinished = true
                            }
                            trySaveMergedMotionPhoto()
                        } else {
                            val savedUri = saveBitmapToGallery(
                                bitmap = finalBitmap,
                                fileName = photoFileName,
                                isLive = false,
                                jpegQuality = jpegQuality.coerceIn(70, 100)
                            )
                            if (savedUri != null) {
                                onMediaSaved?.invoke(savedUri)
                                when {
                                    isDocumentScanMode -> onStatusMessage("Dokumen berhasil dipindai & disimpan!")
                                    isNightMode -> onStatusMessage("Night Photo tersimpan (${jpegQuality}%)")
                                    isPortraitMode -> onStatusMessage("Portrait Bokeh tersimpan (${jpegQuality}%)")
                                    else -> onStatusMessage("Foto tersimpan (${jpegQuality}%)")
                                }
                            }
                        }
                    } catch (e: Exception) {
                        onStatusMessage("Gagal memproses foto: ${e.localizedMessage}")
                        if (shouldEmbedMotionPhoto) {
                            synchronized(mergeLock) { photoFinished = true }
                            trySaveMergedMotionPhoto()
                        }
                    } finally {
                        image.close()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    onStatusMessage("Gagal memotret: ${exception.message}")
                    if (shouldEmbedMotionPhoto) {
                        synchronized(mergeLock) { photoFinished = true }
                        trySaveMergedMotionPhoto()
                    }
                }
            }
        )
    }

    /**
     * Menyimpan Bitmap langsung (Digunakan untuk fitur Video Snapshot, L-REC Horizontal Snapshot, Burst Mode, & Document Quick Scan)
     */
    fun saveDirectSnapshotBitmap(
        sourceBitmap: Bitmap,
        extraDigitalZoom: Float = 1.0f,
        enableWatermark: Boolean = true,
        customWatermarkText: String = "Shot on RifqyCamera",
        jpegQuality: Int = 95,
        colorFilter: ColorFilterType = ColorFilterType.NONE,
        isLandscapeHorizontalCrop: Boolean = false,
        freeFrameMode: FreeFrameMode = FreeFrameMode.AUTO,
        isDocumentScan: Boolean = false,
        lutManager: LutManager? = null,
        gcamConfigManager: GcamConfigManager? = null,
        onStatusMessage: (String) -> Unit,
        onMediaSaved: ((Uri) -> Unit)? = null
    ) {
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            var working = sourceBitmap.copy(Bitmap.Config.ARGB_8888, true)

            if (isLandscapeHorizontalCrop) {
                working = applyTrueHorizontal16By9Crop(working)
            } else if (isDocumentScan) {
                working = applyDocumentScanCropAndEnhance(working)
            } else if (freeFrameMode != FreeFrameMode.AUTO) {
                working = applyFreeFrameCrop(working, freeFrameMode)
            }

            if (extraDigitalZoom > 1.02f) {
                working = applySuperZoomCrop(working, extraDigitalZoom)
            }
            if (gcamConfigManager != null) {
                working = gcamConfigManager.applyConfigToBitmap(working)
            }
            if (lutManager != null && lutManager.activePreset != LutManager.LutPreset.NONE) {
                working = lutManager.applyLutToBitmap(working)
            }
            if (colorFilter != ColorFilterType.NONE) {
                working = applyColorFilterToBitmap(working, colorFilter)
            }
            if (enableWatermark) {
                val titleText = if (customWatermarkText.isBlank()) "Shot on RifqyCamera" else customWatermarkText.trim()
                working = drawRifqyWatermark(working, titleText)
            }

            val prefix = when {
                isDocumentScan -> "RIFQY_DOC_"
                isLandscapeHorizontalCrop -> "RIFQY_LREC_SNAP_"
                else -> "RIFQY_SNAP_"
            }

            val uri = saveBitmapToGallery(
                bitmap = working,
                fileName = "$prefix$timestamp",
                isLive = false,
                jpegQuality = jpegQuality.coerceIn(70, 100)
            )
            if (uri != null) {
                onMediaSaved?.invoke(uri)
                onStatusMessage(
                    if (isDocumentScan) "Hasil Scan Dokumen Tersimpan!" else "Snapshot tersimpan di Galeri!"
                )
            }
        } catch (e: Exception) {
            onStatusMessage("Gagal mengambil snapshot: ${e.localizedMessage}")
        }
    }

    /**
     * Merekam klip video pendek 2.4 detik ke file cache sementara untuk digabung ke dalam 1 file Motion Photo (.jpg)
     */
    @SuppressLint("MissingPermission")
    private fun startTempMotionClip(
        videoCapture: VideoCapture<Recorder>,
        outputFile: File,
        onClipComplete: (File?) -> Unit
    ) {
        try {
            activeLiveRecording?.stop()
            val fileOptions = FileOutputOptions.Builder(outputFile).build()
            var pending = videoCapture.output.prepareRecording(context, fileOptions)
            try {
                pending = pending.withAudioEnabled()
            } catch (_: Exception) {}

            activeLiveRecording = pending.start(ContextCompat.getMainExecutor(context)) { recordEvent ->
                when (recordEvent) {
                    is VideoRecordEvent.Start -> {
                        mainHandler.postDelayed({
                            try {
                                activeLiveRecording?.stop()
                            } catch (_: Exception) {}
                            activeLiveRecording = null
                        }, 2400)
                    }
                    is VideoRecordEvent.Finalize -> {
                        if (!recordEvent.hasError() && outputFile.exists() && outputFile.length() > 0L) {
                            onClipComplete(outputFile)
                        } else {
                            outputFile.delete()
                            onClipComplete(null)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            outputFile.delete()
            onClipComplete(null)
        }
    }

    /**
     * Menggabungkan JPEG + Metadata XMP Android Motion Photo 1.0 + Byte MP4 menjadi 1 file .jpg utuh (ala iPhone/Pixel)
     */
    private fun buildSingleFileMotionPhoto(jpegBytes: ByteArray, mp4Bytes: ByteArray): ByteArray {
        val mp4Length = mp4Bytes.size
        val xmpXml = """
            <x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Adobe XMP Core 5.1.0-jc003">
             <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
              <rdf:Description rdf:about=""
                xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
                xmlns:Container="http://ns.google.com/photos/1.0/container/"
                xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
                GCamera:MotionPhoto="1"
                GCamera:MotionPhotoVersion="1"
                GCamera:MotionPhotoPresentationTimestampUs="0"
                GCamera:MicroVideo="1"
                GCamera:MicroVideoVersion="1"
                GCamera:MicroVideoOffset="$mp4Length"
                GCamera:MicroVideoPresentationTimestampUs="0">
               <Container:Directory>
                <rdf:Seq>
                 <rdf:li rdf:parseType="Resource">
                  <Container:Item
                    Item:Mime="image/jpeg"
                    Item:Semantic="Primary"
                    Item:Length="0"
                    Item:Padding="0"/>
                 </rdf:li>
                 <rdf:li rdf:parseType="Resource">
                  <Container:Item
                    Item:Mime="video/mp4"
                    Item:Semantic="MotionPhoto"
                    Item:Length="$mp4Length"
                    Item:Padding="0"/>
                 </rdf:li>
                </rdf:Seq>
               </Container:Directory>
              </rdf:Description>
             </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent()

        val xmpHeader = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(StandardCharsets.UTF_8)
        val xmpBody = xmpXml.toByteArray(StandardCharsets.UTF_8)
        val segmentLength = 2 + xmpHeader.size + xmpBody.size

        val out = ByteArrayOutputStream(jpegBytes.size + segmentLength + 2 + mp4Bytes.size)
        if (jpegBytes.size >= 2 && jpegBytes[0] == 0xFF.toByte() && jpegBytes[1] == 0xD8.toByte()) {
            // Tulis SOI marker (FF D8)
            out.write(jpegBytes, 0, 2)
            // Sisipkan APP1 XMP segment (FF E1 + panjang + header + XMP)
            out.write(0xFF)
            out.write(0xE1)
            out.write((segmentLength ushr 8) and 0xFF)
            out.write(segmentLength and 0xFF)
            out.write(xmpHeader)
            out.write(xmpBody)
            // Tulis sisa body JPEG hingga EOI (FF D9)
            out.write(jpegBytes, 2, jpegBytes.size - 2)
        } else {
            out.write(jpegBytes)
        }
        // Gabungkan seluruh byte video MP4 tepat di belakang JPEG
        out.write(mp4Bytes)
        return out.toByteArray()
    }

    /**
     * Memotong foto sesuai mode Free Frame (Horizontal 16:9, Horizontal 4:3, Cinema 21:9, Vertical 9:16, atau 1:1)
     */
    fun applyFreeFrameCrop(source: Bitmap, mode: FreeFrameMode): Bitmap {
        val w = source.width
        val h = source.height
        return when (mode) {
            FreeFrameMode.AUTO -> source
            FreeFrameMode.HORIZ_16_9 -> applyTrueHorizontal16By9Crop(source)
            FreeFrameMode.HORIZ_4_3 -> {
                val cropW = w
                val cropH = (w * 3f / 4f).toInt().coerceIn(64, h)
                val startY = ((h - cropH) / 2).coerceAtLeast(0)
                Bitmap.createBitmap(source, 0, startY, cropW, cropH)
            }
            FreeFrameMode.CINEMA_21_9 -> {
                val cropW = w
                val cropH = (w * 9f / 21f).toInt().coerceIn(64, h)
                val startY = ((h - cropH) / 2).coerceAtLeast(0)
                Bitmap.createBitmap(source, 0, startY, cropW, cropH)
            }
            FreeFrameMode.VERT_9_16 -> {
                val cropH = h
                val cropW = (h * 9f / 16f).toInt().coerceIn(64, w)
                val startX = ((w - cropW) / 2).coerceAtLeast(0)
                Bitmap.createBitmap(source, startX, 0, cropW, cropH)
            }
            FreeFrameMode.SQUARE_1_1 -> {
                val size = min(w, h)
                val x = (w - size) / 2
                val y = (h - size) / 2
                Bitmap.createBitmap(source, x, y, size, size)
            }
        }
    }

    /**
     * Computational Night Mode Engine
     */
    private fun applyComputationalNightBoost(source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val gain = 1.24f
        val shadowLift = 22f
        val nightMatrix = ColorMatrix(
            floatArrayOf(
                gain, 0f, 0f, 0f, shadowLift,
                0f, gain, 0f, 0f, shadowLift,
                0f, 0f, gain * 1.03f, 0f, shadowLift + 2f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        val satMatrix = ColorMatrix().apply { setSaturation(1.12f) }
        nightMatrix.postConcat(satMatrix)

        paint.colorFilter = ColorMatrixColorFilter(nightMatrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    /**
     * Software Portrait Bokeh Engine
     */
    private fun applyPortraitBokehBlur(
        source: Bitmap,
        strength: Float,
        focusX: Float,
        focusY: Float
    ): Bitmap {
        val w = source.width
        val h = source.height
        val clampedStrength = strength.coerceIn(0.05f, 1.0f)

        val downFactor = (6f + clampedStrength * 14f).toInt().coerceIn(6, 20)
        val smallW = (w / downFactor).coerceAtLeast(24)
        val smallH = (h / downFactor).coerceAtLeast(24)
        val tiny = Bitmap.createScaledBitmap(source, smallW, smallH, true)
        val blurredSmall = fastBoxBlur(tiny, radius = (2 + (clampedStrength * 3f).toInt()).coerceIn(2, 5))
        val blurredBg = Bitmap.createScaledBitmap(blurredSmall, w, h, true)

        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawBitmap(blurredBg, 0f, 0f, null)

        val layerId = canvas.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        canvas.drawBitmap(source, 0f, 0f, null)

        val cx = focusX.coerceIn(0.15f, 0.85f) * w
        val cy = focusY.coerceIn(0.15f, 0.85f) * h
        val outerRadius = max(w, h) * (0.48f - clampedStrength * 0.12f)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            shader = RadialGradient(
                cx,
                cy,
                outerRadius.coerceAtLeast(64f),
                intArrayOf(Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0.0f, 0.52f, 1.0f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)
        canvas.restoreToCount(layerId)

        return output
    }

    private fun fastBoxBlur(source: Bitmap, radius: Int): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        val div = radius * 2 + 1
        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dx in -radius..radius) {
                    val sx = (x + dx).coerceIn(0, w - 1)
                    val p = src[rowOffset + sx]
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                dst[rowOffset + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
            }
        }

        for (x in 0 until w) {
            for (y in 0 until h) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -radius..radius) {
                    val sy = (y + dy).coerceIn(0, h - 1)
                    val p = dst[sy * w + x]
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                src[y * w + x] = (0xFF shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(src, 0, w, 0, 0, w, h)
        return out
    }

    fun applyTrueHorizontal16By9Crop(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w >= h) return source

        val cropW = w
        val cropH = (w * 9f / 16f).toInt().coerceIn(64, h)
        val startY = ((h - cropH) / 2).coerceAtLeast(0)
        return Bitmap.createBitmap(source, 0, startY, cropW, cropH)
    }

    fun applyDocumentScanCropAndEnhance(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height

        val cropW = (w * 0.78f).toInt().coerceIn(64, w)
        val cropH = (cropW * 4f / 3f).toInt().coerceIn(64, h)
        val startX = ((w - cropW) / 2).coerceAtLeast(0)
        val startY = ((h - cropH) / 2).coerceAtLeast(0)

        val cropped = Bitmap.createBitmap(source, startX, startY, cropW, cropH)

        val enhanced = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(enhanced)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val contrast = 1.28f
        val brightness = -18f
        val docMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(docMatrix)
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        return enhanced
    }

    private fun applySuperZoomCrop(source: Bitmap, factor: Float): Bitmap {
        val safeFactor = factor.coerceIn(1.0f, 15.0f)
        val w = source.width
        val h = source.height
        val cropW = (w / safeFactor).toInt().coerceAtLeast(64)
        val cropH = (h / safeFactor).toInt().coerceAtLeast(64)
        val startX = ((w - cropW) / 2).coerceAtLeast(0)
        val startY = ((h - cropH) / 2).coerceAtLeast(0)

        val cropped = Bitmap.createBitmap(source, startX, startY, cropW, cropH)
        return Bitmap.createScaledBitmap(cropped, w, h, true)
    }

    private fun imageProxyToBitmap(image: ImageProxy, isFrontCamera: Boolean): Bitmap {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)

        val originalBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val rotationDegrees = image.imageInfo.rotationDegrees

        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (isFrontCamera) {
            matrix.postScale(-1f, 1f, originalBitmap.width / 2f, originalBitmap.height / 2f)
        }

        return Bitmap.createBitmap(
            originalBitmap,
            0,
            0,
            originalBitmap.width,
            originalBitmap.height,
            matrix,
            true
        )
    }

    private fun applyAspectRatioCrop(source: Bitmap, mode: AspectRatioMode): Bitmap {
        val w = source.width
        val h = source.height
        return when (mode) {
            AspectRatioMode.RATIO_4_3, AspectRatioMode.RATIO_FULL -> source
            AspectRatioMode.RATIO_1_1 -> {
                val size = min(w, h)
                val x = (w - size) / 2
                val y = (h - size) / 2
                Bitmap.createBitmap(source, x, y, size, size)
            }
            AspectRatioMode.RATIO_16_9 -> {
                if (h >= w) {
                    val targetW = (h * 9f / 16f).toInt().coerceAtMost(w)
                    val x = (w - targetW) / 2
                    Bitmap.createBitmap(source, x, 0, targetW, h)
                } else {
                    val targetH = (w * 9f / 16f).toInt().coerceAtMost(h)
                    val y = (h - targetH) / 2
                    Bitmap.createBitmap(source, 0, y, w, targetH)
                }
            }
        }
    }

    private fun applyColorFilterToBitmap(source: Bitmap, filter: ColorFilterType): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val colorMatrix = ColorMatrix()
        when (filter) {
            ColorFilterType.NONE -> {}
            ColorFilterType.VIVID -> {
                colorMatrix.setSaturation(1.42f)
            }
            ColorFilterType.WARM -> {
                colorMatrix.set(
                    floatArrayOf(
                        1.15f, 0f, 0f, 0f, 12f,
                        0f, 1.05f, 0f, 0f, 6f,
                        0f, 0f, 0.88f, 0f, -10f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            ColorFilterType.COOL -> {
                colorMatrix.set(
                    floatArrayOf(
                        0.88f, 0f, 0f, 0f, -8f,
                        0f, 1.02f, 0f, 0f, 4f,
                        0f, 0f, 1.18f, 0f, 16f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            }
            ColorFilterType.MONO -> {
                colorMatrix.setSaturation(0f)
            }
        }

        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    private fun drawRifqyWatermark(source: Bitmap, watermarkTitle: String): Bitmap {
        val result = source.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)

        val scale = result.width / 1080f
        val padding = 42f * scale

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f * scale
            isFakeBoldText = true
            setShadowLayer(6f * scale, 2f * scale, 2f * scale, Color.BLACK)
        }

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFD600")
            textSize = 24f * scale
            setShadowLayer(4f * scale, 2f * scale, 2f * scale, Color.BLACK)
        }

        val dateStr = SimpleDateFormat("dd MMM yyyy  |  HH:mm", Locale.getDefault()).format(Date())

        canvas.drawText(
            watermarkTitle,
            padding,
            result.height - (padding * 1.8f),
            titlePaint
        )
        canvas.drawText(
            dateStr,
            padding,
            result.height - padding,
            subPaint
        )

        return result
    }

    private fun saveBitmapToGallery(
        bitmap: Bitmap,
        fileName: String,
        isLive: Boolean,
        jpegQuality: Int
    ): Uri? {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, baos)
        return saveRawJpegBytesToGallery(baos.toByteArray(), fileName)
    }

    private fun saveRawJpegBytesToGallery(bytes: ByteArray, fileName: String): Uri? {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$fileName.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/RifqyCamera")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)

        uri?.let {
            var outputStream: OutputStream? = null
            try {
                outputStream = resolver.openOutputStream(it)
                outputStream?.write(bytes)
                outputStream?.flush()
            } finally {
                outputStream?.close()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(it, contentValues, null, null)
            }
        }
        return uri
    }
}
