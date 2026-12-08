package com.baron.shadowsnap

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.camera.core.ImageProxy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Сохраняет снимки в галерею, наносит штамп времени и управляет циклической очисткой старых фото
class PhotoSaver(private val context: Context) {

    private val maxSizeAllPhotosMB = 3000L // Текущий лимит дискового пространства для снимков в байтах в МБ
    private var sessionLimitBytes: Long = maxSizeAllPhotosMB * 1024L * 1024L // Текущий лимит дискового пространства для снимков в байтах

    private fun rotateAndMirrorBitmap(
        source: Bitmap,
        rotationDegrees: Int,
        isFrontCamera: Boolean
    ): Bitmap {
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        if (isFrontCamera) {
            matrix.postScale(-1f, 1f)
        }
        val result = Bitmap.createBitmap(
            source, 0, 0, source.width, source.height, matrix, true
        )
        if (result != source) {
            source.recycle()
        }
        return if (result.isMutable) {
            result
        } else {
            result.copy(Bitmap.Config.ARGB_8888, true).also {
                result.recycle()
            }
        }
    }

    private fun drawTimestamp(bitmap: Bitmap) {
        val canvas = Canvas(bitmap)
        val timestamp = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
            .format(Date())

        // Размер шрифта делаем пропорциональным ширине фото (около 2.8%)
        val textSize = bitmap.width * 0.028f
        val padding = textSize * 0.8f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = textSize * 0.16f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setShadowLayer(textSize * 0.15f, 2f, 2f, Color.BLACK)
        }

        val textWidth = paint.measureText(timestamp)
        val x = bitmap.width - textWidth - padding
        val y = bitmap.height - padding

        canvas.drawText(timestamp, x, y, shadowPaint)
        canvas.drawText(timestamp, x, y, paint)
    }

    fun save(
        image: ImageProxy,
        isFrontCamera: Boolean,
        onSaved: (Boolean) -> Unit
    ) {
        try {
            // 1. Конвертируем ImageProxy в редактируемый Bitmap
            val rawBitmap = image.toBitmap()
            val rotationDegrees = image.imageInfo.rotationDegrees

            // 2. Сразу освобождаем системный буфер камеры
            image.close()

            // 3. Поворачиваем, отзеркаливаем (если фронталка) и рисуем дату
            val finalBitmap = rotateAndMirrorBitmap(rawBitmap, rotationDegrees, isFrontCamera)
            drawTimestamp(finalBitmap)
            // 4. Формируем имя файла с миллисекундами (чтобы не было конфликтов при серии)
            val fileName = "SNAP_${SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())}.jpg"

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ShadowSnap")
                }
            }

            // 5. Создаём запись в галерее и записываем сжатый JPEG
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                contentValues
            )

            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                }
                finalBitmap.recycle()
                enforceStorageLimit() // добавил
                onSaved(true)
            } else {
                finalBitmap.recycle()
                onSaved(false)
            }
        }
        catch (e: Exception) {
            image.close()
            onSaved(false)
            Log.e("ShadowSnap", "Ошибка PhotoSaver: ${e.message}", e)
        }
    }

     // Вычисляет безопасный лимит памяти под снимки.
     // Вызывается один раз при нажатии кнопки «ОХРАНА».
     fun recalculateStorageLimit() {
         val baseLimit = maxSizeAllPhotosMB * 1024L * 1024L

         // Сколько места уже занимают наши старые снимки
         val usedBytes = getSavedPhotosList().sumOf { it.second }

         val stat = android.os.StatFs(android.os.Environment.getExternalStorageDirectory().path)
         val availableBytes = stat.availableBlocksLong * stat.blockSizeLong

         // Общий пул = свободное место на диске + уже занятое нашими снимками
         val totalPool = availableBytes + usedBytes

         sessionLimitBytes = if (availableBytes < baseLimit) {
             totalPool / 2L
         } else {
             baseLimit
         }
     }

    // Возвращает список наших снимков (ID и размер в байтах) из папки Pictures/ShadowSnap,
    // отсортированный от самых старых к новым.
    private fun getSavedPhotosList(): List<Pair<Long, Long>> {
        val photos = mutableListOf<Pair<Long, Long>>()
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.SIZE
        )

        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf("%Pictures/ShadowSnap%")
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} ASC"

        context.contentResolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val size = cursor.getLong(sizeCol)
                photos.add(id to size)
            }
        }
        return photos
    }

    // Удаляет самые старые снимки по одному, пока общий вес папки
    // не вернётся в рамки sessionLimitBytes.
    private fun enforceStorageLimit() {
        val photos = getSavedPhotosList()
        var currentTotalBytes = photos.sumOf { it.second }

        // Если общий вес в пределах лимита — ничего не удаляем
        if (currentTotalBytes <= sessionLimitBytes) return

        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

        // Идём по списку от самых старых снимков к более новым
        for ((id, fileSize) in photos) {
            if (currentTotalBytes <= sessionLimitBytes) break

            val deleteUri = android.content.ContentUris.withAppendedId(collection, id)
            try {
                val deletedRows = context.contentResolver.delete(deleteUri, null, null)
                if (deletedRows > 0) {
                    currentTotalBytes -= fileSize
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }




}











