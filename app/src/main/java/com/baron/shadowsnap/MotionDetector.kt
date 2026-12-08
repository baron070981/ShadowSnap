package com.baron.shadowsnap

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import kotlin.math.abs

// Детектор движения по каналу яркости (Luma) с защитой от шума и перепадов света
class MotionDetector(
    private val settings: CameraSettings,
    private val onMotionDetected: () -> Unit
) : ImageAnalysis.Analyzer {

    private var lastAnalyzedTimestamp = 0L // Время последнего проверенного кадра (мс)
    private val analyzeIntervalMs = 200L // Пауза между проверками кадров (200 мс = 5 кадров в секунду)

    private val step = 8 // Шаг сетки: проверяем блоки 2x2 через каждые 8 пикселей
    private val changeRatioThreshold = 0.04f // Минимум 4% изменившихся блоков в кадре, чтобы сработала съёмка
    private var backgroundLuma: FloatArray? = null // Эталонный фон яркости для каждой ячейки сетки

    // Сброс старого фона и таймера перед новым запуском охраны
    fun reset() {
        backgroundLuma = null
        lastAnalyzedTimestamp = 0L
    }

    // Принимает кадры от CameraX, отсекает лишние по таймеру и закрывает буфер
    override fun analyze(image: ImageProxy) {
        try {
            val currentTimestamp = System.currentTimeMillis()
            if (currentTimestamp - lastAnalyzedTimestamp < analyzeIntervalMs) {
                return
            }

            val yPlane = image.planes[0]
            val buffer = yPlane.buffer
            val rowStride = yPlane.rowStride
            val pixelStride = yPlane.pixelStride

            val motionDetected = detectMotion(
                buffer = buffer,
                width = image.width,
                height = image.height,
                rowStride = rowStride,
                pixelStride = pixelStride
            )

            lastAnalyzedTimestamp = currentTimestamp

            if (motionDetected) {
                onMotionDetected()
            }
        } finally {
            image.close()
        }
    }

    // Сравнивает текущую яркость блоков 2x2 с фоном и плавно обновляет фон
    private fun detectMotion(
        buffer: java.nio.ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int
    ): Boolean {
        val cols = (width - 1 + step - 1) / step
        val rows = (height - 1 + step - 1) / step
        val totalBlocks = cols * rows
        if (totalBlocks <= 0) return false

        var bg = backgroundLuma
        val isFirstFrame = (bg == null || bg.size != totalBlocks)
        if (isFirstFrame) {
            bg = FloatArray(totalBlocks)
            backgroundLuma = bg
        }

        val lumaThreshold = settings.sensitivity.threshold
        var changedBlocks = 0
        var index = 0

        for (y in 0 until height - 1 step step) {
            val row0 = y * rowStride
            val row1 = (y + 1) * rowStride
            for (x in 0 until width - 1 step step) {
                val col0 = x * pixelStride
                val col1 = (x + 1) * pixelStride

                // Читаем 4 соседних пикселя (блок 2x2) для гашения шума матрицы
                val p00 = buffer.get(row0 + col0).toInt() and 0xFF
                val p01 = buffer.get(row0 + col1).toInt() and 0xFF
                val p10 = buffer.get(row1 + col0).toInt() and 0xFF
                val p11 = buffer.get(row1 + col1).toInt() and 0xFF

                val currentLuma = ((p00 + p01 + p10 + p11) shr 2).toFloat() // Средняя яркость блока 2x2 (деление на 4 через сдвиг)

                if (isFirstFrame) {
                    bg!![index] = currentLuma
                } else {
                    val prevLuma = bg!![index]
                    if (abs(currentLuma - prevLuma) > lumaThreshold) {
                        changedBlocks++
                    }
                    bg[index] = prevLuma * 0.7f + currentLuma * 0.3f // Плавная адаптация фона: 70% старый фон + 30% новый кадр
                }
                index++
            }
        }
        if (isFirstFrame) return false
        val changeRatio = changedBlocks.toFloat() / totalBlocks
        // Отсекаем как мелкий шум (< 4%), так и общий скачок света/автоэкспозиции (> 75%)
        return changeRatio in changeRatioThreshold..0.75f
    }






}









