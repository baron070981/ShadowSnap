package com.baron.shadowsnap

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import androidx.core.view.marginBottom
import androidx.core.view.marginLeft
import androidx.core.view.setPadding


class SettingButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ConstraintLayout(context, attrs, defStyleAttr) {

    private val iconView: ImageView
    private val valueTextView: TextView

    init {
        // 1. Загружаем разметку внутрь текущего контейнера
        LayoutInflater.from(context).inflate(R.layout.view_setting_button, this, true)
        setBackgroundResource(R.drawable.setting_buttons_rect)
        // 2. Находим внутренние элементы
        iconView = findViewById(R.id.icon_info)
        valueTextView = findViewById(R.id.tv_value)

        // 3. Делаем саму кнопку кликабельной и фокусной по умолчанию
        isClickable = true
        isFocusable = true

        // 4. Считываем атрибуты, заданные в XML
        attrs?.let { attributeSet ->
            context.withStyledAttributes(attributeSet, R.styleable.SettingButton) {

                // Иконка
                val iconResId = getResourceId(R.styleable.SettingButton_buttonIcon, 0)
                if (iconResId != 0) {
                    iconView.setImageResource(iconResId)
                }

                // Размеры иконки
                val iconWidth = getDimensionPixelSize(R.styleable.SettingButton_buttonIconWidth, -1)
                val iconHeight = getDimensionPixelSize(R.styleable.SettingButton_buttonIconHeight, -1)
                if (iconWidth != -1 || iconHeight != -1) {
                    val params = iconView.layoutParams
                    if (iconWidth != -1) params.width = iconWidth
                    if (iconHeight != -1) params.height = iconHeight
                    iconView.layoutParams = params
                }

                val iconMargin = getDimensionPixelSize(R.styleable.SettingButton_buttonIconMargin, -1)
                if (iconMargin != -1) {
                    val params = iconView.layoutParams as? ConstraintLayout.LayoutParams
                    if (params != null) {
                        // Устанавливаем отступ со всех четырех сторон (лево, верх, право, низ)
                        params.setMargins(iconMargin, iconMargin, iconMargin, iconMargin)
                        params.marginStart = iconMargin
                        params.marginEnd = iconMargin
                        iconView.layoutParams = params
                        iconView.requestLayout()
                    }
                }

                // Текст значения
                val text = getString(R.styleable.SettingButton_buttonValueText)
                valueTextView.text = text ?: ""

                // Цвет текста
                val textColor = getColor(
                    R.styleable.SettingButton_buttonValueTextColor,
                    ContextCompat.getColor(context, android.R.color.white)
                )
                valueTextView.setTextColor(textColor)

                // Размер шрифта
                val textSize = getDimension(R.styleable.SettingButton_buttonTextSize, -1f)
                if (textSize != -1f) {
                    valueTextView.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
                }
            }
        }
    }

    // --- Публичные методы для управления кнопкой из MainActivity ---

    fun setIcon(@DrawableRes resId: Int) {
        iconView.setImageResource(resId)
    }

    fun setValueText(text: String) {
        valueTextView.text = text
    }

    fun setValueTextColor(@ColorInt color: Int) {
        valueTextView.setTextColor(color)
    }

    // --- Переопределение состояния активности ---

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        // Автоматически делаем кнопку полупрозрачной, если она отключена
        alpha = if (enabled) 1.0f else 0.4f
    }

}






