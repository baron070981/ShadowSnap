package com.baron.shadowsnap

import android.content.Context

// режим охраны/съемки
enum class WorkMode(val label: String) {
    MOTION("движение"),
    TIMER("таймер")
}

// чувствительность на движения
enum class Sensitivity(val label: String, val threshold: Int) {
    LOW("низкая", 42),
    MEDIUM("средняя", 28),
    HIGH("высокая", 12)
}

// соотношение сторон
enum class AspectRatioMode(val ratioText: String){
    RATIO_4_3("4:3"),
    RATIO_16_9("16:9")
}

// "вес" изображения
enum class PhotoResolution(val resolutionText: String) {
    MP_2("2МП"),
    MP_5("5МП"),
    MP_8("8МП"),
    MP_MAX("МАКС"),
}

private const val KEY_BURST_COUNT       = "burst_count"
private const val KEY_BURST_INTERVAL    = "burst_interval"
private const val KEY_START_DELAY       = "start_delay"
private const val KEY_TIMER_VALUE       = "timer_value"
private const val KEY_IS_FRONT_CAMERA   = "is_front_camera"
private const val KEY_WORK_MODE         = "work_mode"
private const val KEY_SENSITIVITY       = "sensitivity"
private const val KEY_ASPECT_RATIO      = "aspect_ratio"
private const val KEY_PHOTO_RESOLUTION  = "photo_resolution"
private const val KEY_SHADOW_SNAP_PREFS = "shadow_snap_prefs"
private const val KEY_IS_ZOOM_2X = "is_zoom_2x"

class CameraSettings(context: Context) {

    val burstCountOptions = listOf(1, 3, 5, 7, 10) // кол-во кадров подряд
    val burstIntervalOptions = listOf(300L, 400L, 500L, 700L, 1000L, 3000L) // интервал между кадрами в серии кадров
    val startDelayOptions = listOf(0, 3, 5, 10, 15, 30, 60) // отсрочка старта охраны
    val timerOptions = listOf(1, 5, 10, 15, 30, 60, 180, 300) // интервал между серией кадров или кадрами в режиме "таймер"
    private val prefs = context.getSharedPreferences(KEY_SHADOW_SNAP_PREFS, Context.MODE_PRIVATE) // сохранитель настроек

    // получение кол-ва кадров из настроек
    var burstCount: Int = prefs.getInt(KEY_BURST_COUNT, 1)
        set(value){
            field = value
            prefs.edit().putInt(KEY_BURST_COUNT, value).apply()
        }
    var burstInterval: Long = prefs.getLong(KEY_BURST_INTERVAL, 300L)
        set(value){
            field = value
            prefs.edit().putLong(KEY_BURST_INTERVAL, value).apply()
        }
    var startDelay: Int = prefs.getInt(KEY_START_DELAY, 0)
        set(value){
            field = value
            prefs.edit().putInt(KEY_START_DELAY, value).apply()
        }
    // получение интервала между снимками в режиме "таймер" из сохраненных настроек или установка по умолчанию
    var timerValue: Int = prefs.getInt(KEY_TIMER_VALUE, 1)
        set(value){
            field = value
            prefs.edit().putInt(KEY_TIMER_VALUE, value).apply()
        }
    // получение значения какой камерой снимать. из сохраненных настроек или по умолчанию
    var isFrontCamera: Boolean = prefs.getBoolean(KEY_IS_FRONT_CAMERA, false)
        set(value) {
            field = value
            prefs.edit().putBoolean(KEY_IS_FRONT_CAMERA, value).apply()
        }

    var workMode: WorkMode = getEnum(KEY_WORK_MODE, WorkMode.MOTION)
        set(value) {
            field = value
            prefs.edit().putString(KEY_WORK_MODE, value.name).apply()
        }
    var sensitivity: Sensitivity = getEnum(KEY_SENSITIVITY, Sensitivity.MEDIUM)
        set(value) {
            field = value
            prefs.edit().putString(KEY_SENSITIVITY, value.name).apply()
        }
    var aspectRatioMode: AspectRatioMode = getEnum(KEY_ASPECT_RATIO, AspectRatioMode.RATIO_4_3)
        set(value) {
            field = value
            prefs.edit().putString(KEY_ASPECT_RATIO, value.name).apply()
        }
    var photoResolution: PhotoResolution = getEnum(KEY_PHOTO_RESOLUTION, PhotoResolution.MP_8)
        set(value) {
            field = value
            prefs.edit().putString(KEY_PHOTO_RESOLUTION, value.name).apply()
        }
    var isZoom2x: Boolean = prefs.getBoolean(KEY_IS_ZOOM_2X, false)
        set(value) {
            field = value
            prefs.edit().putBoolean(KEY_IS_ZOOM_2X, value).apply()
        }

    // для вкл/выкл настройки интервала между кадрами в серии кадров
    // если выбран один кадр, то настройка отключается
    val isBurstIntervalEnabled: Boolean get() = burstCount > 1

    // для циклического выбора значений
    fun nextBurstCount() {
        burstCount = nextItem(burstCountOptions, burstCount)
    }

    fun nextBurstInterval() {
        burstInterval = nextItem(burstIntervalOptions, burstInterval)
    }

    fun nextStartDelay() {
        startDelay = nextItem(startDelayOptions, startDelay)
    }

    fun nextTimerValue() {
        timerValue = nextItem(timerOptions, timerValue)
    }

    fun toggleCamera() {
        isFrontCamera = !isFrontCamera
    }

    // Переключает зум между 1x и 2x и возвращает новое состояние
    fun toggleZoom() {
        isZoom2x = !isZoom2x
    }

    fun getZoomRatio(): Float = if (isZoom2x) 2.0f else 1.0f

    fun nextWorkMode() {
        workMode = nextItem(WorkMode.entries, workMode)
    }

    fun nextSensitivity() {
        sensitivity = nextItem(Sensitivity.entries, sensitivity)
    }

    fun nextAspectRatio() {
        aspectRatioMode = nextItem(AspectRatioMode.entries, aspectRatioMode)
    }

    fun nextPhotoResolution() {
        photoResolution = nextItem(PhotoResolution.entries, photoResolution)
    }

    fun getFormattedBurstCount(): String {
        return "$burstCount кдр"
    }

    fun getFormattedBurstInterval(): String {
        val seconds = burstInterval / 1000
        val remainder = burstInterval % 1000
        if (remainder == 0L) return "$seconds сек"
        val remainderStr = remainder.toString().trimEnd('0')
        return "$seconds.$remainderStr сек."
    }

    fun getFormattedStartDelay(): String {
        return "$startDelay сек"
    }

    fun getFormattedTimerValue(): String {
        if (timerValue < 60){ return "$timerValue сек" }
        else {
            val minute = timerValue / 60
            val seconds = timerValue % 60
            if (seconds != 0) return "${minute}м ${seconds}с"
            return "$minute мин"
        }
    }


    // получение значений из  Enum
    private inline fun <reified T : Enum<T>> getEnum(key: String, default: T): T {
        val savedName = prefs.getString(key, default.name) ?: default.name
        return enumValues<T>().find { it.name == savedName } ?: default
    }

    // получение в списке следующего значения за текущим или первого, если текущее последнее
    private fun <T> nextItem(list: List<T>, current: T): T {
        val nextIndex = (list.indexOf(current) + 1) % list.size
        return list[nextIndex]
    }



}











