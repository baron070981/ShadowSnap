package com.baron.shadowsnap

import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

class CameraPermissionManager(private val activity: ComponentActivity) {

    private var onPermissionGranted: (() -> Unit)? = null

    private val requestPermissionLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                onPermissionGranted?.invoke() // Вызываем сохраненное действие
            } else {
//                activity.finish()
                showPermissionDeniedDialog()
            }
            onPermissionGranted = null
        }


    fun checkAndRequest(onGranted: () -> Unit) {
        if (hasPermission()) {
            onGranted() // Если разрешение уже есть — запускаем сразу
        } else {
            onPermissionGranted = onGranted
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun showPermissionDeniedDialog(){
        AlertDialog.Builder(activity)
            .setTitle("Нужен доступ к камере")
            .setMessage("Без разрешения на съемку фотоловушка не сможет работать. Выдайте доступ в настройках приложения.")
            .setCancelable(false) // Запрещаем закрытие тапом мимо окна
            .setPositiveButton("В настройки") { _, _ ->
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", activity.packageName, null)
                )
                activity.startActivity(intent)
            }
            .setNegativeButton("Выйти") { _, _ ->
                activity.finish()
            }
            .show()
    }

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            activity,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
    }

}









