package com.baron.shadowsnap

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.baron.shadowsnap.databinding.ItemHelpCardBinding

// Адаптер для отображения списка карточек справки в RecyclerView
class HelpAdapter(
    private val items: List<HelpItem>
) : RecyclerView.Adapter<HelpAdapter.HelpViewHolder>() {

    // Контейнер ссылок на элементы одной карточки через ViewBinding
    class HelpViewHolder(val binding: ItemHelpCardBinding) : RecyclerView.ViewHolder(binding.root)

    // Создаёт разметку новой карточки при прокрутке списка
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HelpViewHolder {
        val binding = ItemHelpCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return HelpViewHolder(binding)
    }

    // Заполняет карточку данными конкретного пункта справки
    override fun onBindViewHolder(holder: HelpViewHolder, position: Int) {
        val item = items[position]
        with(holder.binding) {
            tvHelpItemTitle.text = item.title
            tvHelpItemDesc.text = item.description

            // Переключаем отображение между графической иконкой и текстовым бейджем
            if (item.iconResId != null) {
                ivHelpIcon.visibility = View.VISIBLE
                ivHelpIcon.setImageResource(item.iconResId)
                tvHelpBadge.visibility = View.GONE
            } else {
                ivHelpIcon.visibility = View.GONE
                tvHelpBadge.visibility = View.VISIBLE
                tvHelpBadge.text = item.badgeText
            }
        }
    }

    // Возвращает общее количество карточек в справочнике
    override fun getItemCount(): Int = items.size
}






