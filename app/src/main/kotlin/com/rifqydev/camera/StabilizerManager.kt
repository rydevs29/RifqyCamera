package com.rifqydev.camera

import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

class StabilizerManager(
    context: Context,
    private val cameraContainer: View,
    private val horizonLineView: View,
    private val onRequestZoomCrop: (Float) -> Unit
) : SensorEventListener {

    enum class Mode(val label: String, val badgeText: String) {
        OFF("STAB: OFF", "STABILIZER OFF"),
        STANDARD("STAB: STD", "STANDARD EIS ACTIVE"),
        EXTREME("STAB: EXTREME", "SUPER STEADY EXTREME"),
        HORIZON_LOCK("STAB: HORIZON", "360 HORIZON LOCK ACTIVE")
    }

    var currentMode: Mode = Mode.OFF
        private set

    var isVideoModeActive: Boolean = false
        private set

    var isFrontCamera: Boolean = false

    // Fitur Rekam Video Landscape Saat HP Dipegang Tegak Portrait Fixed
    var isFixedLandscapeInPortrait: Boolean = false
        private set

    // Pengali tambahan untuk Super Zoom 100x (hingga 25x digital agar sensor video 4x-5x tetap tembus 100x)
    var digitalZoomMultiplier: Float = 1.0f
        private set

    // Callback untuk mengirim info derajat kemiringan real-time & rotasi target rekaman
    var onTiltAngleListener: ((Float, Int) -> Unit)? = null

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    // Pilih SATU sensor terbaik agar tidak terjadi tabrakan event antar sensor
    private val activeSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private val rotationMatrix = FloatArray(9)
    private var smoothedRollDeg = 0f
    private var smoothedGx = 0f
    private var smoothedGy = 0f
    private var isFirstReading = true
    private var isSensorRegistered = false

    // Penahan sementara saat kamera sedang bolak-balik (Flip) agar tidak nge-frame / lag
    private var flipCooldownUntilMs = 0L

    /**
     * Dipanggil tepat saat tombol Flip Camera ditekan agar transisi kamera depan/belakang 100% mulus tanpa nge-frame
     */
    fun notifyCameraFlipStart() {
        flipCooldownUntilMs = System.currentTimeMillis() + 340L
        applyTransformToTargetViews(rotationDeg = 0f, scale = digitalZoomMultiplier, tx = 0f, ty = 0f)
    }

    /**
     * Mengaktifkan / Mematikan Fitur Rekam Video Landscape di Posisi Portrait Fixed
     */
    fun setFixedLandscapeMode(enabled: Boolean) {
        isFixedLandscapeInPortrait = enabled
        updateContainerScaleAndRotation()
    }

    /**
     * Mengatur pengali Super Zoom (1.0f s/d 25.0f) untuk mencapai 100x Zoom di Foto & Video
     */
    fun setExtraDigitalZoomMultiplier(multiplier: Float) {
        if (!multiplier.isFinite()) return
        digitalZoomMultiplier = multiplier.coerceIn(1.0f, 25.0f)
        updateContainerScaleAndRotation()
    }

    /**
     * Mengatur apakah kamera sedang di Mode Video atau Mode Foto
     */
    fun setVideoMode(isVideo: Boolean) {
        isVideoModeActive = isVideo

        startGyroTracking()
        if (!isVideo) {
            horizonLineView.visibility = View.GONE
            updateContainerScaleAndRotation()
        } else {
            applyCurrentMode()
        }
    }

    /**
     * Berpindah ke mode stabilizer berikutnya:
     * OFF -> STANDARD -> EXTREME -> HORIZON_LOCK -> OFF
     */
    fun cycleNextMode(): Mode {
        currentMode = when (currentMode) {
            Mode.OFF -> Mode.STANDARD
            Mode.STANDARD -> Mode.EXTREME
            Mode.EXTREME -> Mode.HORIZON_LOCK
            Mode.HORIZON_LOCK -> Mode.OFF
        }
        applyCurrentMode()
        return currentMode
    }

    /**
     * Menerapkan pengaturan Scale, Pivot, dan Sensor sesuai mode aktif
     */
    fun applyCurrentMode() {
        startGyroTracking()

        if (!isVideoModeActive) {
            horizonLineView.visibility = View.GONE
            cameraContainer.setLayerType(View.LAYER_TYPE_NONE, null)
            updateContainerScaleAndRotation()
            return
        }

        when (currentMode) {
            Mode.OFF -> {
                horizonLineView.visibility = View.GONE
                cameraContainer.setLayerType(View.LAYER_TYPE_NONE, null)
                updateContainerScaleAndRotation()
                onRequestZoomCrop(1.0f)
            }
            Mode.STANDARD -> {
                horizonLineView.visibility = View.GONE
                cameraContainer.setLayerType(View.LAYER_TYPE_NONE, null)
                updateContainerScaleAndRotation()
                onRequestZoomCrop(1.0f)
            }
            Mode.EXTREME -> {
                horizonLineView.visibility = View.GONE
                cameraContainer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                updateContainerScaleAndRotation()
                onRequestZoomCrop(1.0f)
            }
            Mode.HORIZON_LOCK -> {
                horizonLineView.visibility = View.VISIBLE
                cameraContainer.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                updateContainerScaleAndRotation()
                onRequestZoomCrop(0.6f)
            }
        }
    }

    private fun getBaseModeScale(): Float {
        if (!isVideoModeActive) return 1.0f
        return when (currentMode) {
            Mode.OFF, Mode.STANDARD -> 1.0f
            Mode.EXTREME -> 1.16f
            Mode.HORIZON_LOCK -> {
                val w = cameraContainer.width.takeIf { it > 0 } ?: 1080
                val h = cameraContainer.height.takeIf { it > 0 } ?: 1920
                val diag = hypot(w.toDouble(), h.toDouble()).toFloat()
                (diag / min(w, h).toFloat()).coerceIn(1.75f, 2.25f)
            }
        }
    }

    private fun updateContainerScaleAndRotation() {
        val totalScale = (getBaseModeScale() * digitalZoomMultiplier).coerceIn(1.0f, 30.0f)
        if (!isVideoModeActive || currentMode == Mode.OFF || currentMode == Mode.STANDARD) {
            applyTransformToTargetViews(rotationDeg = 0f, scale = totalScale, tx = 0f, ty = 0f)
        } else {
            applyTransformToTargetViews(
                rotationDeg = cameraContainer.rotation,
                scale = totalScale,
                tx = cameraContainer.translationX,
                ty = cameraContainer.translationY
            )
        }
    }

    /**
     * Menerapkan rotasi dan skala ke cameraContainer dengan titik poros tengah yang presisi
     */
    private fun applyTransformToTargetViews(rotationDeg: Float, scale: Float, tx: Float, ty: Float) {
        if (!rotationDeg.isFinite() || !scale.isFinite() || !tx.isFinite() || !ty.isFinite()) return

        if (cameraContainer.width > 0 && cameraContainer.height > 0) {
            cameraContainer.pivotX = cameraContainer.width / 2f
            cameraContainer.pivotY = cameraContainer.height / 2f
        }
        cameraContainer.rotation = rotationDeg
        cameraContainer.scaleX = scale
        cameraContainer.scaleY = scale
        cameraContainer.translationX = tx
        cameraContainer.translationY = ty

        if (cameraContainer is ViewGroup && cameraContainer.childCount > 0) {
            val child = cameraContainer.getChildAt(0)
            if (child != null && child.width > 0 && child.height > 0) {
                child.pivotX = child.width / 2f
                child.pivotY = child.height / 2f
            }
        }
    }

    fun isHardwareStabilizationEnabled(): Boolean {
        return isVideoModeActive && currentMode != Mode.OFF
    }

    fun startGyroTracking() {
        if (isSensorRegistered) return
        try {
            activeSensor?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
                isSensorRegistered = true
            }
        } catch (_: Exception) {}
    }

    fun stopGyroTracking() {
        if (!isSensorRegistered) return
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {}
        isSensorRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null) return
        if (System.currentTimeMillis() < flipCooldownUntilMs) return

        try {
            val rawGx: Float
            val rawGy: Float

            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> {
                    // Proteksi anti-crash: beberapa perangkat Android mengirim 5 elemen di rotation vector
                    val safeVector = if (event.values.size > 4) {
                        event.values.copyOf(4)
                    } else {
                        event.values
                    }
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, safeVector)
                    rawGx = rotationMatrix[6] * 9.81f
                    rawGy = rotationMatrix[7] * 9.81f
                }
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                    if (event.values.size < 2) return
                    rawGx = event.values[0]
                    rawGy = event.values[1]
                }
                else -> return
            }

            if (abs(rawGx) < 0.35f && abs(rawGy) < 0.35f) return

            if (isFirstReading) {
                smoothedGx = rawGx
                smoothedGy = rawGy
                smoothedRollDeg = Math.toDegrees(atan2(-rawGx.toDouble(), rawGy.toDouble())).toFloat()
                isFirstReading = false
            } else {
                val alpha = if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) 0.45f else 0.24f
                smoothedGx += alpha * (rawGx - smoothedGx)
                smoothedGy += alpha * (rawGy - smoothedGy)
            }

            val phoneClockwiseTiltDeg = Math.toDegrees(atan2(-smoothedGx.toDouble(), smoothedGy.toDouble())).toFloat()

            var delta = phoneClockwiseTiltDeg - smoothedRollDeg
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f

            if (abs(delta) > 0.08f) {
                smoothedRollDeg += 0.42f * delta
            }

            val surfaceRotation = if (isVideoModeActive && isFixedLandscapeInPortrait) {
                Surface.ROTATION_0
            } else {
                when {
                    smoothedRollDeg >= -45f && smoothedRollDeg <= 45f -> Surface.ROTATION_0
                    smoothedRollDeg > 45f && smoothedRollDeg < 135f -> Surface.ROTATION_270
                    smoothedRollDeg < -45f && smoothedRollDeg > -135f -> Surface.ROTATION_90
                    else -> Surface.ROTATION_180
                }
            }

            onTiltAngleListener?.invoke(abs(smoothedRollDeg), surfaceRotation)

            val totalScale = (getBaseModeScale() * digitalZoomMultiplier).coerceIn(1.0f, 30.0f)

            if (!isVideoModeActive) {
                applyTransformToTargetViews(rotationDeg = 0f, scale = totalScale, tx = 0f, ty = 0f)
                return
            }

            if (currentMode == Mode.HORIZON_LOCK) {
                val counterRotation = if (isFrontCamera) smoothedRollDeg else -smoothedRollDeg

                applyTransformToTargetViews(
                    rotationDeg = counterRotation,
                    scale = totalScale,
                    tx = 0f,
                    ty = 0f
                )

                horizonLineView.rotation = counterRotation

                if (abs(smoothedRollDeg) < 2.0f) {
                    horizonLineView.setBackgroundColor(Color.parseColor("#00E676"))
                } else {
                    horizonLineView.setBackgroundColor(Color.parseColor("#FFD600"))
                }
            } else if (currentMode == Mode.EXTREME ||
                (isFixedLandscapeInPortrait && currentMode == Mode.STANDARD)
            ) {
                val shakeX = ((rawGx - smoothedGx) * 14f).coerceIn(-36f, 36f)
                val shakeY = ((rawGy - smoothedGy) * 14f).coerceIn(-36f, 36f)
                applyTransformToTargetViews(
                    rotationDeg = 0f,
                    scale = totalScale,
                    tx = shakeX,
                    ty = shakeY
                )
            } else {
                applyTransformToTargetViews(rotationDeg = 0f, scale = totalScale, tx = 0f, ty = 0f)
            }
        } catch (_: Exception) {}
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        // Tidak diperlukan perubahan khusus
    }
}
