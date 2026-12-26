package com.baron.shadowsnap

import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.util.Log
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExtendableBuilder
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Executors


// Управляет жизненным циклом камеры, потоками превью/съёмки/анализа и фокусировкой
class CameraManager(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView,
    private val settings: CameraSettings) {

    private var cameraProvider: ProcessCameraProvider? = null // Провайдер CameraX для привязки потоков к жизненному циклу Activity
    private var preview: Preview? = null // Поток живого предпросмотра для прицеливания перед стартом охраны
    private var imageCapture: ImageCapture? = null // Поток захвата фотографий высокого разрешения
    var isCameraStarted: Boolean = false // Флаг успешного запуска камеры
        private set;
    private var camera: Camera? = null // Активный экземпляр камеры для управления зумом и чтения характеристик объектива
    private var lastRotation: Int = Surface.ROTATION_0

    private val photoSaver = PhotoSaver(context) // Модуль сохранения снимков в галерею и контроля лимита места
    private val cameraExecutor = Executors.newSingleThreadExecutor() // Отдельный фоновый поток для сохранения фото и анализа кадров без тормозов UI
    private var burstJob: Job? = null // Корутина текущей серии снимков (для защиты от наслоения серий)
    private var imageAnalysis: ImageAnalysis? = null // Поток анализа кадров для детектора движения
    private var motionDetector: MotionDetector? = null // Экземпляр алгоритма обнаружения движения
    private var onMotionDetectedCallback: (() -> Unit)? = null // Колбэк, который срабатывает при фиксации движения в кадре
    private var onCameraReadyCallback: (() -> Unit)? = null // Колбэк готовности параметров камеры (зум и т.д.)

    // Подписывает внешний обработчик (MainActivity) на события движения
    fun setOnMotionDetectedListener(listener: (() -> Unit)?) {
        onMotionDetectedCallback = listener
    }
    // Подписывает внешний обработчик (MainActivity) на готовность параметров камеры
    fun setOnCameraReadyListener(listener: (() -> Unit)?) {
        onCameraReadyCallback = listener
    }

    // Инициализирует CameraX, запускает потоки и включает датчик поворота устройства
    fun startCamera() {
        if (isCameraStarted) return
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            cameraProvider = cameraProviderFuture.get()
            bindCameraUseCases()
            if (orientationEventListener.canDetectOrientation()) {
                orientationEventListener.enable()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    // Переключает конфигурацию потоков камеры между режимом настройки и режимом охраны
    fun bindCameraUseCases(isGuardMode: Boolean = false) {
        val provider = cameraProvider ?: return

        val imageCaptureBuilder = ImageCapture.Builder()
            .setResolutionSelector(buildResolutionSelector())
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        applyFixedFocus(imageCaptureBuilder)
        imageCapture = imageCaptureBuilder.build()
        imageCapture?.targetRotation = lastRotation

        provider.unbindAll()

        val cameraSelector = if (settings.isFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else CameraSelector.DEFAULT_BACK_CAMERA

        try {
            camera = if (isGuardMode) {
                // В режиме охраны отключаем живое превью для скрытности и экономии заряда
                preview = null
                if (settings.workMode == WorkMode.MOTION) {
                    // Запрашиваем компактный поток 640x480 для быстрого анализа движения
                    val analysisResolution = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()

                    val detector = motionDetector ?: MotionDetector(settings) {
                        onMotionDetectedCallback?.invoke()
                    }.also { motionDetector = it }
                    detector.reset()

                    imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisResolution)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { it.setAnalyzer(cameraExecutor, detector) }

                    provider.bindToLifecycle(lifecycleOwner, cameraSelector, imageCapture, imageAnalysis)
                } else {
                    // В режиме таймера детектор движения не нужен — оставляем только фотосъёмку
                    imageAnalysis = null
                    provider.bindToLifecycle(lifecycleOwner, cameraSelector, imageCapture)
                }
            } else {
                // В режиме настройки привязываем оба потока: Preview + ImageCapture
                imageAnalysis = null
                val previewBuilder = Preview.Builder()
                applyFixedFocus(previewBuilder)
                preview = previewBuilder.build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                provider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageCapture)
            }
            isCameraStarted = true
            var isInitialZoomApplied = false
            // Ждём первого получения характеристик объектива и применяем сохранённый зум ОДИН раз
            camera?.cameraInfo?.zoomState?.observe(lifecycleOwner) { zoomState ->
                if (zoomState != null && !isInitialZoomApplied) {
                    isInitialZoomApplied = true
                    applySavedZoom()
                    onCameraReadyCallback?.invoke()
                }
            }
        } catch (e: Exception) {
            isCameraStarted = false
            camera = null
            Log.e("ShadowSnap", "Ошибка bindCameraUseCases: ${e.message}", e)
        }

    }

    // Проверяет, поддерживает ли текущий объектив 2-кратный зум
    fun isZoom2xSupported(): Boolean {
        val maxZoom = camera?.cameraInfo?.zoomState?.value?.maxZoomRatio ?: 1.0f
        return maxZoom >= 2.0f
    }

    // Применяет коэффициент зума из настроек (при отсутствии поддержки 2x сбрасывает на 1x)
    fun applySavedZoom() {
        val targetRatio = if (settings.isZoom2x && isZoom2xSupported()) {
            2.0f
        } else {
            if (settings.isZoom2x) settings.isZoom2x = false
            1.0f
        }
        camera?.cameraControl?.setZoomRatio(targetRatio)
    }

    // Настраивает ручной гиперфокальный фокус и подавление мерцания ламп 50 Гц через Camera2 API
//    @androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
    @OptIn(ExperimentalCamera2Interop::class)
    private fun <T> applyFixedFocus(builder: ExtendableBuilder<T>) {
        val extender = Camera2Interop.Extender(builder)

        // Отключаем непрерывный автофокус, чтобы объектив не «рыскал» в темноте
        extender.setCaptureRequestOption(
            CaptureRequest.CONTROL_AF_MODE,
            CaptureRequest.CONTROL_AF_MODE_OFF
        )
        // Ставим дистанцию фокуса на гиперфокальное расстояние (~1.5–2 метра)
        extender.setCaptureRequestOption(
            CaptureRequest.LENS_FOCUS_DISTANCE,
            0.6f
        )
        // Подавляем мерцание искусственного освещения с частотой 50 Гц
        extender.setCaptureRequestOption(
            CaptureRequest.CONTROL_AE_ANTIBANDING_MODE,
            CaptureRequest.CONTROL_AE_ANTIBANDING_MODE_50HZ
        )
    }

    // Формирует стратегию выбора разрешения и соотношения сторон (4:3 или 16:9) из настроек
    private fun buildResolutionSelector(): ResolutionSelector {
        // Переводим выбранное соотношение сторон в константу CameraX
        val aspectRatio = when (settings.aspectRatioMode) {
            AspectRatioMode.RATIO_4_3 -> AspectRatio.RATIO_4_3
            AspectRatioMode.RATIO_16_9 -> AspectRatio.RATIO_16_9
        }
        // Правило подбора соотношения сторон с автоматическим откатом при отсутствии точного
        val aspectRatioStrategy = AspectRatioStrategy(
            aspectRatio,
            AspectRatioStrategy.FALLBACK_RULE_AUTO
        )

        // Правило выбора целевого разрешения в мегапикселях (2 / 5 / 8 МП / ... или максимум)
        val resolutionStrategy = when (settings.photoResolution) {
            PhotoResolution.MP_MAX -> ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
            PhotoResolution.MP_2 -> ResolutionStrategy(
                Size(1600, 1200),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
            PhotoResolution.MP_5 -> ResolutionStrategy(
                Size(2560, 1920),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
            PhotoResolution.MP_8 -> ResolutionStrategy(
                Size(3264, 2448),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
        }
        return ResolutionSelector.Builder()
            .setAspectRatioStrategy(aspectRatioStrategy)
            .setResolutionStrategy(resolutionStrategy)
            .build()
    }

    // Делает один снимок и передаёт его в PhotoSaver для обработки и сохранения в галерею
    fun takePhoto(onResult: (Boolean) -> Unit = {}) {
        val capture = imageCapture ?: run {
            onResult(false)
            return
        }

        capture.takePicture(
            cameraExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    photoSaver.save(
                        image = image,
                        isFrontCamera = settings.isFrontCamera,
                        onSaved = onResult
                    )
                }
                override fun onError(exception: ImageCaptureException) {
                    onResult(false)
                    Log.e("ShadowSnap", "Ошибка takePicture: ${exception.message}", exception)
                }
            }
        )
    }

    // Запускает серийную съёмку согласно заданному количеству кадров и интервалу в настройках
    fun takeBurst(onPhotoSaved: () -> Unit = {}) {
        // Если серия уже выполняется — не запускаем новую поверх неё
        if (burstJob?.isActive == true) return

        burstJob = lifecycleOwner.lifecycleScope.launch {
            val count = settings.burstCount
            val intervalMs = settings.burstInterval

            repeat(count) { index ->
                takePhoto { success ->
                    if (success) onPhotoSaved()
                }
                // Делаем паузу только между кадрами, после последнего кадра ждать не нужно
                if (index < count - 1 && intervalMs > 0) {
                    delay(intervalMs)
                }
            }
        }
    }

    // Пересчитывает доступный лимит памяти перед входом в режим охраны
    fun updateStorageLimit() {
        photoSaver.recalculateStorageLimit()
    }

    // Слушатель физического наклона смартфона для корректной ориентации итоговых фото
//    private val orientationEventListener = object : OrientationEventListener(context) {
//        override fun onOrientationChanged(orientation: Int) {
//            if (orientation == ORIENTATION_UNKNOWN) return
//
//            val rotation = when (orientation) {
//                in 45..134 -> Surface.ROTATION_270
//                in 135..224 -> Surface.ROTATION_180
//                in 225..314 -> Surface.ROTATION_90
//                else -> Surface.ROTATION_0
//            }
//
//            imageCapture?.targetRotation = rotation
//        }
//    }

    // Слушатель физического наклона смартфона с защитой от дребезга на границах углов
    private val orientationEventListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return

            // Меняем ориентацию только при уверенном повороте, оставляя запас от дребезга
            val newRotation = when (lastRotation) {
                Surface.ROTATION_0 -> when {
                    orientation in 60..120 -> Surface.ROTATION_270
                    orientation in 150..210 -> Surface.ROTATION_180
                    orientation in 240..300 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                Surface.ROTATION_90 -> when {
                    orientation in 330..360 || orientation in 0..30 -> Surface.ROTATION_0
                    orientation in 150..210 -> Surface.ROTATION_180
                    orientation in 60..120 -> Surface.ROTATION_270
                    else -> Surface.ROTATION_90
                }
                Surface.ROTATION_180 -> when {
                    orientation in 330..360 || orientation in 0..30 -> Surface.ROTATION_0
                    orientation in 240..300 -> Surface.ROTATION_90
                    orientation in 60..120 -> Surface.ROTATION_270
                    else -> Surface.ROTATION_180
                }
                Surface.ROTATION_270 -> when {
                    orientation in 330..360 || orientation in 0..30 -> Surface.ROTATION_0
                    orientation in 150..210 -> Surface.ROTATION_180
                    orientation in 240..300 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_270
                }
                else -> Surface.ROTATION_0
            }

            if (newRotation != lastRotation) {
                lastRotation = newRotation
                imageCapture?.targetRotation = newRotation
            }
        }
    }


    // Полностью останавливает камеру, фоновый поток и отменяет активную серию снимков
    fun stopCamera() {
        cameraProvider?.unbindAll()
        isCameraStarted = false
        cameraExecutor.shutdown()
        burstJob?.cancel()
    }

}