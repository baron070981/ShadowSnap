package com.baron.shadowsnap

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.util.Log

// Следит за зарядом батареи и температурой устройства во время охраны
class DeviceGuardMonitor(
    private val context: Context,
    private val onEmergencyStop: (reason: String) -> Unit
) {

    private val minBatteryPercent = 15 // Порог критического разряда (%) при работе без зарядного устройства
    private val maxTemperatureCelsius = 47.0f // Максимально допустимая температура аккумулятора (°C)
    private var isMonitoring = false // Флаг активности подписки, чтобы избежать повторной регистрации/отписки

    // Системный приёмник изменений состояния батареи и температуры
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return

            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
            // Вычисляем точный процент заряда
            val batteryPct = if (level >= 0 && scale > 0) {
                (level * 100) / scale
            } else {
                100
            }
            // Переводим температуру из десятых долей градуса в °C
            val temperatureCelsius = tempTenths / 10.0f
            // Проверяем, подключён ли кабель или беспроводная зарядка
            val isCharging = plugged != 0

            // Останавливаем охрану при низком заряде, если телефон не на зарядке
            if (!isCharging && batteryPct <= minBatteryPercent) {
                Log.w("ShadowSnap", "Аварийная остановка: низкий заряд ($batteryPct%)")
                onEmergencyStop("Низкий заряд батареи ($batteryPct%)")
                return
            }

            // Останавливаем охрану при перегреве независимо от зарядки
            if (temperatureCelsius >= maxTemperatureCelsius) {
                Log.w("ShadowSnap", "Аварийная остановка: перегрев ($temperatureCelsius °C)")
                onEmergencyStop("Перегрев устройства ($temperatureCelsius °C)")
            }
        }
    }

    // Включает мониторинг батареи и температуры
    fun start() {
        if (isMonitoring) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        context.registerReceiver(batteryReceiver, filter)
        isMonitoring = true
    }

    // Выключает мониторинг и отписывается от системных событий
    fun stop() {
        if (!isMonitoring) return
        try {
            context.unregisterReceiver(batteryReceiver)
        } catch (e: IllegalArgumentException) {
            Log.w("ShadowSnap", "Приёмник батареи уже был отписан: ${e.message}")
        } finally {
            isMonitoring = false
        }
    }




}









