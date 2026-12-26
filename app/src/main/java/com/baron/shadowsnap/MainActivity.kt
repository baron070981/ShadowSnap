package com.baron.shadowsnap

import android.annotation.SuppressLint
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.view.PreviewView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.baron.shadowsnap.databinding.ActivityMainBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding // Привязка к элементам разметки

    private lateinit var settings: CameraSettings  // Хранилище пользовательских настроек фотоловушки
    private lateinit var permissionManager: CameraPermissionManager // Менеджер запроса системного разрешения на доступ к камере
    private lateinit var cameraManager: CameraManager // Контроллер камеры, серийной съёмки и детектора движения
    private lateinit var deviceGuardMonitor: DeviceGuardMonitor // Контроллер защиты от перегрева и критического разряда батареи
    private var isGuardActive = false // Флаг активности режима охраны (чёрного экрана)
    private var shotCount = 0 // Счётчик успешно сохранённых снимков
    private var guardJob: Job? = null // Корутина обратного отсчёта задержки старта и цикла съёмки по таймеру
    private var exitHoldJob: Job? = null // Корутина отслеживания 3-секундного удержания пальца для выхода из охраны

    // Элементы интерфейса экрана настроек
    private lateinit var viewFinder: PreviewView
    private lateinit var btnSizePhoto: Button
    private lateinit var btnAspectRatio: Button
    private lateinit var btnCameraFlip: ImageButton
    private lateinit var btnActionOrTimer: SettingButton
    private lateinit var btnSensitivityOrTime: SettingButton
    private lateinit var btnBurstCount: SettingButton
    private lateinit var btnBurstInterval: SettingButton
    private lateinit var btnStartDelay: SettingButton
    private lateinit var btnStart: SettingButton
    private lateinit var btnZoom: Button

    // Элементы чёрного перекрывающего экрана в режиме охраны
    private lateinit var blackoutOverlay: ConstraintLayout
    private lateinit var tvCountDown: TextView
    private lateinit var tvShotCounter: TextView
    private lateinit var tvExitHint: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Запрещаем смартфону выключать экран и уходить в сон во время работы приложения
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        permissionManager = CameraPermissionManager(this)
        initUiElements()
        settings = CameraSettings(this)
        cameraManager = CameraManager(this, this, viewFinder, settings)
//        btnZoom.postDelayed({ updateUI() }, 300)
        // Настраиваем аварийное отключение охраны при разряде <= 15% или перегреве >= 47 °C
        deviceGuardMonitor = DeviceGuardMonitor(this) { reason ->
            stopGuardMode()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            android.widget.Toast.makeText(this, "Охрана остановлена: $reason", android.widget.Toast.LENGTH_LONG).show()
        }

        setupClickListeners()
        updateUI()
        setupBackPressHandler()
        setupExitHoldListener()
        setupHelpOverlay()
        permissionManager.checkAndRequest { cameraManager.startCamera() }
    }

    // Связывает локальные переменные с View из binding
    private fun initUiElements() {
        viewFinder = binding.viewFinder
        btnSizePhoto = binding.btnSizePhoto
        btnAspectRatio = binding.btnAspectRatio
        btnCameraFlip = binding.btnCameraFlip
        btnActionOrTimer = binding.btnActionOrTimer
        btnSensitivityOrTime = binding.btnSensitivityOrTime
        btnBurstCount = binding.btnBurstCount
        btnBurstInterval = binding.btnBurstInterval
        btnStartDelay = binding.btnStartDelay
        btnStart = binding.btnStart
        blackoutOverlay = binding.blackoutOverlay
        tvCountDown = binding.tvCountdown
        tvShotCounter = binding.tvShotCounter
        tvExitHint = binding.tvExitHint
        btnZoom = binding.btnZoom
    }

    // Назначает обработчики нажатий на все кнопки настроек и кнопку старта охраны
    fun setupClickListeners() {
        btnSizePhoto.setOnClickListener { it ->
            settings.nextPhotoResolution()
            updateUI()
        }
        btnAspectRatio.setOnClickListener {
            settings.nextAspectRatio()
            updateUI()
        }
        btnCameraFlip.setOnClickListener {
            settings.toggleCamera()
            updateUI()
            cameraManager.bindCameraUseCases()
        }
        btnActionOrTimer.setOnClickListener {
            settings.nextWorkMode()
            updateUI()
        }
        btnSensitivityOrTime.setOnClickListener {
            when (settings.workMode) {
                WorkMode.MOTION -> settings.nextSensitivity()
                WorkMode.TIMER -> settings.nextTimerValue()
            }
            updateUI()
        }
        btnBurstCount.setOnClickListener {
            settings.nextBurstCount()
            updateUI()
        }
        btnBurstInterval.setOnClickListener {
            settings.nextBurstInterval()
            updateUI()
        }
        btnStartDelay.setOnClickListener {
            settings.nextStartDelay()
            updateUI()
        }
        btnStart.setOnClickListener {
            startGuardMode()
        }
        cameraManager.setOnCameraReadyListener {
            updateUI()
        }
        btnZoom.setOnClickListener {
            settings.toggleZoom()
            cameraManager.applySavedZoom()
            updateUI()
        }

    }

    // Обновляет тексты, иконки и доступность кнопок в соответствии с текущими настройками
    fun updateUI() {
        btnSizePhoto.setText(settings.photoResolution.resolutionText)
        btnAspectRatio.setText(settings.aspectRatioMode.ratioText)
        btnActionOrTimer.setValueText(settings.workMode.label)
        when (settings.workMode) {
            WorkMode.MOTION -> {
                btnActionOrTimer.setIcon(R.drawable.mode_motion_detect)
                btnSensitivityOrTime.setIcon(R.drawable.sensitivity)
                btnSensitivityOrTime.setValueText(settings.sensitivity.label)
            }
            WorkMode.TIMER -> {
                btnActionOrTimer.setIcon(R.drawable.mode_timer)
                btnSensitivityOrTime.setIcon(R.drawable.timer_between_shots)
                btnSensitivityOrTime.setValueText(settings.getFormattedTimerValue())
            }
        }
        btnBurstCount.setValueText(settings.getFormattedBurstCount())
        btnBurstInterval.setValueText(settings.getFormattedBurstInterval())
        btnStartDelay.setValueText(settings.getFormattedStartDelay())
        btnBurstInterval.isEnabled = settings.isBurstIntervalEnabled

        val isSupported = cameraManager.isZoom2xSupported()
        btnZoom.isEnabled = isSupported
        btnZoom.alpha = if (isSupported) 1.0f else 0.4f
        btnZoom.text = if (settings.isZoom2x) "2x" else "1x"

    }

    // Переводит приложение в режим охраны: пересчитывает память, запускает отсчёт и гасит экран
    private fun startGuardMode() {
        if (isGuardActive) return
        // Гарантируем удержание экрана включённым и запускаем контроль батареи/температуры
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.helpOverlay.root.visibility = View.GONE
        deviceGuardMonitor.start()
        cameraManager.updateStorageLimit()
        isGuardActive = true
        shotCount = 0

        // Включаем полноэкранный режим и показываем чёрный перекрывающий слой
        setImmersiveMode(true)
        binding.blackoutOverlay.visibility = View.VISIBLE
        binding.tvShotCounter.text = "Снимков: 0"
        binding.tvCountdown.visibility = View.VISIBLE

        // Запускаем корутину обратного отсчёта задержки старта
        guardJob = lifecycleScope.launch {
            val delaySeconds = settings.startDelay
            for (sec in delaySeconds downTo 1) {
                binding.tvCountdown.text = sec.toString()
                delay(1000L)
            }
            // Обратный отсчёт завершён: гасим подсветку до минимума и скрываем цифры
            binding.tvCountdown.visibility = View.GONE
            setScreenBrightness(0.01f)

            // Отключаем живое превью для экономии батареи и скрытности
            cameraManager.bindCameraUseCases(isGuardMode = true)

            // Запускаем рабочий цикл (по таймеру или по движению)
            startWorkLoop()
        }
    }

    // Запускает съёмку в соответствии с выбранным режимом работы (TIMER или MOTION)
    private suspend fun startWorkLoop() {
        when (settings.workMode) {
            WorkMode.TIMER -> {
                // Циклически делаем серии снимков через заданный интервал времени
                val intervalMs = settings.timerValue * 1000L
                Log.d("ShadowSnap", "Старт startWorkLoop, режим: ${settings.workMode}")
                while (isGuardActive) {
                    cameraManager.takeBurst {
                        runOnUiThread {
                            shotCount++
                            binding.tvShotCounter.text = "Снимков: $shotCount"
                        }
                    }
                    delay(intervalMs)
                }
            }
            WorkMode.MOTION -> {
                // Реагируем на события от MotionDetector с защитной паузой 1.5 сек между сериями
                var lastMotionTriggerTime = 0L
                val motionCooldownMs = 1500L

                cameraManager.setOnMotionDetectedListener {
                    if (!isGuardActive) return@setOnMotionDetectedListener

                    val now = System.currentTimeMillis()
                    if (now - lastMotionTriggerTime < motionCooldownMs) {
                        return@setOnMotionDetectedListener
                    }
                    lastMotionTriggerTime = now

                    cameraManager.takeBurst {
                        runOnUiThread {
                            shotCount++
                            binding.tvShotCounter.text = "Снимков: $shotCount"
                        }
                    }
                }
            }

        }
    }

    // Выводит приложение из режима охраны и возвращает стандартный интерфейс настройки
    private fun stopGuardMode() {
        if (!isGuardActive) return
        isGuardActive = false

        // Отменяем корутину таймера, отключаем слушатель движения и контроль батареи

        guardJob?.cancel()
        guardJob = null
        cameraManager.setOnMotionDetectedListener(null)
        deviceGuardMonitor.stop()
        // Возвращаем системную яркость, панели навигации и скрываем чёрный слой
        setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
        setImmersiveMode(false)
        binding.blackoutOverlay.visibility = View.GONE

        // Возвращаем живое превью камеры для прицеливания
        cameraManager.bindCameraUseCases(isGuardMode = false)
    }

    // Блокирует случайный выход из режима охраны и закрывает окно справки по кнопке «Назад»
    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 1. Если открыт экран справки — просто закрываем его
                if (binding.helpOverlay.root.visibility == View.VISIBLE) {
                    binding.helpOverlay.root.visibility = View.GONE
                    return
                }
                // 2. В обычном режиме разрешаем системный выход из приложения
                if (!isGuardActive) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
                // Если isGuardActive == true — просто игнорируем нажатие «Назад»
            }
        })
    }

    // Настраивает выход из режима охраны только по непрерывному 3-секундному удержанию пальца
    @SuppressLint("ClickableViewAccessibility")
    private fun setupExitHoldListener() {
        binding.blackoutOverlay.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    exitHoldJob?.cancel()
                    exitHoldJob = lifecycleScope.launch {
                        delay(3000L)
                        stopGuardMode()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    exitHoldJob?.cancel()
                    true
                }
                else -> true
            }
        }
    }

    // Программно задаёт яркость экрана только для окна приложения (или возвращает системную)
    private fun setScreenBrightness(brightness: Float) {
        val layoutParams = window.attributes
        layoutParams.screenBrightness = brightness
        window.attributes = layoutParams
    }

    // Скрывает или возвращает системные статус-бар и панель навигации (Immersive Mode)
    private fun setImmersiveMode(enabled: Boolean) {
        val controller = WindowInsetsControllerCompat(window, binding.root)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun setupHelpOverlay() {
        // Настраиваем вертикальный список карточек с помощью LinearLayoutManager
        binding.helpOverlay.rvHelpItems.apply {
            layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this@MainActivity)
            adapter = HelpAdapter(HelpContent.getItems())
        }

        // Открываем окно справки по нажатию на кнопку со знаком вопроса
        binding.btnHelp.setOnClickListener {
            binding.helpOverlay.root.visibility = View.VISIBLE
            // Прокручиваем список в самое начало при каждом открытии
            binding.helpOverlay.rvHelpItems.scrollToPosition(0)
        }

        // Закрываем окно справки по нажатию на крестик
        binding.helpOverlay.btnCloseHelp.setOnClickListener {
            binding.helpOverlay.root.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        if (permissionManager.hasPermission() && !cameraManager.isCameraStarted) {
            cameraManager.startCamera()
        }
//        btnZoom.postDelayed({ updateUI() }, 300)
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraManager.stopCamera()
    }


}









