package com.rifqydev.camera

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.TonemapCurve
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.MediaStore
import android.util.Range
import android.util.Rational
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

class MainActivity : AppCompatActivity() {

    // Penanda agar lifecycle tidak menyentuh kamera saat Layar Crash Polos sedang tampil
    private var isShowingCrashScreen = false

    // Mode Kamera Utama (Termasuk Mode Manual PRO)
    enum class CameraMode { NIGHT, PHOTO, VIDEO, PORTRAIT, PRO }
    private var currentCameraMode = CameraMode.PHOTO

    // Parameter Manual Aktif di Mode PRO
    enum class ProParamType { ISO, SHUTTER, FOCUS }
    private var activeProParam = ProParamType.ISO
    private var isProVideoMode = true // True = PRO VIDEO, False = PRO PHOTO

    // Pilihan Preset Kualitas Video & FPS (Tanpa Emoji)
    data class VideoPreset(
        val label: String,
        val title: String,
        val quality: Quality,
        val fps: Int
    )

    private val videoPresets = listOf(
        VideoPreset("HD 30", "HD 720p  |  30 FPS (Hemat Ruang)", Quality.HD, 30),
        VideoPreset("HD 60", "HD 720p  |  60 FPS (Smooth)", Quality.HD, 60),
        VideoPreset("FHD 24", "FHD 1080p  |  24 FPS (Cinematic)", Quality.FHD, 24),
        VideoPreset("FHD 30", "FHD 1080p  |  30 FPS (Standard)", Quality.FHD, 30),
        VideoPreset("FHD 60", "FHD 1080p  |  60 FPS (Smooth Pro)", Quality.FHD, 60),
        VideoPreset("UHD 30", "4K UHD  |  30 FPS (Ultra Detail)", Quality.UHD, 30),
        VideoPreset("UHD 60", "4K UHD  |  60 FPS (Flagship Pro)", Quality.UHD, 60)
    )
    private var selectedVideoPresetIndex = 4 // Default: FHD 60

    // Pilihan White Balance (AWB - Tanpa Emoji, Ikon SVG ic_wb di XML)
    enum class WhiteBalancePreset(val label: String, val awbMode: Int) {
        AUTO("AUTO", CaptureRequest.CONTROL_AWB_MODE_AUTO),
        DAYLIGHT("DAY", CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT),
        CLOUDY("CLOUD", CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT),
        WARM("WARM", CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT),
        COOL("COOL", CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT)
    }

    // Komponen UI Utama
    private lateinit var cameraFrameContainer: FrameLayout
    private lateinit var viewFinder: PreviewView
    private lateinit var colorFilterOverlay: View
    private lateinit var landscapeGuideOverlay: LinearLayout
    private lateinit var landscapeGuideBox: FrameLayout
    private lateinit var tvLandscapeGuideLabel: TextView
    private lateinit var openGateGuideOverlay: FrameLayout
    private lateinit var docDetectOverlay: FrameLayout
    private lateinit var tvDocDetectedLabel: TextView
    private lateinit var btnScanDocAction: MaterialButton

    private lateinit var gridOverlay: FrameLayout
    private lateinit var zoomCrosshairOverlay: FrameLayout
    private lateinit var horizonIndicatorLine: View
    private lateinit var tvCountdownTimer: TextView
    private lateinit var shutterFlashOverlay: View
    private lateinit var focusRing: View
    private lateinit var exposureContainer: LinearLayout
    private lateinit var tvExposureValue: TextView
    private lateinit var exposureSeekBar: SeekBar

    // Top Bar & Sub-Bar Pro Controls
    private lateinit var btnFlash: ImageButton
    private lateinit var btnLivePhoto: ImageButton
    private lateinit var btnStabilizer: MaterialButton
    private lateinit var btnResolution: MaterialButton
    private lateinit var btnGrid: ImageButton
    private lateinit var btnSettings: ImageButton

    private lateinit var btnAspectRatio: MaterialButton
    private lateinit var btnFreeFrame: MaterialButton
    private lateinit var btnLandscapeRec: MaterialButton
    private lateinit var btnLut: MaterialButton
    private lateinit var btnTimer: MaterialButton
    private lateinit var btnColorFilter: MaterialButton
    private lateinit var btnWhiteBalance: MaterialButton
    private lateinit var tvSensorTelemetry: TextView

    private lateinit var videoCinemaFlagsBar: LinearLayout
    private lateinit var btnOpenGate: MaterialButton
    private lateinit var btnLogProfile: MaterialButton

    private lateinit var ivHistogramOverlay: ImageView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvDirtyLensWarning: TextView

    // Panel Portrait Bokeh & Panel Manual PRO
    private lateinit var portraitBokehPanel: LinearLayout
    private lateinit var tvBokehAperture: TextView
    private lateinit var bokehSeekBar: SeekBar

    private lateinit var proManualControlPanel: LinearLayout
    private lateinit var tvProParamValue: TextView
    private lateinit var proParamSeekBar: SeekBar
    private lateinit var btnProAutoReset: MaterialButton
    private lateinit var btnProTypeToggle: MaterialButton
    private lateinit var btnProIso: MaterialButton
    private lateinit var btnProShutter: MaterialButton
    private lateinit var btnProFocus: MaterialButton

    // Bottom Controls (Termasuk Tombol Macro & Super Zoom 10x, 30x, 100x)
    private lateinit var btnMacroMode: MaterialButton
    private lateinit var btnZoom05: MaterialButton
    private lateinit var btnZoom1: MaterialButton
    private lateinit var btnZoom2: MaterialButton
    private lateinit var btnZoom5: MaterialButton
    private lateinit var btnZoom10: MaterialButton
    private lateinit var btnZoom30: MaterialButton
    private lateinit var btnZoom100: MaterialButton
    private lateinit var smoothZoomSeekBar: SeekBar
    private lateinit var tvCurrentZoom: TextView

    private lateinit var btnModeNight: MaterialButton
    private lateinit var btnModePhoto: MaterialButton
    private lateinit var btnModeVideo: MaterialButton
    private lateinit var btnModePortrait: MaterialButton
    private lateinit var btnModePro: MaterialButton

    private lateinit var btnGallerySnapshot: MaterialButton
    private lateinit var btnPauseResume: ImageButton
    private lateinit var btnShutterContainer: FrameLayout
    private lateinit var shutterInnerCircle: View
    private lateinit var btnFlipCamera: ImageButton

    // Komponen CameraX
    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    // Status Fitur Kamera
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var flashMode = ImageCapture.FLASH_MODE_OFF
    private var isTorchOn = false
    private var isLivePhotoEnabled = false
    private var isGridEnabled = false
    private var isRecordingVideo = false
    private var isVideoPaused = false
    private var isBurstShooting = false
    private var isAeAfLocked = false
    private var isMacroModeEnabled = false
    private var isAutoDocDetectEnabled = false
    private var isDocumentCurrentlyDetected = false
    private var lastAnalysisTimeMs = 0L
    private var consecutiveDocFrames = 0
    private var consecutiveDirtyLensFrames = 0
    private var lastAppliedTargetRotation = Surface.ROTATION_0

    // Status Open Gate 4:3, LOG Flat Profile & Free Frame Orientation
    private var isOpenGateEnabled = false
    private var isLogProfileEnabled = false
    private var currentFreeFrameMode = LivePhotoHelper.FreeFrameMode.AUTO

    // Status Hardware Extensions & Computational Fallback (Night / Portrait Bokeh)
    private var isHardwareNightExtensionActive = false
    private var isHardwareBokehExtensionActive = false
    private var portraitBokehStrength = 0.72f
    private var focusNormX = 0.5f
    private var focusNormY = 0.5f

    // Status Kontrol Manual PRO (Real-time Camera2CameraControl)
    private var sensorIsoRange = Range(100, 3200)
    private var sensorMinFocusDist = 10.0f
    private var manualIsoValue: Int? = null
    private var manualShutterNs: Long? = null
    private var manualFocusDistance: Float? = null
    private val shutterSpeedOptionsNs = longArrayOf(
        250_000L,       // 1/4000s
        500_000L,       // 1/2000s
        1_000_000L,     // 1/1000s
        2_000_000L,     // 1/500s
        4_000_000L,     // 1/250s
        8_333_333L,     // 1/120s
        16_666_666L,    // 1/60s
        20_833_333L,    // 1/48s
        33_333_333L,    // 1/30s
        66_666_666L,    // 1/15s
        125_000_000L,   // 1/8s
        250_000_000L    // 1/4s
    )
    private val shutterSpeedLabels = arrayOf(
        "1/4000", "1/2000", "1/1000", "1/500", "1/250", "1/120",
        "1/60", "1/48", "1/30", "1/15", "1/8", "1/4"
    )

    // Status Fitur Pro (Timer, Aspect Ratio, Filter, White Balance, Galeri)
    private val timerOptions = intArrayOf(0, 3, 5, 10)
    private var selectedTimerIndex = 0
    private var isCountdownRunning = false
    private var currentAspectRatioMode = LivePhotoHelper.AspectRatioMode.RATIO_4_3
    private var currentColorFilter = LivePhotoHelper.ColorFilterType.NONE
    private var currentWhiteBalance = WhiteBalancePreset.AUTO
    private var lastSavedMediaUri: Uri? = null

    // Pengaturan Settings (Tersimpan di SharedPreferences - Tanpa L-REC di Settings)
    private lateinit var prefs: SharedPreferences
    private var isLandscapeInPortraitEnabled = false
    private var isSuperZoom100xEnabled = true
    private var isAutoMultiLensEnabled = true
    private var isDeviceOptimized = true
    private var isNaturalMode = false
    private var isAutoPhotoStabilizer = true
    private var isTouchShutterEnabled = false
    private var isVideoAudioEnabled = true
    private var isAntiFlickerEnabled = true
    private var isHistogramEnabled = false
    private var isDirtyLensDetectorEnabled = false
    private var jpegQuality = 95
    private var isWatermarkEnabled = true
    private var customWatermarkText = "Shot on RifqyCamera"

    // Zoom & Multi-Lensa (Mendukung Hybrid Optical + 100x Super Zoom di Foto & Video)
    private var minHardwareZoomRatio = 1.0f
    private var maxHardwareZoomRatio = 10.0f
    private var currentEffectiveZoom = 1.0f
    private var extraDigitalZoomFactor = 1.0f
    private var detectedFocalLengthsInfo = "1x Wide"
    private var zoomAnimator: ValueAnimator? = null

    // Helper Classes (Termasuk LutManager & GcamConfigManager)
    private lateinit var stabilizerManager: StabilizerManager
    private lateinit var livePhotoHelper: LivePhotoHelper
    private lateinit var lutManager: LutManager
    private lateinit var gcamConfigManager: GcamConfigManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var hideUiRunnable: Runnable? = null

    // Timer Rekaman Video (Tanpa Emoji)
    private var recordingStartTime = 0L
    private val timerRunnable = object : Runnable {
        override fun run() {
            if (isRecordingVideo && !isVideoPaused) {
                val elapsedMillis = System.currentTimeMillis() - recordingStartTime
                val seconds = (elapsedMillis / 1000) % 60
                val minutes = (elapsedMillis / (1000 * 60)) % 60
                val modeTag = when {
                    isOpenGateEnabled -> "OPEN GATE"
                    isLandscapeInPortraitEnabled -> "L-REC 16:9"
                    currentCameraMode == CameraMode.PRO -> "PRO REC"
                    else -> "REC"
                }
                tvStatusBadge.text = String.format(Locale.US, "%s %02d:%02d", modeTag, minutes, seconds)
                mainHandler.postDelayed(this, 500)
            }
        }
    }

    // Burst Mode Runnable (Tahan Tombol Shutter)
    private val burstRunnable = object : Runnable {
        override fun run() {
            if (isBurstShooting && currentCameraMode == CameraMode.PHOTO) {
                vibrateHaptic()
                captureVideoSnapshot()
                mainHandler.postDelayed(this, 260)
            }
        }
    }

    // Launcher Izin Kamera & Audio
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val camGranted = permissions[Manifest.permission.CAMERA] ?: false
        if (camGranted) {
            initializeCameraSystem()
        } else {
            Toast.makeText(this, "Izin kamera wajib diaktifkan untuk RifqyCamera!", Toast.LENGTH_LONG).show()
        }
    }

    // Launcher Import File Config GCam (.xml)
    private val gcamConfigLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val result = gcamConfigManager.importFromUri(uri)
            result.onSuccess { profile ->
                isDirtyLensDetectorEnabled = profile.dirtyLensDetector
                isAntiFlickerEnabled = profile.antiBandingMode != 0
                saveSettings()
                showBadgeMessage("GCAM CONFIG: ${profile.configName}")
                Toast.makeText(
                    this,
                    "Config dimuat: ${profile.configName} (${profile.rawKeyCount} parameter)",
                    Toast.LENGTH_LONG
                ).show()
                if (!isRecordingVideo) bindCameraUseCases()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    "Gagal memuat Config XML: ${err.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // Launcher Import File Custom 3D LUT (.cube)
    private val lutFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val result = lutManager.importCubeFromUri(uri)
            result.onSuccess { cube ->
                updateLutUiState()
                showBadgeMessage("LUT DIMUAT: ${cube.title} (${cube.size}x)")
                Toast.makeText(
                    this,
                    "Custom 3D LUT aktif: ${cube.title} (${cube.size}x${cube.size}x${cube.size})",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    this,
                    "Gagal memuat LUT .cube: ${err.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installCrashReporter()

        // Jika sebelumnya baru saja crash, hentikan startup kamera dan tampilkan layar teks error polos
        if (showPlainCrashScreenIfAny()) {
            return
        }

        try {
            supportActionBar?.hide()
            setContentView(R.layout.activity_main)

            loadSavedSettings()
            enableFullScreenImmersion()
            bindViews()
            setupHelpers()
            setupListeners()
            setupTouchAndPinchGestures()
            updateTopBarVisibilityForMode()
            updateLandscapeAndFrameGuideUi()
            updateOpenGateAndLogUiState()
            updateLutUiState()
            updateZoomButtonsVisibility()
            applyAspectRatioLayout()

            if (hasRequiredPermissions()) {
                initializeCameraSystem()
            } else {
                requestCameraPermissions()
            }
        } catch (t: Throwable) {
            displayPlainCrashScreen("ERROR SAAT STARTUP (onCreate)", t.stackTraceToString())
        }
    }

    /**
     * Global Crash Reporter: Menyimpan jejak error secara sinkron ke SharedPreferences sebelum proses ditutup
     */
    private fun installCrashReporter() {
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val crashPrefs = getSharedPreferences("RifqyCrashLog", Context.MODE_PRIVATE)
                val trace = "Thread: ${thread.name}\n${throwable.stackTraceToString().take(3000)}"
                crashPrefs.edit().putString("last_crash", trace).commit()
            } catch (_: Throwable) {}
            prevHandler?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Mengecek apakah ada log crash sebelumnya. Jika ada, langsung tampilkan Layar Teks Crash Polos dan kembalikan true.
     */
    private fun showPlainCrashScreenIfAny(): Boolean {
        return try {
            val crashPrefs = getSharedPreferences("RifqyCrashLog", Context.MODE_PRIVATE)
            val lastCrash = crashPrefs.getString("last_crash", null)
            if (!lastCrash.isNullOrBlank()) {
                displayPlainCrashScreen("LAPORAN CRASH TERAKHIR", lastCrash)
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Menampilkan layar error polos murni (tanpa XML layout/Material/Kamera) agar 100% pasti muncul di layar
     */
    private fun displayPlainCrashScreen(title: String, trace: String) {
        isShowingCrashScreen = true
        try {
            supportActionBar?.hide()
        } catch (_: Throwable) {}

        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val topPad = (44 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            setPadding(pad, topPad, pad, pad)
        }

        val tvTitle = TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#FF5252"))
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, (10 * density).toInt())
        }
        root.addView(tvTitle)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (12 * density).toInt())
        }

        val btnCopy = Button(this).apply {
            text = "SALIN ERROR"
            setOnClickListener {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("RifqyCameraCrash", trace))
                    Toast.makeText(this@MainActivity, "Error disalin ke clipboard!", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
            }
        }

        val btnRetry = Button(this).apply {
            text = "COBA BUKA LAGI"
            setOnClickListener {
                try {
                    getSharedPreferences("RifqyCrashLog", Context.MODE_PRIVATE)
                        .edit().remove("last_crash").commit()
                } catch (_: Throwable) {}
                isShowingCrashScreen = false
                recreate()
            }
        }

        btnRow.addView(btnCopy)
        btnRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams((10 * density).toInt(), 1) })
        btnRow.addView(btnRetry)
        root.addView(btnRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val tvTrace = TextView(this).apply {
            text = trace
            setTextColor(Color.parseColor("#EEEEEE"))
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        scroll.addView(tvTrace)
        root.addView(scroll)

        setContentView(root)
    }

    private fun loadSavedSettings() {
        prefs = getSharedPreferences("RifqyCameraPrefs", Context.MODE_PRIVATE)

        // Migrasi satu kali agar preferensi lama tidak memaksa 3-stream ImageAnalysis saat startup
        if (!prefs.getBoolean("safe_startup_migrated_v2", false)) {
            prefs.edit()
                .putBoolean("auto_doc_detect", false)
                .putBoolean("dirty_lens_detector", false)
                .putBoolean("safe_startup_migrated_v2", true)
                .apply()
        }

        isLandscapeInPortraitEnabled = prefs.getBoolean("landscape_in_portrait", false)
        isOpenGateEnabled = prefs.getBoolean("open_gate_enabled", false)
        isLogProfileEnabled = prefs.getBoolean("log_profile_enabled", false)
        isAutoDocDetectEnabled = prefs.getBoolean("auto_doc_detect", false)
        isSuperZoom100xEnabled = prefs.getBoolean("super_zoom_100x", true)
        isAutoMultiLensEnabled = prefs.getBoolean("auto_multi_lens", true)
        isDeviceOptimized = prefs.getBoolean("device_optimized", true)
        isNaturalMode = prefs.getBoolean("natural_mode", false)
        isAutoPhotoStabilizer = prefs.getBoolean("auto_photo_stab", true)
        isTouchShutterEnabled = prefs.getBoolean("touch_shutter", false)
        isVideoAudioEnabled = prefs.getBoolean("video_audio", true)
        isAntiFlickerEnabled = prefs.getBoolean("anti_flicker", true)
        isHistogramEnabled = prefs.getBoolean("live_histogram", false)
        isDirtyLensDetectorEnabled = prefs.getBoolean("dirty_lens_detector", false)
        jpegQuality = prefs.getInt("jpeg_quality", 95)
        isWatermarkEnabled = prefs.getBoolean("watermark_enabled", true)
        customWatermarkText = prefs.getString("custom_watermark", "Shot on RifqyCamera") ?: "Shot on RifqyCamera"
        selectedVideoPresetIndex = prefs.getInt("video_preset_index", 4).coerceIn(0, videoPresets.lastIndex)
    }

    private fun saveSettings() {
        prefs.edit().apply {
            putBoolean("landscape_in_portrait", isLandscapeInPortraitEnabled)
            putBoolean("open_gate_enabled", isOpenGateEnabled)
            putBoolean("log_profile_enabled", isLogProfileEnabled)
            putBoolean("auto_doc_detect", isAutoDocDetectEnabled)
            putBoolean("super_zoom_100x", isSuperZoom100xEnabled)
            putBoolean("auto_multi_lens", isAutoMultiLensEnabled)
            putBoolean("device_optimized", isDeviceOptimized)
            putBoolean("natural_mode", isNaturalMode)
            putBoolean("auto_photo_stab", isAutoPhotoStabilizer)
            putBoolean("touch_shutter", isTouchShutterEnabled)
            putBoolean("video_audio", isVideoAudioEnabled)
            putBoolean("anti_flicker", isAntiFlickerEnabled)
            putBoolean("live_histogram", isHistogramEnabled)
            putBoolean("dirty_lens_detector", isDirtyLensDetectorEnabled)
            putInt("jpeg_quality", jpegQuality)
            putBoolean("watermark_enabled", isWatermarkEnabled)
            putString("custom_watermark", customWatermarkText)
            putInt("video_preset_index", selectedVideoPresetIndex)
            apply()
        }
    }

    private fun enableFullScreenImmersion() {
        try {
            supportActionBar?.hide()
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } catch (_: Throwable) {}
    }

    private fun bindViews() {
        cameraFrameContainer = findViewById(R.id.cameraFrameContainer)
        viewFinder = findViewById(R.id.viewFinder)
        colorFilterOverlay = findViewById(R.id.colorFilterOverlay)
        landscapeGuideOverlay = findViewById(R.id.landscapeGuideOverlay)
        landscapeGuideBox = findViewById(R.id.landscapeGuideBox)
        tvLandscapeGuideLabel = findViewById(R.id.tvLandscapeGuideLabel)
        openGateGuideOverlay = findViewById(R.id.openGateGuideOverlay)
        docDetectOverlay = findViewById(R.id.docDetectOverlay)
        tvDocDetectedLabel = findViewById(R.id.tvDocDetectedLabel)
        btnScanDocAction = findViewById(R.id.btnScanDocAction)

        gridOverlay = findViewById(R.id.gridOverlay)
        zoomCrosshairOverlay = findViewById(R.id.zoomCrosshairOverlay)
        horizonIndicatorLine = findViewById(R.id.horizonIndicatorLine)
        tvCountdownTimer = findViewById(R.id.tvCountdownTimer)
        shutterFlashOverlay = findViewById(R.id.shutterFlashOverlay)
        focusRing = findViewById(R.id.focusRing)
        exposureContainer = findViewById(R.id.exposureContainer)
        tvExposureValue = findViewById(R.id.tvExposureValue)
        exposureSeekBar = findViewById(R.id.exposureSeekBar)

        btnFlash = findViewById(R.id.btnFlash)
        btnLivePhoto = findViewById(R.id.btnLivePhoto)
        btnStabilizer = findViewById(R.id.btnStabilizer)
        btnResolution = findViewById(R.id.btnResolution)
        btnGrid = findViewById(R.id.btnGrid)
        btnSettings = findViewById(R.id.btnSettings)

        btnAspectRatio = findViewById(R.id.btnAspectRatio)
        btnFreeFrame = findViewById(R.id.btnFreeFrame)
        btnLandscapeRec = findViewById(R.id.btnLandscapeRec)
        btnLut = findViewById(R.id.btnLut)
        btnTimer = findViewById(R.id.btnTimer)
        btnColorFilter = findViewById(R.id.btnColorFilter)
        btnWhiteBalance = findViewById(R.id.btnWhiteBalance)
        tvSensorTelemetry = findViewById(R.id.tvSensorTelemetry)

        videoCinemaFlagsBar = findViewById(R.id.videoCinemaFlagsBar)
        btnOpenGate = findViewById(R.id.btnOpenGate)
        btnLogProfile = findViewById(R.id.btnLogProfile)

        ivHistogramOverlay = findViewById(R.id.ivHistogramOverlay)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvDirtyLensWarning = findViewById(R.id.tvDirtyLensWarning)

        portraitBokehPanel = findViewById(R.id.portraitBokehPanel)
        tvBokehAperture = findViewById(R.id.tvBokehAperture)
        bokehSeekBar = findViewById(R.id.bokehSeekBar)

        proManualControlPanel = findViewById(R.id.proManualControlPanel)
        tvProParamValue = findViewById(R.id.tvProParamValue)
        proParamSeekBar = findViewById(R.id.proParamSeekBar)
        btnProAutoReset = findViewById(R.id.btnProAutoReset)
        btnProTypeToggle = findViewById(R.id.btnProTypeToggle)
        btnProIso = findViewById(R.id.btnProIso)
        btnProShutter = findViewById(R.id.btnProShutter)
        btnProFocus = findViewById(R.id.btnProFocus)

        btnMacroMode = findViewById(R.id.btnMacroMode)
        btnZoom05 = findViewById(R.id.btnZoom05)
        btnZoom1 = findViewById(R.id.btnZoom1)
        btnZoom2 = findViewById(R.id.btnZoom2)
        btnZoom5 = findViewById(R.id.btnZoom5)
        btnZoom10 = findViewById(R.id.btnZoom10)
        btnZoom30 = findViewById(R.id.btnZoom30)
        btnZoom100 = findViewById(R.id.btnZoom100)
        smoothZoomSeekBar = findViewById(R.id.smoothZoomSeekBar)
        tvCurrentZoom = findViewById(R.id.tvCurrentZoom)

        btnModeNight = findViewById(R.id.btnModeNight)
        btnModePhoto = findViewById(R.id.btnModePhoto)
        btnModeVideo = findViewById(R.id.btnModeVideo)
        btnModePortrait = findViewById(R.id.btnModePortrait)
        btnModePro = findViewById(R.id.btnModePro)

        btnGallerySnapshot = findViewById(R.id.btnGallerySnapshot)
        btnPauseResume = findViewById(R.id.btnPauseResume)
        btnShutterContainer = findViewById(R.id.btnShutterContainer)
        shutterInnerCircle = findViewById(R.id.shutterInnerCircle)
        btnFlipCamera = findViewById(R.id.btnFlipCamera)

        btnResolution.text = videoPresets[selectedVideoPresetIndex].label
    }

    private fun setupHelpers() {
        livePhotoHelper = LivePhotoHelper(this)
        lutManager = LutManager(this)
        gcamConfigManager = GcamConfigManager(this)
        stabilizerManager = StabilizerManager(
            context = this,
            cameraContainer = cameraFrameContainer,
            horizonLineView = horizonIndicatorLine,
            onRequestZoomCrop = { targetCropZoom ->
                val desired = if (targetCropZoom < 1.0f && minHardwareZoomRatio < 1.0f) {
                    minHardwareZoomRatio
                } else {
                    1.0f
                }
                animateSmoothZoomTo(desired, durationMs = 240)
            }
        )
        stabilizerManager.setFixedLandscapeMode(isLandscapeInPortraitEnabled)

        stabilizerManager.onTiltAngleListener = { angleDeg, surfaceRotation ->
            tvSensorTelemetry.text = String.format(Locale.US, "%.1f°", angleDeg)
            tvSensorTelemetry.setTextColor(
                if (angleDeg < 2.0f) Color.parseColor("#00E676") else Color.parseColor("#FFD600")
            )

            val isVideoActive = isCurrentModeVideo()
            val desiredRotation = when {
                isVideoActive && (isLandscapeInPortraitEnabled || isOpenGateEnabled) -> Surface.ROTATION_0
                stabilizerManager.currentMode == StabilizerManager.Mode.HORIZON_LOCK -> surfaceRotation
                else -> Surface.ROTATION_0
            }

            if (desiredRotation != lastAppliedTargetRotation) {
                lastAppliedTargetRotation = desiredRotation
                try {
                    videoCapture?.targetRotation = desiredRotation
                    imageCapture?.targetRotation = desiredRotation
                } catch (_: Throwable) {}
            }
        }
    }

    private fun isCurrentModeVideo(): Boolean {
        return currentCameraMode == CameraMode.VIDEO ||
            (currentCameraMode == CameraMode.PRO && isProVideoMode)
    }

    private fun updateLandscapeAndFrameGuideUi() {
        val isVideoNow = isCurrentModeVideo()
        btnLandscapeRec.visibility = if (isVideoNow) View.VISIBLE else View.GONE
        btnFreeFrame.visibility = if (!isVideoNow) View.VISIBLE else View.GONE

        val lRecTint = if (isLandscapeInPortraitEnabled) Color.parseColor("#FFD600") else Color.WHITE
        btnLandscapeRec.setTextColor(lRecTint)
        btnLandscapeRec.iconTint = ColorStateList.valueOf(lRecTint)
        btnLandscapeRec.text = if (isLandscapeInPortraitEnabled) "L-REC ON" else "L-REC"

        val isFreeFrameActive = (currentFreeFrameMode != LivePhotoHelper.FreeFrameMode.AUTO)
        val ffTint = if (isFreeFrameActive) Color.parseColor("#FFD600") else Color.WHITE
        btnFreeFrame.setTextColor(ffTint)
        btnFreeFrame.iconTint = ColorStateList.valueOf(ffTint)
        btnFreeFrame.text = currentFreeFrameMode.label

        stabilizerManager.setFixedLandscapeMode(isVideoNow && isLandscapeInPortraitEnabled)

        val screenW = resources.displayMetrics.widthPixels.takeIf { it > 0 } ?: 1080
        when {
            isVideoNow && isLandscapeInPortraitEnabled && !isOpenGateEnabled -> {
                landscapeGuideOverlay.visibility = View.VISIBLE
                tvLandscapeGuideLabel.text = "LANDSCAPE 16:9 FIXED"
                setGuideBoxHeight((screenW * 9f / 16f).toInt())
            }
            !isVideoNow && isFreeFrameActive -> {
                landscapeGuideOverlay.visibility = View.VISIBLE
                tvLandscapeGuideLabel.text = currentFreeFrameMode.guideLabel
                val targetHeight = when (currentFreeFrameMode) {
                    LivePhotoHelper.FreeFrameMode.HORIZ_16_9 -> (screenW * 9f / 16f).toInt()
                    LivePhotoHelper.FreeFrameMode.HORIZ_4_3 -> (screenW * 3f / 4f).toInt()
                    LivePhotoHelper.FreeFrameMode.CINEMA_21_9 -> (screenW * 9f / 21f).toInt()
                    LivePhotoHelper.FreeFrameMode.SQUARE_1_1 -> screenW
                    LivePhotoHelper.FreeFrameMode.VERT_9_16 -> (screenW * 1.28f).toInt()
                    LivePhotoHelper.FreeFrameMode.AUTO -> (screenW * 9f / 16f).toInt()
                }
                setGuideBoxHeight(targetHeight)
            }
            else -> {
                landscapeGuideOverlay.visibility = View.GONE
            }
        }
    }

    private fun setGuideBoxHeight(heightPx: Int) {
        val params = landscapeGuideBox.layoutParams
        if (params != null && params.height != heightPx) {
            params.height = heightPx
            landscapeGuideBox.layoutParams = params
        }
    }

    private fun updateOpenGateAndLogUiState() {
        val showCinemaBar = (currentCameraMode == CameraMode.VIDEO) ||
            (currentCameraMode == CameraMode.PRO && isProVideoMode)
        videoCinemaFlagsBar.visibility = if (showCinemaBar) View.VISIBLE else View.GONE

        val openGateActive = showCinemaBar && isOpenGateEnabled
        openGateGuideOverlay.visibility = if (openGateActive) View.VISIBLE else View.GONE

        val ogColor = if (isOpenGateEnabled) Color.parseColor("#00E676") else Color.WHITE
        btnOpenGate.setTextColor(ogColor)
        btnOpenGate.iconTint = ColorStateList.valueOf(ogColor)
        btnOpenGate.text = if (isOpenGateEnabled) "OPEN GATE ON" else "OPEN GATE"

        val logColor = if (isLogProfileEnabled) Color.parseColor("#FFD600") else Color.WHITE
        btnLogProfile.setTextColor(logColor)
        btnLogProfile.iconTint = ColorStateList.valueOf(logColor)
        btnLogProfile.text = if (isLogProfileEnabled) "LOG ON" else "LOG"

        updatePreviewColorTint()
    }

    private fun updateLutUiState() {
        val isActive = lutManager.activePreset != LutManager.LutPreset.NONE
        btnLut.text = if (isActive) lutManager.getActiveLabel() else "LUT"
        val tintColor = if (isActive) Color.parseColor("#FFD600") else Color.WHITE
        btnLut.setTextColor(tintColor)
        btnLut.iconTint = ColorStateList.valueOf(tintColor)
        updatePreviewColorTint()
    }

    private fun updatePreviewColorTint() {
        val color = when {
            lutManager.activePreset != LutManager.LutPreset.NONE -> lutManager.activePreset.previewOverlayColor
            isLogProfileEnabled && isCurrentModeVideo() -> Color.argb(28, 135, 135, 135)
            currentColorFilter != LivePhotoHelper.ColorFilterType.NONE -> currentColorFilter.overlayColor
            else -> Color.TRANSPARENT
        }
        colorFilterOverlay.setBackgroundColor(color)
    }

    private fun updateTopBarVisibilityForMode() {
        stabilizerManager.isFrontCamera = (lensFacing == CameraSelector.LENS_FACING_FRONT)

        val isVideoNow = isCurrentModeVideo()

        btnLivePhoto.visibility = if (currentCameraMode == CameraMode.PHOTO) View.VISIBLE else View.GONE
        btnStabilizer.visibility = if (isVideoNow) View.VISIBLE else View.GONE
        btnResolution.visibility = if (isVideoNow) View.VISIBLE else View.GONE
        portraitBokehPanel.visibility = if (currentCameraMode == CameraMode.PORTRAIT) View.VISIBLE else View.GONE
        proManualControlPanel.visibility = if (currentCameraMode == CameraMode.PRO) View.VISIBLE else View.GONE
        ivHistogramOverlay.visibility = if (isHistogramEnabled || currentCameraMode == CameraMode.PRO) View.VISIBLE else View.GONE

        if (currentCameraMode != CameraMode.PHOTO || !isAutoDocDetectEnabled) {
            isDocumentCurrentlyDetected = false
            docDetectOverlay.visibility = View.GONE
        }

        stabilizerManager.setVideoMode(isVideo = isVideoNow)
        if (isVideoNow) {
            syncStabilizerButtonLabel()
        }

        if (isVideoNow) {
            shutterInnerCircle.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FF1744"))
        } else {
            shutterInnerCircle.backgroundTintList = null
        }

        updateLandscapeAndFrameGuideUi()
        updateOpenGateAndLogUiState()
    }

    private fun syncStabilizerButtonLabel() {
        val mode = stabilizerManager.currentMode
        btnStabilizer.text = mode.label
        val activeColor = if (mode == StabilizerManager.Mode.OFF) "#44FFFFFF" else "#AAFFD600"
        btnStabilizer.backgroundTintList = ColorStateList.valueOf(Color.parseColor(activeColor))
    }

    private fun updateZoomButtonsVisibility() {
        if (isSuperZoom100xEnabled) {
            btnZoom10.visibility = View.VISIBLE
            btnZoom30.visibility = View.VISIBLE
            btnZoom100.visibility = View.VISIBLE
        } else {
            btnZoom10.visibility = if (maxHardwareZoomRatio >= 8.0f) View.VISIBLE else View.GONE
            btnZoom30.visibility = View.GONE
            btnZoom100.visibility = View.GONE
            if (currentEffectiveZoom > maxHardwareZoomRatio) {
                applyEffectiveZoom(maxHardwareZoomRatio, updateSeekBar = true)
            }
        }
    }

    private fun getMaxAllowedZoom(): Float {
        return if (isSuperZoom100xEnabled) 100.0f else maxHardwareZoomRatio.coerceAtLeast(1.0f)
    }

    /**
     * Menerapkan Hybrid Optical + Super Zoom hingga 100x untuk Foto & Video (termasuk jika hardware Video mentok 4x/5x)
     */
    private fun applyEffectiveZoom(targetZoom: Float, updateSeekBar: Boolean = true) {
        if (!targetZoom.isFinite()) return

        val safeMin = minHardwareZoomRatio.coerceAtLeast(0.4f)
        val safeMaxHw = maxHardwareZoomRatio.coerceAtLeast(1.0f)
        val maxAllowed = getMaxAllowedZoom().coerceAtLeast(safeMaxHw)
        val clampedZoom = targetZoom.coerceIn(safeMin, maxAllowed)
        currentEffectiveZoom = clampedZoom

        val hardwareZoom = clampedZoom.coerceIn(safeMin, safeMaxHw)
        try {
            camera?.cameraControl?.setZoomRatio(hardwareZoom)
        } catch (_: Throwable) {}

        extraDigitalZoomFactor = if (clampedZoom > safeMaxHw) {
            (clampedZoom / safeMaxHw).coerceIn(1.0f, 25.0f)
        } else {
            1.0f
        }
        stabilizerManager.setExtraDigitalZoomMultiplier(extraDigitalZoomFactor)

        zoomCrosshairOverlay.visibility = if (clampedZoom >= 15.0f) View.VISIBLE else View.GONE

        tvCurrentZoom.text = if (clampedZoom >= 10.0f) {
            String.format(Locale.US, "%.0fx", clampedZoom)
        } else {
            String.format(Locale.US, "%.1fx", clampedZoom)
        }
        highlightActiveLensButton(clampedZoom)

        if (updateSeekBar) {
            val ratioSpan = (maxAllowed / safeMin).toDouble().coerceAtLeast(1.01)
            val currentSpan = (clampedZoom / safeMin).toDouble().coerceAtLeast(1.0)
            val progress = ((ln(currentSpan) / ln(ratioSpan)) * 1000.0).toInt().coerceIn(0, 1000)
            smoothZoomSeekBar.progress = progress
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupListeners() {
        // 1. Tombol Flash / Torch
        btnFlash.setOnClickListener {
            vibrateHaptic()
            if (isCurrentModeVideo()) {
                isTorchOn = !isTorchOn
                camera?.cameraControl?.enableTorch(isTorchOn)
                btnFlash.imageTintList = ColorStateList.valueOf(
                    if (isTorchOn) Color.parseColor("#FFD600") else Color.WHITE
                )
                showBadgeMessage(if (isTorchOn) "TORCH: ON" else "TORCH: OFF")
            } else {
                flashMode = when (flashMode) {
                    ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_ON
                    ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_AUTO
                    else -> ImageCapture.FLASH_MODE_OFF
                }
                imageCapture?.flashMode = flashMode
                val (color, msg) = when (flashMode) {
                    ImageCapture.FLASH_MODE_ON -> Color.parseColor("#FFD600") to "FLASH: ON"
                    ImageCapture.FLASH_MODE_AUTO -> Color.parseColor("#00E676") to "FLASH: AUTO"
                    else -> Color.WHITE to "FLASH: OFF"
                }
                btnFlash.imageTintList = ColorStateList.valueOf(color)
                showBadgeMessage(msg)
            }
        }

        // 2. Tombol Live Photo (1 File Motion Photo ala iPhone/Pixel di Mode PHOTO)
        btnLivePhoto.setOnClickListener {
            if (currentCameraMode != CameraMode.PHOTO) return@setOnClickListener
            vibrateHaptic()
            isLivePhotoEnabled = !isLivePhotoEnabled
            btnLivePhoto.imageTintList = ColorStateList.valueOf(
                if (isLivePhotoEnabled) Color.parseColor("#FFD600") else Color.WHITE
            )
            showBadgeMessage(if (isLivePhotoEnabled) "LIVE MOTION PHOTO: ON" else "LIVE MOTION PHOTO: OFF")
            if (!isRecordingVideo) bindCameraUseCases()
        }

        // 3. Tombol Mode Stabilizer
        btnStabilizer.setOnClickListener {
            if (!isCurrentModeVideo()) return@setOnClickListener
            vibrateHaptic()
            val mode = stabilizerManager.cycleNextMode()
            syncStabilizerButtonLabel()
            showBadgeMessage(mode.badgeText)
        }

        // 4. Tombol Pilihan Resolusi & FPS Video
        btnResolution.setOnClickListener {
            if (isRecordingVideo) {
                showBadgeMessage("Tidak bisa ganti resolusi/FPS saat merekam!")
                return@setOnClickListener
            }
            vibrateHaptic()
            showVideoQualityAndFpsDialog()
        }

        // 5. Tombol Grid 3x3
        btnGrid.setOnClickListener {
            vibrateHaptic()
            isGridEnabled = !isGridEnabled
            gridOverlay.visibility = if (isGridEnabled) View.VISIBLE else View.GONE
            btnGrid.imageTintList = ColorStateList.valueOf(
                if (isGridEnabled) Color.parseColor("#FFD600") else Color.WHITE
            )
        }

        // 6. Tombol Settings Pro
        btnSettings.setOnClickListener {
            vibrateHaptic()
            showProSettingsDialog()
        }

        // 7. Sub-Bar: Tombol Aspect Ratio (Ikon SVG ic_ratio)
        btnAspectRatio.setOnClickListener {
            if (isRecordingVideo) return@setOnClickListener
            vibrateHaptic()
            val modes = LivePhotoHelper.AspectRatioMode.values()
            val nextIdx = (currentAspectRatioMode.ordinal + 1) % modes.size
            currentAspectRatioMode = modes[nextIdx]
            btnAspectRatio.text = currentAspectRatioMode.label
            showBadgeMessage("ASPECT RATIO: ${currentAspectRatioMode.label}")
            applyAspectRatioLayout()
            bindCameraUseCases()
        }

        // 7A. Tombol kuning "SCAN DOCUMENT" di dalam bingkai deteksi dokumen
        btnScanDocAction.setOnClickListener {
            vibrateHaptic()
            captureDocumentNow()
        }

        // 7A-2. Sub-Bar: Tombol Free Frame Orientation di Mode PHOTO, PORTRAIT, NIGHT, PRO PHOTO
        btnFreeFrame.setOnClickListener {
            vibrateHaptic()
            val modes = LivePhotoHelper.FreeFrameMode.values()
            val nextIdx = (currentFreeFrameMode.ordinal + 1) % modes.size
            currentFreeFrameMode = modes[nextIdx]
            updateLandscapeAndFrameGuideUi()
            showBadgeMessage("FREE FRAME: ${currentFreeFrameMode.guideLabel}")
        }

        // 7B. Sub-Bar: Tombol On/Off Rekam Video Landscape (L-REC)
        btnLandscapeRec.setOnClickListener {
            if (isRecordingVideo) {
                showBadgeMessage("Hentikan rekaman sebelum mengubah mode L-REC!")
                return@setOnClickListener
            }
            vibrateHaptic()
            isLandscapeInPortraitEnabled = !isLandscapeInPortraitEnabled
            if (isLandscapeInPortraitEnabled && isOpenGateEnabled) {
                isOpenGateEnabled = false
            }
            saveSettings()
            updateLandscapeAndFrameGuideUi()
            updateOpenGateAndLogUiState()
            showBadgeMessage(
                if (isLandscapeInPortraitEnabled) {
                    "L-REC 16:9 HORIZONTAL FIXED: ON"
                } else {
                    "L-REC 16:9 HORIZONTAL FIXED: OFF"
                }
            )
            bindCameraUseCases()
        }

        // 7B-2. Tombol Open Gate 4:3 Full Sensor (OPPO Find X Style)
        btnOpenGate.setOnClickListener {
            if (isRecordingVideo) {
                showBadgeMessage("Hentikan rekaman sebelum mengubah Open Gate!")
                return@setOnClickListener
            }
            vibrateHaptic()
            isOpenGateEnabled = !isOpenGateEnabled
            if (isOpenGateEnabled && isLandscapeInPortraitEnabled) {
                isLandscapeInPortraitEnabled = false
            }
            saveSettings()
            updateLandscapeAndFrameGuideUi()
            updateOpenGateAndLogUiState()
            showBadgeMessage(
                if (isOpenGateEnabled) {
                    "OPEN GATE 4:3 FULL SENSOR: ON"
                } else {
                    "OPEN GATE 4:3: OFF"
                }
            )
            bindCameraUseCases()
        }

        // 7B-3. Tombol LOG Flat Color Profile (O-Log Style dengan TonemapCurve)
        btnLogProfile.setOnClickListener {
            vibrateHaptic()
            isLogProfileEnabled = !isLogProfileEnabled
            saveSettings()
            updateOpenGateAndLogUiState()
            applyLiveProCamera2Controls()
            showBadgeMessage(
                if (isLogProfileEnabled) "LOG FLAT COLOR PROFILE: ON" else "LOG PROFILE: OFF"
            )
        }

        // 7C. Sub-Bar: Tombol Custom 3D LUT (Klik = Ganti Preset, Tahan = Impor .cube)
        btnLut.setOnClickListener {
            vibrateHaptic()
            lutManager.cycleNextPreset()
            updateLutUiState()
            showBadgeMessage("LUT: ${lutManager.getActiveLabel()}")
        }
        btnLut.setOnLongClickListener {
            vibrateHaptic()
            openLutFilePicker()
            true
        }

        // 8. Sub-Bar: Tombol Timer Countdown (Ikon SVG ic_timer)
        btnTimer.setOnClickListener {
            vibrateHaptic()
            selectedTimerIndex = (selectedTimerIndex + 1) % timerOptions.size
            val sec = timerOptions[selectedTimerIndex]
            btnTimer.text = if (sec == 0) "OFF" else "${sec}S"
            val tintColor = if (sec == 0) Color.WHITE else Color.parseColor("#FFD600")
            btnTimer.setTextColor(tintColor)
            btnTimer.iconTint = ColorStateList.valueOf(tintColor)
            showBadgeMessage(if (sec == 0) "TIMER: OFF" else "TIMER: $sec DETIK")
        }

        // 9. Sub-Bar: Tombol Filter Warna Real-Time (Ikon SVG ic_filter)
        btnColorFilter.setOnClickListener {
            vibrateHaptic()
            val filters = LivePhotoHelper.ColorFilterType.values()
            val nextIdx = (currentColorFilter.ordinal + 1) % filters.size
            currentColorFilter = filters[nextIdx]
            btnColorFilter.text = currentColorFilter.label
            val tintColor = if (currentColorFilter == LivePhotoHelper.ColorFilterType.NONE) {
                Color.WHITE
            } else {
                Color.parseColor("#FFD600")
            }
            btnColorFilter.setTextColor(tintColor)
            btnColorFilter.iconTint = ColorStateList.valueOf(tintColor)
            updatePreviewColorTint()
            showBadgeMessage("FILTER: ${currentColorFilter.label}")
        }

        // 10. Sub-Bar: Tombol White Balance (Ikon SVG ic_wb)
        btnWhiteBalance.setOnClickListener {
            vibrateHaptic()
            val presets = WhiteBalancePreset.values()
            val nextIdx = (currentWhiteBalance.ordinal + 1) % presets.size
            currentWhiteBalance = presets[nextIdx]
            btnWhiteBalance.text = currentWhiteBalance.label
            val tintColor = if (currentWhiteBalance == WhiteBalancePreset.AUTO) {
                Color.WHITE
            } else {
                Color.parseColor("#FFD600")
            }
            btnWhiteBalance.setTextColor(tintColor)
            btnWhiteBalance.iconTint = ColorStateList.valueOf(tintColor)
            showBadgeMessage("WHITE BALANCE: ${currentWhiteBalance.label}")
            if (currentCameraMode == CameraMode.PRO) {
                applyLiveProCamera2Controls()
            } else if (!isRecordingVideo) {
                bindCameraUseCases()
            }
        }

        // 10B. Portrait Bokeh Aperture Slider (f/1.4 sampai f/8.0)
        bokehSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                portraitBokehStrength = (progress / 100f).coerceIn(0.0f, 1.0f)
                val fStop = 8.0f - (portraitBokehStrength * 6.6f)
                tvBokehAperture.text = String.format(Locale.US, "f/%.1f", fStop)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 10C. Panel Manual PRO (PRO VID / PRO IMG, ISO, SHUTTER, MF, AUTO Reset)
        btnProTypeToggle.setOnClickListener {
            if (isRecordingVideo) {
                showBadgeMessage("Hentikan rekaman sebelum berpindah PRO Photo/Video!")
                return@setOnClickListener
            }
            vibrateHaptic()
            isProVideoMode = !isProVideoMode
            btnProTypeToggle.text = if (isProVideoMode) "PRO VID" else "PRO IMG"
            updateTopBarVisibilityForMode()
            showBadgeMessage(if (isProVideoMode) "MODE: PRO VIDEO" else "MODE: PRO PHOTO")
            bindCameraUseCases()
        }

        btnProIso.setOnClickListener { selectProParam(ProParamType.ISO) }
        btnProShutter.setOnClickListener { selectProParam(ProParamType.SHUTTER) }
        btnProFocus.setOnClickListener { selectProParam(ProParamType.FOCUS) }

        btnProAutoReset.setOnClickListener {
            vibrateHaptic()
            manualIsoValue = null
            manualShutterNs = null
            manualFocusDistance = null
            proParamSeekBar.progress = 0
            refreshProParamLabel()
            applyLiveProCamera2Controls()
            showBadgeMessage("PRO MANUAL RESET TO AUTO")
        }

        proParamSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                when (activeProParam) {
                    ProParamType.ISO -> {
                        if (progress == 0) {
                            manualIsoValue = null
                        } else {
                            val minIso = sensorIsoRange.lower
                            val maxIso = sensorIsoRange.upper.coerceAtMost(6400)
                            manualIsoValue = (minIso + ((progress / 100f) * (maxIso - minIso)).toInt())
                                .coerceIn(minIso, maxIso)
                        }
                    }
                    ProParamType.SHUTTER -> {
                        if (progress == 0) {
                            manualShutterNs = null
                        } else {
                            val idx = ((progress / 100f) * shutterSpeedOptionsNs.lastIndex).toInt()
                                .coerceIn(0, shutterSpeedOptionsNs.lastIndex)
                            manualShutterNs = shutterSpeedOptionsNs[idx]
                        }
                    }
                    ProParamType.FOCUS -> {
                        if (progress == 0) {
                            manualFocusDistance = null
                        } else {
                            manualFocusDistance = ((progress / 100f) * sensorMinFocusDist)
                                .coerceIn(0f, sensorMinFocusDist)
                        }
                    }
                }
                refreshProParamLabel()
                applyLiveProCamera2Controls()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 11. Tombol Macro Focus (MAC) & Multi-Lensa (.5, 1x, 2x, 5x, 10x, 30x, 100x)
        btnMacroMode.setOnClickListener {
            vibrateHaptic()
            isMacroModeEnabled = !isMacroModeEnabled
            btnMacroMode.setTextColor(
                if (isMacroModeEnabled) Color.parseColor("#00E676") else Color.WHITE
            )
            btnMacroMode.backgroundTintList = ColorStateList.valueOf(
                if (isMacroModeEnabled) Color.parseColor("#4400E676") else Color.TRANSPARENT
            )
            if (isMacroModeEnabled) {
                animateSmoothZoomTo(2.0f)
                triggerTapToFocus(viewFinder.width / 2f, viewFinder.height / 2f, lockAeAf = false)
                showBadgeMessage("MACRO CLOSE-UP FOCUS: ON")
            } else {
                animateSmoothZoomTo(1.0f)
                showBadgeMessage("MACRO FOCUS: OFF")
            }
        }

        btnZoom05.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(minHardwareZoomRatio.coerceAtMost(0.6f))
        }
        btnZoom1.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(1.0f)
        }
        btnZoom2.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(2.0f)
        }
        btnZoom5.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(5.0f)
        }
        btnZoom10.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(10.0f)
        }
        btnZoom30.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(30.0f)
        }
        btnZoom100.setOnClickListener {
            vibrateHaptic()
            animateSmoothZoomTo(100.0f)
        }

        // 12. Slider Smooth Cinematic Zoom (Eksponensial Mulus dari 0.5x hingga 100x di Foto & Video!)
        smoothZoomSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val safeMin = minHardwareZoomRatio.coerceAtLeast(0.4f)
                    val maxAllowed = getMaxAllowedZoom().coerceAtLeast(1.0f)
                    val fraction = (progress / 1000.0)
                    val targetZoom = (safeMin * (maxAllowed / safeMin).toDouble().pow(fraction)).toFloat()
                    applyEffectiveZoom(targetZoom, updateSeekBar = false)
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                zoomAnimator?.cancel()
            }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 13. Slider Exposure Compensation (EV) + Ketuk label EV untuk Quick Reset ke 0.0 EV
        tvExposureValue.setOnClickListener {
            vibrateHaptic()
            camera?.cameraControl?.setExposureCompensationIndex(0)
            exposureSeekBar.progress = 10
            tvExposureValue.text = "0.0 EV"
        }

        exposureSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val state = camera?.cameraInfo?.exposureState ?: return
                if (!state.isExposureCompensationSupported) return

                val range = state.exposureCompensationRange
                val index = ((progress / 20f) * (range.upper - range.lower) + range.lower).toInt()
                    .coerceIn(range.lower, range.upper)
                camera?.cameraControl?.setExposureCompensationIndex(index)

                val evValue = index * state.exposureCompensationStep.toFloat()
                tvExposureValue.text = String.format(Locale.US, "%+.1f EV", evValue)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // 14. Pilihan Mode Kamera (NIGHT, PHOTO, VIDEO, PORTRAIT, PRO)
        btnModeNight.setOnClickListener { switchCameraMode(CameraMode.NIGHT) }
        btnModePhoto.setOnClickListener { switchCameraMode(CameraMode.PHOTO) }
        btnModeVideo.setOnClickListener { switchCameraMode(CameraMode.VIDEO) }
        btnModePortrait.setOnClickListener { switchCameraMode(CameraMode.PORTRAIT) }
        btnModePro.setOnClickListener { switchCameraMode(CameraMode.PRO) }

        // 15. Tombol Galeri Cepat / Video Snapshot (Berikon SVG ic_gallery)
        btnGallerySnapshot.setOnClickListener {
            vibrateHaptic()
            if (isRecordingVideo) {
                captureVideoSnapshot()
            } else {
                openLastMediaInGallery()
            }
        }

        // 16. Tombol Shutter Utama (Klik untuk Foto/Video, Tahan untuk Burst Mode!)
        btnShutterContainer.setOnClickListener {
            vibrateHaptic()
            if (isCountdownRunning || isBurstShooting) return@setOnClickListener

            if (isRecordingVideo) {
                stopVideoRecording()
                return@setOnClickListener
            }

            val timerSec = timerOptions[selectedTimerIndex]
            if (timerSec > 0) {
                startShutterCountdown(timerSec) {
                    executeShutterAction()
                }
            } else {
                executeShutterAction()
            }
        }

        btnShutterContainer.setOnLongClickListener {
            if (currentCameraMode == CameraMode.PHOTO && !isRecordingVideo && !isCountdownRunning) {
                isBurstShooting = true
                showBadgeMessage("BURST MODE SHOOTING...")
                mainHandler.post(burstRunnable)
                true
            } else {
                false
            }
        }

        btnShutterContainer.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
                if (isBurstShooting) {
                    isBurstShooting = false
                    mainHandler.removeCallbacks(burstRunnable)
                    showBadgeMessage("BURST SELESAI!")
                }
            }
            false
        }

        // 17. Tombol Pause / Resume Saat Rekam Video
        btnPauseResume.setOnClickListener {
            vibrateHaptic()
            val recording = activeRecording ?: return@setOnClickListener
            if (isVideoPaused) {
                recording.resume()
                isVideoPaused = false
                btnPauseResume.imageTintList = ColorStateList.valueOf(Color.WHITE)
                showBadgeMessage("RECORDING RESUMED")
                mainHandler.post(timerRunnable)
            } else {
                recording.pause()
                isVideoPaused = true
                btnPauseResume.imageTintList = ColorStateList.valueOf(Color.parseColor("#FFD600"))
                tvStatusBadge.text = "PAUSED"
            }
        }

        // 18. Tombol Flip Camera
        btnFlipCamera.setOnClickListener {
            flipCameraFrontBack()
        }
    }

    private fun selectProParam(param: ProParamType) {
        vibrateHaptic()
        activeProParam = param
        val buttons = listOf(
            btnProIso to (param == ProParamType.ISO),
            btnProShutter to (param == ProParamType.SHUTTER),
            btnProFocus to (param == ProParamType.FOCUS)
        )
        buttons.forEach { (btn, active) ->
            btn.setTextColor(if (active) Color.parseColor("#FFD600") else Color.WHITE)
            btn.backgroundTintList = ColorStateList.valueOf(
                if (active) Color.parseColor("#44FFFFFF") else Color.TRANSPARENT
            )
        }

        proParamSeekBar.progress = when (param) {
            ProParamType.ISO -> {
                val iso = manualIsoValue
                if (iso == null) 0 else {
                    val minIso = sensorIsoRange.lower
                    val maxIso = sensorIsoRange.upper.coerceAtMost(6400)
                    (((iso - minIso).toFloat() / (maxIso - minIso).coerceAtLeast(1)) * 100f).toInt().coerceIn(1, 100)
                }
            }
            ProParamType.SHUTTER -> {
                val ns = manualShutterNs
                if (ns == null) 0 else {
                    val idx = shutterSpeedOptionsNs.indexOfFirst { it == ns }.coerceAtLeast(0)
                    ((idx.toFloat() / shutterSpeedOptionsNs.lastIndex) * 100f).toInt().coerceIn(1, 100)
                }
            }
            ProParamType.FOCUS -> {
                val fd = manualFocusDistance
                if (fd == null) 0 else {
                    ((fd / sensorMinFocusDist.coerceAtLeast(0.1f)) * 100f).toInt().coerceIn(1, 100)
                }
            }
        }
        refreshProParamLabel()
    }

    private fun refreshProParamLabel() {
        tvProParamValue.text = when (activeProParam) {
            ProParamType.ISO -> manualIsoValue?.let { "ISO $it" } ?: "ISO AUTO"
            ProParamType.SHUTTER -> {
                val ns = manualShutterNs
                if (ns == null) "S AUTO" else {
                    val idx = shutterSpeedOptionsNs.indexOfFirst { it == ns }.coerceAtLeast(0)
                    "S ${shutterSpeedLabels[idx]}"
                }
            }
            ProParamType.FOCUS -> {
                val fd = manualFocusDistance
                if (fd == null) "MF AUTO" else String.format(Locale.US, "MF %.1fD", fd)
            }
        }
    }

    private fun createLogTonemapCurve(): TonemapCurve {
        val curve = floatArrayOf(
            0.00f, 0.06f,
            0.08f, 0.24f,
            0.20f, 0.44f,
            0.40f, 0.63f,
            0.65f, 0.78f,
            0.85f, 0.88f,
            1.00f, 0.94f
        )
        return TonemapCurve(curve, curve, curve)
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun applyLiveProCamera2Controls() {
        val cam = camera ?: return
        try {
            val cam2Control = Camera2CameraControl.from(cam.cameraControl)
            val optionsBuilder = CaptureRequestOptions.Builder()

            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AWB_MODE,
                currentWhiteBalance.awbMode
            )

            if (isLogProfileEnabled && isCurrentModeVideo()) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_CURVE,
                    createLogTonemapCurve()
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_FAST
                )
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_HIGH_QUALITY
                )
            }

            if (currentCameraMode == CameraMode.PRO && (manualIsoValue != null || manualShutterNs != null)) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_OFF
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.SENSOR_SENSITIVITY,
                    manualIsoValue ?: 400
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.SENSOR_EXPOSURE_TIME,
                    manualShutterNs ?: 16_666_666L
                )
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
            }

            if (currentCameraMode == CameraMode.PRO && manualFocusDistance != null) {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_OFF
                )
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.LENS_FOCUS_DISTANCE,
                    manualFocusDistance!!
                )
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    if (isCurrentModeVideo()) {
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    } else {
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    }
                )
            }

            cam2Control.setCaptureRequestOptions(optionsBuilder.build())
        } catch (_: Throwable) {}
    }

    private fun openGcamConfigPicker() {
        try {
            gcamConfigLauncher.launch(arrayOf("text/xml", "application/xml", "*/*"))
        } catch (_: Throwable) {
            Toast.makeText(this, "Tidak dapat membuka pemilih file XML", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openLutFilePicker() {
        try {
            lutFileLauncher.launch(arrayOf("*/*"))
        } catch (_: Throwable) {
            Toast.makeText(this, "Tidak dapat membuka pemilih file .cube", Toast.LENGTH_SHORT).show()
        }
    }

    private fun executeShutterAction() {
        if (isCurrentModeVideo()) {
            if (isRecordingVideo) {
                stopVideoRecording()
            } else {
                startVideoRecording()
            }
        } else {
            takePhotoOrLivePhoto(forceDocScan = isDocumentCurrentlyDetected)
        }
    }

    private fun captureDocumentNow() {
        if (imageCapture != null) {
            takePhotoOrLivePhoto(forceDocScan = true)
        } else {
            val mainBitmap = viewFinder.bitmap ?: return
            livePhotoHelper.saveDirectSnapshotBitmap(
                sourceBitmap = mainBitmap,
                extraDigitalZoom = extraDigitalZoomFactor,
                enableWatermark = isWatermarkEnabled,
                customWatermarkText = customWatermarkText,
                jpegQuality = jpegQuality,
                colorFilter = currentColorFilter,
                isLandscapeHorizontalCrop = false,
                freeFrameMode = LivePhotoHelper.FreeFrameMode.AUTO,
                isDocumentScan = true,
                lutManager = lutManager,
                gcamConfigManager = gcamConfigManager,
                onStatusMessage = { msg -> showBadgeMessage(msg) },
                onMediaSaved = { uri ->
                    lastSavedMediaUri = uri
                    btnGallerySnapshot.text = "OPEN"
                }
            )
        }
    }

    private fun startShutterCountdown(seconds: Int, onFinished: () -> Unit) {
        isCountdownRunning = true
        var remaining = seconds
        tvCountdownTimer.visibility = View.VISIBLE

        val tickRunnable = object : Runnable {
            override fun run() {
                if (remaining > 0) {
                    tvCountdownTimer.text = remaining.toString()
                    tvCountdownTimer.scaleX = 1.4f
                    tvCountdownTimer.scaleY = 1.4f
                    tvCountdownTimer.animate().scaleX(1.0f).scaleY(1.0f).setDuration(400).start()
                    vibrateHaptic()
                    remaining--
                    mainHandler.postDelayed(this, 1000)
                } else {
                    tvCountdownTimer.visibility = View.GONE
                    isCountdownRunning = false
                    onFinished()
                }
            }
        }
        mainHandler.post(tickRunnable)
    }

    private fun applyAspectRatioLayout() {
        viewFinder.scaleType = if (currentAspectRatioMode == LivePhotoHelper.AspectRatioMode.RATIO_FULL) {
            PreviewView.ScaleType.FILL_CENTER
        } else {
            PreviewView.ScaleType.FIT_CENTER
        }
    }

    private fun captureVideoSnapshot() {
        val mainBitmap = viewFinder.bitmap
        if (mainBitmap == null) {
            showBadgeMessage("Menyiapkan frame snapshot...")
            return
        }
        val isVideoNow = isCurrentModeVideo()

        shutterFlashOverlay.visibility = View.VISIBLE
        shutterFlashOverlay.alpha = 0.7f
        shutterFlashOverlay.animate()
            .alpha(0f)
            .setDuration(180)
            .withEndAction { shutterFlashOverlay.visibility = View.GONE }
            .start()

        livePhotoHelper.saveDirectSnapshotBitmap(
            sourceBitmap = mainBitmap,
            extraDigitalZoom = extraDigitalZoomFactor,
            enableWatermark = isWatermarkEnabled,
            customWatermarkText = customWatermarkText,
            jpegQuality = jpegQuality,
            colorFilter = currentColorFilter,
            isLandscapeHorizontalCrop = (isVideoNow && isLandscapeInPortraitEnabled && !isOpenGateEnabled),
            freeFrameMode = if (!isVideoNow) currentFreeFrameMode else LivePhotoHelper.FreeFrameMode.AUTO,
            isDocumentScan = false,
            lutManager = lutManager,
            gcamConfigManager = gcamConfigManager,
            onStatusMessage = { msg -> showBadgeMessage(msg) },
            onMediaSaved = { uri ->
                lastSavedMediaUri = uri
                btnGallerySnapshot.text = "OPEN"
            }
        )
    }

    private fun openLastMediaInGallery() {
        try {
            if (lastSavedMediaUri != null) {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(lastSavedMediaUri, "image/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(intent)
            } else {
                val intent = Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
                startActivity(intent)
            }
        } catch (_: Throwable) {
            showBadgeMessage("Belum ada foto baru, silakan potret dulu!")
        }
    }

    private fun showVideoQualityAndFpsDialog() {
        val titles = videoPresets.map { it.title }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setIcon(R.drawable.ic_settings)
            .setTitle("Pilih Kualitas Video & FPS")
            .setSingleChoiceItems(titles, selectedVideoPresetIndex) { dialog, which ->
                selectedVideoPresetIndex = which
                val preset = videoPresets[which]
                btnResolution.text = preset.label
                btnResolution.setTextColor(
                    if (preset.quality == Quality.UHD || preset.fps == 60) {
                        Color.parseColor("#FFD600")
                    } else {
                        Color.WHITE
                    }
                )
                saveSettings()
                showBadgeMessage("VIDEO: ${preset.label} (${preset.fps} FPS)")
                bindCameraUseCases()
                dialog.dismiss()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showProSettingsDialog() {
        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()

        val scrollView = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        scrollView.addView(container)

        val tvLensInfo = TextView(this).apply {
            text = "Lensa Terdeteksi: $detectedFocalLengthsInfo"
            setTextColor(Color.parseColor("#FFD600"))
            textSize = 12f
            setPadding(0, 4, 0, 8)
        }
        container.addView(tvLensInfo)

        // Bagian Import Config GCam (.xml)
        val tvGcamStatus = TextView(this).apply {
            text = gcamConfigManager.getSummaryText()
            textSize = 11f
            setPadding(0, 4, 0, 6)
        }
        container.addView(tvGcamStatus)

        val gcamBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 10)
        }
        val btnImportGcam = MaterialButton(this).apply {
            text = "Import Config XML"
            textSize = 11f
            setIconResource(R.drawable.ic_config)
            iconPadding = (6 * density).toInt()
            setOnClickListener { openGcamConfigPicker() }
        }
        val btnResetGcam = MaterialButton(this).apply {
            text = "Reset"
            textSize = 11f
            setOnClickListener {
                gcamConfigManager.resetConfig()
                tvGcamStatus.text = gcamConfigManager.getSummaryText()
                showBadgeMessage("Config GCam dikembalikan ke Default")
            }
        }
        gcamBtnRow.addView(btnImportGcam)
        gcamBtnRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams((8 * density).toInt(), 1) })
        gcamBtnRow.addView(btnResetGcam)
        container.addView(gcamBtnRow)

        // Bagian Import Custom 3D LUT (.cube)
        val tvLutStatus = TextView(this).apply {
            text = lutManager.getSummaryText()
            textSize = 11f
            setPadding(0, 4, 0, 6)
        }
        container.addView(tvLutStatus)

        val lutBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 12)
        }
        val btnImportLut = MaterialButton(this).apply {
            text = "Import LUT .cube"
            textSize = 11f
            setIconResource(R.drawable.ic_lut)
            iconPadding = (6 * density).toInt()
            setOnClickListener { openLutFilePicker() }
        }
        val btnClearLut = MaterialButton(this).apply {
            text = "Hapus"
            textSize = 11f
            setOnClickListener {
                lutManager.clearCustomLut()
                updateLutUiState()
                tvLutStatus.text = lutManager.getSummaryText()
                showBadgeMessage("Custom LUT dihapus")
            }
        }
        lutBtnRow.addView(btnImportLut)
        lutBtnRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams((8 * density).toInt(), 1) })
        lutBtnRow.addView(btnClearLut)
        container.addView(lutBtnRow)

        val swAutoDoc = SwitchCompat(this).apply {
            text = "Auto Document Detector & Scanner (Mode Foto)"
            isChecked = isAutoDocDetectEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swAutoDoc)

        val swHistogram = SwitchCompat(this).apply {
            text = "Tampilkan Live Histogram Cahaya"
            isChecked = isHistogramEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swHistogram)

        val swDirtyLens = SwitchCompat(this).apply {
            text = "Deteksi Lensa Kotor / Buram Otomatis"
            isChecked = isDirtyLensDetectorEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swDirtyLens)

        val swSuperZoom100x = SwitchCompat(this).apply {
            text = "Aktifkan Super Zoom 100x (Foto & Video)"
            isChecked = isSuperZoom100xEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swSuperZoom100x)

        val swAutoMultiLens = SwitchCompat(this).apply {
            text = "Auto-Detect & Pindah Semua Lensa Fisik"
            isChecked = isAutoMultiLensEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swAutoMultiLens)

        val swOptimize = SwitchCompat(this).apply {
            text = "Optimalkan Perangkat (Anti-Lag & Stabil)"
            isChecked = isDeviceOptimized
            setPadding(0, 10, 0, 10)
        }
        container.addView(swOptimize)

        val swNatural = SwitchCompat(this).apply {
            text = "Natural Mode (Warna & Detail Alami)"
            isChecked = isNaturalMode
            setPadding(0, 10, 0, 10)
        }
        container.addView(swNatural)

        val swAutoPhotoStab = SwitchCompat(this).apply {
            text = "Auto-Detect OIS + EIS Bawaan (Mode Foto)"
            isChecked = isAutoPhotoStabilizer
            setPadding(0, 10, 0, 10)
        }
        container.addView(swAutoPhotoStab)

        val swTouchShutter = SwitchCompat(this).apply {
            text = "Touch Shutter (Sentuh Layar untuk Memotret)"
            isChecked = isTouchShutterEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swTouchShutter)

        val swVideoAudio = SwitchCompat(this).apply {
            text = "Rekam Suara Mikrofon Saat Video"
            isChecked = isVideoAudioEnabled
            setPadding(0, 10, 0, 10)
        }
        container.addView(swVideoAudio)

        val swAntiFlicker = SwitchCompat(this).apply {
            text = "Anti-Flicker Otomatis (Bebas Kedip Lampu 50/60Hz)"
            isChecked = isAntiFlickerEnabled
            setPadding(0, 10, 0, 14)
        }
        container.addView(swAntiFlicker)

        val tvQualityLabel = TextView(this).apply {
            text = "Kualitas Gambar Foto:"
            setPadding(0, 8, 0, 6)
        }
        container.addView(tvQualityLabel)

        val qualityOptions = arrayOf(
            "Super Fine (100% - Detail Maksimal)",
            "Fine (95% - Direkomendasikan)",
            "Normal (85% - Hemat Memori)"
        )
        val spinnerQuality = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                qualityOptions
            )
            setSelection(
                when (jpegQuality) {
                    100 -> 0
                    95 -> 1
                    else -> 2
                }
            )
        }
        container.addView(spinnerQuality)

        val swWatermark = SwitchCompat(this).apply {
            text = "Tampilkan Watermark di Foto"
            isChecked = isWatermarkEnabled
            setPadding(0, 18, 0, 8)
        }
        container.addView(swWatermark)

        val tvWatermarkLabel = TextView(this).apply {
            text = "Custom Teks Watermark:"
            setPadding(0, 6, 0, 4)
        }
        container.addView(tvWatermarkLabel)

        val etCustomWatermark = EditText(this).apply {
            hint = "Contoh: Shot on RifqyCamera"
            setText(customWatermarkText)
            setSingleLine(true)
        }
        container.addView(etCustomWatermark)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setIcon(R.drawable.ic_settings)
            .setTitle("Pengaturan RifqyCamera")
            .setView(scrollView)
            .setPositiveButton("Simpan") { _, _ ->
                isAutoDocDetectEnabled = swAutoDoc.isChecked
                isHistogramEnabled = swHistogram.isChecked
                isDirtyLensDetectorEnabled = swDirtyLens.isChecked
                isSuperZoom100xEnabled = swSuperZoom100x.isChecked
                isAutoMultiLensEnabled = swAutoMultiLens.isChecked
                isDeviceOptimized = swOptimize.isChecked
                isNaturalMode = swNatural.isChecked
                isAutoPhotoStabilizer = swAutoPhotoStab.isChecked
                isTouchShutterEnabled = swTouchShutter.isChecked
                isVideoAudioEnabled = swVideoAudio.isChecked
                isAntiFlickerEnabled = swAntiFlicker.isChecked
                jpegQuality = when (spinnerQuality.selectedItemPosition) {
                    0 -> 100
                    1 -> 95
                    else -> 85
                }
                isWatermarkEnabled = swWatermark.isChecked
                val inputWm = etCustomWatermark.text.toString().trim()
                customWatermarkText = if (inputWm.isEmpty()) "Shot on RifqyCamera" else inputWm

                if (!isDirtyLensDetectorEnabled) {
                    tvDirtyLensWarning.visibility = View.GONE
                }

                saveSettings()
                updateTopBarVisibilityForMode()
                updateZoomButtonsVisibility()
                showBadgeMessage("Pengaturan disimpan!")
                if (!isRecordingVideo) {
                    bindCameraUseCases()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun flipCameraFrontBack() {
        vibrateHaptic()
        stabilizerManager.notifyCameraFlipStart()

        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        stabilizerManager.isFrontCamera = (lensFacing == CameraSelector.LENS_FACING_FRONT)

        cameraFrameContainer.animate().cancel()
        cameraFrameContainer.animate()
            .rotationYBy(180f)
            .setDuration(220)
            .withEndAction {
                cameraFrameContainer.rotationY = 0f
            }
            .start()

        bindCameraUseCases()
    }

    private fun switchCameraMode(newMode: CameraMode) {
        if (isRecordingVideo) {
            showBadgeMessage("Hentikan rekaman video terlebih dahulu!")
            return
        }
        if (currentCameraMode == newMode) return

        vibrateHaptic()
        currentCameraMode = newMode
        updateTopBarVisibilityForMode()

        val modes = mapOf(
            CameraMode.NIGHT to btnModeNight,
            CameraMode.PHOTO to btnModePhoto,
            CameraMode.VIDEO to btnModeVideo,
            CameraMode.PORTRAIT to btnModePortrait,
            CameraMode.PRO to btnModePro
        )
        modes.forEach { (mode, button) ->
            if (mode == newMode) {
                button.setTextColor(Color.parseColor("#FFD600"))
                button.textSize = 13f
            } else {
                button.setTextColor(Color.parseColor("#AAAAAA"))
                button.textSize = 11f
            }
        }

        if (isCurrentModeVideo()) {
            val preset = videoPresets[selectedVideoPresetIndex]
            val prefix = when (newMode) {
                CameraMode.PRO -> "PRO VIDEO"
                else -> "VIDEO"
            }
            showBadgeMessage("$prefix: ${preset.label} (${preset.fps} FPS)")
        } else {
            showBadgeMessage("MODE: ${newMode.name}")
        }

        bindCameraUseCases()
    }

    /**
     * Inisialisasi Kamera Aman: Langsung bind kamera begitu ProcessCameraProvider siap
     * tanpa menunggu ExtensionsManager (mencegah native crash / hang 3 detik saat startup).
     */
    private fun initializeCameraSystem() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                bindCameraUseCases()

                // Muat ExtensionsManager secara pasif di latar belakang setelah kamera tampil
                mainHandler.postDelayed({
                    if (!isDestroyed && !isFinishing && !isShowingCrashScreen) {
                        try {
                            val extFuture = ExtensionsManager.getInstanceAsync(applicationContext, provider)
                            extFuture.addListener({
                                try {
                                    extensionsManager = extFuture.get()
                                } catch (_: Throwable) {
                                    extensionsManager = null
                                }
                            }, ContextCompat.getMainExecutor(this))
                        } catch (_: Throwable) {
                            extensionsManager = null
                        }
                    }
                }, 1200L)
            } catch (t: Throwable) {
                showBadgeMessage("Gagal inisialisasi kamera: ${t.localizedMessage}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun bindCameraUseCases() {
        val provider = cameraProvider ?: return
        val activePreset = videoPresets[selectedVideoPresetIndex]

        val baseSelector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()

        val finalSelector = getSelectorWithExtensions(baseSelector)
        val isVideoMode = isCurrentModeVideo()

        val targetAspectRatio = when {
            isVideoMode && isOpenGateEnabled -> AspectRatio.RATIO_4_3
            isVideoMode -> AspectRatio.RATIO_16_9
            currentAspectRatioMode == LivePhotoHelper.AspectRatioMode.RATIO_16_9 ||
                currentAspectRatioMode == LivePhotoHelper.AspectRatioMode.RATIO_FULL -> AspectRatio.RATIO_16_9
            else -> AspectRatio.RATIO_4_3
        }

        val previewBuilder = Preview.Builder()
            .setTargetAspectRatio(targetAspectRatio)

        try {
            val previewExt = Camera2Interop.Extender(previewBuilder)
            if (currentWhiteBalance != WhiteBalancePreset.AUTO) {
                previewExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_MODE,
                    currentWhiteBalance.awbMode
                )
            }

            if (currentCameraMode == CameraMode.NIGHT && !isHardwareNightExtensionActive) {
                previewExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_MODE,
                    CaptureRequest.CONTROL_MODE_USE_SCENE_MODE
                )
                previewExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_SCENE_MODE,
                    CaptureRequest.CONTROL_SCENE_MODE_NIGHT
                )
            }

            if (isVideoMode) {
                previewExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    Range(activePreset.fps, activePreset.fps)
                )
                if (isLogProfileEnabled) {
                    previewExt.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_MODE,
                        CaptureRequest.TONEMAP_MODE_CONTRAST_CURVE
                    )
                    previewExt.setCaptureRequestOption(
                        CaptureRequest.TONEMAP_CURVE,
                        createLogTonemapCurve()
                    )
                }
                if (stabilizerManager.isHardwareStabilizationEnabled() && !isOpenGateEnabled) {
                    previewExt.setCaptureRequestOption(
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON
                    )
                }
            }

            if (isNaturalMode || (isLogProfileEnabled && isVideoMode)) {
                previewExt.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_FAST
                )
            }
        } catch (_: Throwable) {}

        preview = previewBuilder.build().also {
            it.setSurfaceProvider(viewFinder.surfaceProvider)
        }

        val imgBuilder = ImageCapture.Builder()
            .setTargetAspectRatio(targetAspectRatio)
            .setCaptureMode(
                if (isDeviceOptimized && currentCameraMode != CameraMode.NIGHT) {
                    ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
                } else {
                    ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
                }
            )
            .setFlashMode(flashMode)
            .setJpegQuality(jpegQuality)

        try {
            val imgExt = Camera2Interop.Extender(imgBuilder)
            if (currentWhiteBalance != WhiteBalancePreset.AUTO) {
                imgExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_MODE,
                    currentWhiteBalance.awbMode
                )
            }
            if (currentCameraMode == CameraMode.NIGHT && !isHardwareNightExtensionActive) {
                imgExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_MODE,
                    CaptureRequest.CONTROL_MODE_USE_SCENE_MODE
                )
                imgExt.setCaptureRequestOption(
                    CaptureRequest.CONTROL_SCENE_MODE,
                    CaptureRequest.CONTROL_SCENE_MODE_NIGHT
                )
            }
            if (isNaturalMode) {
                imgExt.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_FAST
                )
                imgExt.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_FAST
                )
            }
        } catch (_: Throwable) {}

        imageCapture = imgBuilder.build()

        val needAnalysis = (!isVideoMode && currentCameraMode == CameraMode.PHOTO && isAutoDocDetectEnabled) ||
            isHistogramEnabled ||
            currentCameraMode == CameraMode.PRO ||
            (!isVideoMode && isDirtyLensDetectorEnabled)

        imageAnalysis = if (needAnalysis) {
            ImageAnalysis.Builder()
                .setTargetAspectRatio(AspectRatio.RATIO_4_3)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().also { analysis ->
                    analysis.setAnalyzer(analysisExecutor) { proxy ->
                        analyzeLiveFrame(proxy)
                    }
                }
        } else {
            null
        }

        if (!isRecordingVideo || videoCapture == null) {
            val qualitySelector = QualitySelector.from(
                activePreset.quality,
                FallbackStrategy.higherQualityOrLowerThan(Quality.FHD)
            )
            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .build()
            videoCapture = VideoCapture.withOutput(recorder)
        }

        try {
            provider.unbindAll()

            camera = when {
                isVideoMode -> {
                    when {
                        isOpenGateEnabled -> {
                            videoCapture?.targetRotation = Surface.ROTATION_0
                            val openGateViewPort = ViewPort.Builder(Rational(4, 3), Surface.ROTATION_0)
                                .setScaleType(ViewPort.FILL_CENTER)
                                .build()
                            val group = UseCaseGroup.Builder()
                                .setViewPort(openGateViewPort)
                                .addUseCase(preview!!)
                                .addUseCase(videoCapture!!)
                                .build()
                            provider.bindToLifecycle(this, baseSelector, group)
                        }
                        isLandscapeInPortraitEnabled -> {
                            videoCapture?.targetRotation = Surface.ROTATION_0
                            val landscapeViewPort = ViewPort.Builder(Rational(16, 9), Surface.ROTATION_0)
                                .setScaleType(ViewPort.FILL_CENTER)
                                .build()
                            val groupBuilder = UseCaseGroup.Builder()
                                .setViewPort(landscapeViewPort)
                                .addUseCase(preview!!)
                                .addUseCase(videoCapture!!)
                            if (imageAnalysis != null && currentCameraMode == CameraMode.PRO) {
                                groupBuilder.addUseCase(imageAnalysis!!)
                            }
                            try {
                                provider.bindToLifecycle(this, baseSelector, groupBuilder.build())
                            } catch (_: Throwable) {
                                val fallbackGroup = UseCaseGroup.Builder()
                                    .setViewPort(landscapeViewPort)
                                    .addUseCase(preview!!)
                                    .addUseCase(videoCapture!!)
                                    .build()
                                provider.bindToLifecycle(this, baseSelector, fallbackGroup)
                            }
                        }
                        else -> {
                            videoCapture?.targetRotation = Surface.ROTATION_0
                            if (imageAnalysis != null && (isHistogramEnabled || currentCameraMode == CameraMode.PRO)) {
                                try {
                                    provider.bindToLifecycle(this, baseSelector, preview, videoCapture, imageAnalysis)
                                } catch (_: Throwable) {
                                    provider.bindToLifecycle(this, baseSelector, preview, videoCapture)
                                }
                            } else {
                                provider.bindToLifecycle(this, baseSelector, preview, videoCapture)
                            }
                        }
                    }
                }
                currentCameraMode == CameraMode.PHOTO && isLivePhotoEnabled && videoCapture != null -> {
                    try {
                        provider.bindToLifecycle(this, baseSelector, preview, imageCapture, videoCapture)
                    } catch (_: Throwable) {
                        provider.bindToLifecycle(this, baseSelector, preview, imageCapture)
                    }
                }
                imageAnalysis != null -> {
                    try {
                        provider.bindToLifecycle(this, finalSelector, preview, imageCapture, imageAnalysis)
                    } catch (_: Throwable) {
                        provider.bindToLifecycle(this, finalSelector, preview, imageCapture)
                    }
                }
                else -> {
                    provider.bindToLifecycle(this, finalSelector, preview, imageCapture)
                }
            }

            setupZoomAndMultiLensCapabilities()
            detectHardwareLensesAndOis()
            applyGcamExposureIfLoaded()
            stabilizerManager.applyCurrentMode()

            if (currentCameraMode == CameraMode.PRO || (isLogProfileEnabled && isVideoMode)) {
                applyLiveProCamera2Controls()
            } else if (currentCameraMode == CameraMode.NIGHT && !isHardwareNightExtensionActive) {
                val evRange = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                if (evRange != null && evRange.upper >= 2) {
                    camera?.cameraControl?.setExposureCompensationIndex(2.coerceAtMost(evRange.upper))
                }
            }

            if (stabilizerManager.currentMode != StabilizerManager.Mode.HORIZON_LOCK) {
                applyEffectiveZoom(1.0f, updateSeekBar = true)
            }

        } catch (_: Throwable) {
            try {
                provider.unbindAll()
                val safePreview = Preview.Builder().build().also {
                    it.setSurfaceProvider(viewFinder.surfaceProvider)
                }
                preview = safePreview
                camera = if (isVideoMode) {
                    provider.bindToLifecycle(this, baseSelector, safePreview, videoCapture)
                } else {
                    provider.bindToLifecycle(this, baseSelector, safePreview, imageCapture)
                }
                setupZoomAndMultiLensCapabilities()
                applyEffectiveZoom(1.0f, updateSeekBar = true)
            } catch (_: Throwable) {
                showBadgeMessage("Kamera menyesuaikan perangkat...")
            }
        }
    }

    private fun applyGcamExposureIfLoaded() {
        try {
            val profile = gcamConfigManager.activeProfile
            if (!profile.isLoaded || profile.exposureCompensation == 0) return
            val state = camera?.cameraInfo?.exposureState ?: return
            if (!state.isExposureCompensationSupported) return
            val clamped = profile.exposureCompensation.coerceIn(
                state.exposureCompensationRange.lower,
                state.exposureCompensationRange.upper
            )
            camera?.cameraControl?.setExposureCompensationIndex(clamped)
        } catch (_: Throwable) {}
    }

    private fun analyzeLiveFrame(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (now - lastAnalysisTimeMs < 360L) {
                image.close()
                return
            }
            lastAnalysisTimeMs = now

            val plane = image.planes[0]
            val buffer = plane.buffer
            val width = image.width
            val height = image.height
            val rowStride = plane.rowStride

            var brightPixels = 0
            var sharpEdgeTransitions = 0
            var totalSamples = 0
            var lumaSum = 0L
            val histBins = IntArray(32)

            val startX = (width * 0.20f).toInt()
            val endX = (width * 0.80f).toInt()
            val startY = (height * 0.20f).toInt()
            val endY = (height * 0.80f).toInt()
            val step = 12

            var y = startY
            while (y < endY) {
                var prevLuma = -1
                var x = startX
                while (x < endX) {
                    val idx = y * rowStride + x
                    if (idx >= 0 && idx < buffer.limit()) {
                        val luma = buffer.get(idx).toInt() and 0xFF
                        totalSamples++
                        lumaSum += luma
                        histBins[(luma ushr 3).coerceIn(0, 31)]++
                        if (luma > 135) brightPixels++
                        if (prevLuma != -1 && abs(luma - prevLuma) > 36) {
                            sharpEdgeTransitions++
                        }
                        prevLuma = luma
                    }
                    x += step
                }
                y += step
            }

            if (totalSamples > 0) {
                val brightRatio = brightPixels.toFloat() / totalSamples.toFloat()
                val edgeRatio = sharpEdgeTransitions.toFloat() / totalSamples.toFloat()
                val meanLuma = lumaSum.toFloat() / totalSamples.toFloat()

                if (currentCameraMode == CameraMode.PHOTO && isAutoDocDetectEnabled) {
                    val isDocLike = (brightRatio in 0.32f..0.96f) && (edgeRatio >= 0.085f)
                    consecutiveDocFrames = if (isDocLike) {
                        (consecutiveDocFrames + 1).coerceAtMost(5)
                    } else {
                        (consecutiveDocFrames - 1).coerceAtLeast(0)
                    }

                    val shouldShow = consecutiveDocFrames >= 2
                    if (shouldShow != isDocumentCurrentlyDetected) {
                        isDocumentCurrentlyDetected = shouldShow
                        mainHandler.post {
                            if (!isDestroyed && !isShowingCrashScreen && currentCameraMode == CameraMode.PHOTO && isAutoDocDetectEnabled) {
                                docDetectOverlay.visibility = if (shouldShow) View.VISIBLE else View.GONE
                            }
                        }
                    }
                }

                if (isDirtyLensDetectorEnabled && !isCurrentModeVideo()) {
                    val looksSmudged = (meanLuma in 55f..220f) && (edgeRatio < 0.012f)
                    consecutiveDirtyLensFrames = if (looksSmudged) {
                        (consecutiveDirtyLensFrames + 1).coerceAtMost(6)
                    } else {
                        (consecutiveDirtyLensFrames - 1).coerceAtLeast(0)
                    }
                    val showWarning = consecutiveDirtyLensFrames >= 4
                    mainHandler.post {
                        if (!isDestroyed && !isShowingCrashScreen) {
                            tvDirtyLensWarning.visibility = if (showWarning) View.VISIBLE else View.GONE
                        }
                    }
                }

                if (isHistogramEnabled || currentCameraMode == CameraMode.PRO) {
                    val histBmp = renderHistogramBitmap(histBins)
                    mainHandler.post {
                        if (!isDestroyed && !isShowingCrashScreen && (isHistogramEnabled || currentCameraMode == CameraMode.PRO)) {
                            ivHistogramOverlay.visibility = View.VISIBLE
                            ivHistogramOverlay.setImageBitmap(histBmp)
                        }
                    }
                }
            }
        } catch (_: Throwable) {
        } finally {
            try {
                image.close()
            } catch (_: Throwable) {}
        }
    }

    private fun renderHistogramBitmap(bins: IntArray): Bitmap {
        val w = 128
        val h = 48
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val maxVal = max(1, bins.maxOrNull() ?: 1)

        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CCFFD600")
            style = Paint.Style.FILL
        }
        val binW = w.toFloat() / bins.size
        for (i in bins.indices) {
            val barH = (bins[i].toFloat() / maxVal) * (h - 4f)
            val left = i * binW
            canvas.drawRect(left, h - barH, left + binW - 1f, h.toFloat(), barPaint)
        }
        return bmp
    }

    @SuppressLint("UnsafeOptInUsageError")
    private fun detectHardwareLensesAndOis() {
        try {
            val camInfo = camera?.cameraInfo ?: return
            val chars = Camera2CameraInfo.from(camInfo)

            chars.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)?.let {
                sensorIsoRange = it
            }
            chars.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)?.let {
                if (it > 0f) sensorMinFocusDist = it
            }

            val focalLengths = chars.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            )
            val lensNames = mutableListOf<String>()
            if (minHardwareZoomRatio < 0.9f) lensNames.add("Ultrawide")
            lensNames.add("Wide 1x")
            if (maxHardwareZoomRatio >= 5.0f) lensNames.add("Telephoto")
            if (focalLengths != null && focalLengths.isNotEmpty()) {
                lensNames.add("(${focalLengths.joinToString("/")}mm)")
            }
            detectedFocalLengthsInfo = lensNames.joinToString(" + ")
        } catch (_: Throwable) {}
    }

    private fun getSelectorWithExtensions(baseSelector: CameraSelector): CameraSelector {
        isHardwareNightExtensionActive = false
        isHardwareBokehExtensionActive = false

        val extMgr = extensionsManager ?: return baseSelector
        if (isRecordingVideo || isLivePhotoEnabled || isCurrentModeVideo() || currentCameraMode == CameraMode.PRO) {
            return baseSelector
        }

        val targetExt = when (currentCameraMode) {
            CameraMode.NIGHT -> ExtensionMode.NIGHT
            CameraMode.PORTRAIT -> ExtensionMode.BOKEH
            else -> ExtensionMode.NONE
        }

        if (targetExt != ExtensionMode.NONE) {
            try {
                if (extMgr.isExtensionAvailable(baseSelector, targetExt)) {
                    if (targetExt == ExtensionMode.NIGHT) isHardwareNightExtensionActive = true
                    if (targetExt == ExtensionMode.BOKEH) isHardwareBokehExtensionActive = true
                    return extMgr.getExtensionEnabledCameraSelector(baseSelector, targetExt)
                }
            } catch (_: Throwable) {}
        }
        return baseSelector
    }

    private fun setupZoomAndMultiLensCapabilities() {
        val camInfo = camera?.cameraInfo ?: return

        try {
            camInfo.zoomState.removeObservers(this)
            camInfo.zoomState.observe(this) { state ->
                if (state == null || isShowingCrashScreen) return@observe
                minHardwareZoomRatio = state.minZoomRatio.coerceAtLeast(0.4f)
                maxHardwareZoomRatio = state.maxZoomRatio.coerceAtLeast(1.0f)

                if (isAutoMultiLensEnabled && minHardwareZoomRatio < 0.95f) {
                    btnZoom05.visibility = View.VISIBLE
                    btnZoom05.text = String.format(Locale.US, "%.1f", minHardwareZoomRatio)
                } else {
                    btnZoom05.visibility = View.GONE
                }

                updateZoomButtonsVisibility()
            }
        } catch (_: Throwable) {}
    }

    private fun highlightActiveLensButton(zoom: Float) {
        val buttons = listOf(
            btnZoom05 to (zoom < 0.9f),
            btnZoom1 to (zoom >= 0.9f && zoom < 1.8f),
            btnZoom2 to (zoom >= 1.8f && zoom < 4.2f),
            btnZoom5 to (zoom >= 4.2f && zoom < 8.5f),
            btnZoom10 to (zoom >= 8.5f && zoom < 22.0f),
            btnZoom30 to (zoom >= 22.0f && zoom < 70.0f),
            btnZoom100 to (zoom >= 70.0f)
        )
        buttons.forEach { (btn, isActive) ->
            if (isActive) {
                btn.setTextColor(Color.parseColor("#FFD600"))
                btn.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#44FFFFFF"))
            } else {
                btn.setTextColor(Color.WHITE)
                btn.backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)
            }
        }
    }

    private fun animateSmoothZoomTo(targetRatio: Float, durationMs: Long = 320) {
        val safeMin = minHardwareZoomRatio.coerceAtLeast(0.4f)
        val clampedTarget = targetRatio.coerceIn(safeMin, getMaxAllowedZoom())

        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(currentEffectiveZoom, clampedTarget).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val value = animator.animatedValue as Float
                applyEffectiveZoom(value, updateSeekBar = true)
            }
            start()
        }
    }

    private fun takePhotoOrLivePhoto(forceDocScan: Boolean = false) {
        val imgCap = imageCapture ?: return
        val useLivePhoto = (currentCameraMode == CameraMode.PHOTO) && isLivePhotoEnabled && !forceDocScan

        val isFrontFlash = (lensFacing == CameraSelector.LENS_FACING_FRONT && flashMode != ImageCapture.FLASH_MODE_OFF)
        val useComputationalNight = (currentCameraMode == CameraMode.NIGHT) && !isHardwareNightExtensionActive
        val useSoftwarePortrait = (currentCameraMode == CameraMode.PORTRAIT) && !isHardwareBokehExtensionActive

        livePhotoHelper.capturePhotoOrLivePhoto(
            imageCapture = imgCap,
            videoCapture = videoCapture,
            isLivePhotoEnabled = useLivePhoto,
            enableWatermark = isWatermarkEnabled,
            customWatermarkText = customWatermarkText,
            jpegQuality = jpegQuality,
            isFrontCamera = (lensFacing == CameraSelector.LENS_FACING_FRONT),
            extraDigitalZoom = extraDigitalZoomFactor,
            colorFilter = currentColorFilter,
            aspectRatioMode = currentAspectRatioMode,
            freeFrameMode = currentFreeFrameMode,
            isDocumentScanMode = forceDocScan,
            isNightMode = useComputationalNight,
            isPortraitMode = useSoftwarePortrait,
            portraitBokehStrength = portraitBokehStrength,
            focusNormX = focusNormX,
            focusNormY = focusNormY,
            lutManager = lutManager,
            gcamConfigManager = gcamConfigManager,
            onShutterEffect = {
                shutterFlashOverlay.visibility = View.VISIBLE
                shutterFlashOverlay.alpha = if (isFrontFlash) 1.0f else 0.85f
                shutterFlashOverlay.animate()
                    .alpha(0f)
                    .setDuration(if (isFrontFlash) 550 else 220)
                    .withEndAction { shutterFlashOverlay.visibility = View.GONE }
                    .start()
            },
            onStatusMessage = { msg ->
                showBadgeMessage(msg)
            },
            onMediaSaved = { uri ->
                lastSavedMediaUri = uri
                btnGallerySnapshot.text = "OPEN"
            }
        )
    }

    @SuppressLint("MissingPermission", "UnsafeOptInUsageError")
    private fun startVideoRecording() {
        val vidCap = videoCapture ?: return

        if (isLandscapeInPortraitEnabled || isOpenGateEnabled) {
            vidCap.targetRotation = Surface.ROTATION_0
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = when {
            isOpenGateEnabled -> "RIFQY_OPENGATE_"
            currentCameraMode == CameraMode.PRO -> "RIFQY_PRO_"
            isLandscapeInPortraitEnabled -> "RIFQY_LREC_16x9_"
            else -> "RIFQY_VID_"
        }
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$prefix$timestamp")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/RifqyCamera")
            }
        }

        val mediaStoreOptions = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        var pendingRecording = vidCap.output.prepareRecording(this, mediaStoreOptions)

        if (isVideoAudioEnabled &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingRecording = pendingRecording.withAudioEnabled()
        }

        pendingRecording = pendingRecording.asPersistentRecording()

        activeRecording = pendingRecording.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    isRecordingVideo = true
                    isVideoPaused = false
                    recordingStartTime = System.currentTimeMillis()

                    btnPauseResume.visibility = View.VISIBLE
                    tvStatusBadge.visibility = View.VISIBLE
                    btnGallerySnapshot.text = "SNAP"
                    btnGallerySnapshot.setTextColor(Color.parseColor("#FFD600"))
                    btnGallerySnapshot.iconTint = ColorStateList.valueOf(Color.parseColor("#FFD600"))

                    shutterInnerCircle.animate().scaleX(0.6f).scaleY(0.6f).setDuration(200).start()
                    mainHandler.post(timerRunnable)
                }
                is VideoRecordEvent.Finalize -> {
                    isRecordingVideo = false
                    isVideoPaused = false
                    activeRecording = null
                    mainHandler.removeCallbacks(timerRunnable)

                    btnPauseResume.visibility = View.GONE
                    btnGallerySnapshot.text = "OPEN"
                    btnGallerySnapshot.setTextColor(Color.WHITE)
                    btnGallerySnapshot.iconTint = ColorStateList.valueOf(Color.WHITE)
                    shutterInnerCircle.animate().scaleX(1.0f).scaleY(1.0f).setDuration(200).start()

                    if (!event.hasError()) {
                        lastSavedMediaUri = event.outputResults.outputUri
                        showBadgeMessage(
                            when {
                                isOpenGateEnabled -> "Video Open Gate 4:3 tersimpan di Galeri!"
                                isLandscapeInPortraitEnabled -> "Video Landscape 16:9 tersimpan di Galeri!"
                                else -> "Video tersimpan di Galeri!"
                            }
                        )
                    } else {
                        showBadgeMessage("Error video: ${event.error}")
                    }
                }
            }
        }
    }

    private fun stopVideoRecording() {
        activeRecording?.stop()
        activeRecording = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouchAndPinchGestures() {
        val scaleGestureDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val factor = detector.scaleFactor
                    if (!factor.isFinite()) return false
                    val safeMin = minHardwareZoomRatio.coerceAtLeast(0.4f)
                    val nextZoom = (currentEffectiveZoom * factor)
                        .coerceIn(safeMin, getMaxAllowedZoom())
                    applyEffectiveZoom(nextZoom, updateSeekBar = true)
                    return true
                }
            }
        )

        val tapGestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    isAeAfLocked = false
                    triggerTapToFocus(e.x, e.y, lockAeAf = false)
                    if (isTouchShutterEnabled && !isCurrentModeVideo()) {
                        mainHandler.postDelayed({ btnShutterContainer.performClick() }, 350)
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    isAeAfLocked = true
                    triggerTapToFocus(e.x, e.y, lockAeAf = true)
                    showBadgeMessage("AE/AF LOCKED (Ketuk 1x untuk Buka Kunci)")
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    flipCameraFrontBack()
                    return true
                }
            }
        )

        viewFinder.setOnTouchListener { _, event ->
            scaleGestureDetector.onTouchEvent(event)
            tapGestureDetector.onTouchEvent(event)
            true
        }
    }

    private fun triggerTapToFocus(x: Float, y: Float, lockAeAf: Boolean = false) {
        val control = camera?.cameraControl ?: return
        val factory = viewFinder.meteringPointFactory
        val point = factory.createPoint(x, y)

        if (viewFinder.width > 0 && viewFinder.height > 0) {
            focusNormX = (x / viewFinder.width.toFloat()).coerceIn(0.15f, 0.85f)
            focusNormY = (y / viewFinder.height.toFloat()).coerceIn(0.15f, 0.85f)
        }

        val builder = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
        if (lockAeAf) {
            builder.disableAutoCancel()
        } else {
            builder.setAutoCancelDuration(4, TimeUnit.SECONDS)
        }

        control.startFocusAndMetering(builder.build())
        vibrateHaptic()

        focusRing.translationX = x - (focusRing.width / 2f)
        focusRing.translationY = y - (focusRing.height / 2f)
        focusRing.visibility = View.VISIBLE
        focusRing.scaleX = if (lockAeAf) 1.5f else 1.35f
        focusRing.scaleY = if (lockAeAf) 1.5f else 1.35f
        focusRing.animate().scaleX(1.0f).scaleY(1.0f).setDuration(200).start()

        exposureContainer.visibility = View.VISIBLE

        hideUiRunnable?.let { mainHandler.removeCallbacks(it) }
        hideUiRunnable = Runnable {
            if (!isAeAfLocked) {
                focusRing.visibility = View.GONE
            }
            exposureContainer.visibility = View.GONE
        }
        mainHandler.postDelayed(hideUiRunnable!!, 3500)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isShowingCrashScreen) return super.onKeyDown(keyCode, event)
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN -> {
                btnShutterContainer.performClick()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun showBadgeMessage(message: String) {
        if (isRecordingVideo || isShowingCrashScreen) return
        tvStatusBadge.text = message
        tvStatusBadge.visibility = View.VISIBLE
        tvStatusBadge.removeCallbacks(hideBadgeRunnable)
        tvStatusBadge.postDelayed(hideBadgeRunnable, 2400)
    }

    private val hideBadgeRunnable = Runnable {
        if (!isRecordingVideo && !isShowingCrashScreen) {
            tvStatusBadge.visibility = View.GONE
        }
    }

    private fun vibrateHaptic() {
        try {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(25)
            }
        } catch (_: Throwable) {}
    }

    private fun hasRequiredPermissions(): Boolean {
        val cam = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val aud = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        return cam && aud
    }

    private fun requestCameraPermissions() {
        val perms = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            perms.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    override fun onResume() {
        super.onResume()
        if (isShowingCrashScreen) return
        try {
            enableFullScreenImmersion()
            if (::stabilizerManager.isInitialized) {
                stabilizerManager.applyCurrentMode()
            }
        } catch (_: Throwable) {}
    }

    override fun onPause() {
        super.onPause()
        if (isShowingCrashScreen) return
        try {
            if (::stabilizerManager.isInitialized) {
                stabilizerManager.stopGyroTracking()
            }
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            analysisExecutor.shutdownNow()
        } catch (_: Throwable) {}
    }
}
