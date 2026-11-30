package com.printix.filament

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object Colors {
    // порядок = порядок кружков в фильтре
    val all = listOf(
        "white" to "белый", "black" to "чёрный", "gray" to "серый", "red" to "красный",
        "orange" to "оранжевый", "yellow" to "жёлтый", "green" to "зелёный", "cyan" to "голубой",
        "blue" to "синий", "purple" to "фиолетовый", "pink" to "розовый", "brown" to "коричневый",
        "gold" to "золотой", "copper" to "медный", "transparent" to "прозрачный", "multi" to "многоцветный",
        "other" to "другой",
    )
    private val ruMap = all.toMap()
    fun ru(code: String) = ruMap[code] ?: code

    fun color(code: String): Color = when (code) {
        "white" -> Color(0xFFF2F2EF)
        "black" -> Color(0xFF1B1B1D)
        "gray" -> Color(0xFF8A8F98)
        "red" -> Color(0xFFD63A3A)
        "orange" -> Color(0xFFEE7A22)
        "yellow" -> Color(0xFFF2C230)
        "green" -> Color(0xFF3BA55C)
        "cyan" -> Color(0xFF3FB6D9)
        "blue" -> Color(0xFF2F6FDB)
        "purple" -> Color(0xFF8B55D6)
        "pink" -> Color(0xFFEC6FA9)
        "brown" -> Color(0xFF8A5A3C)
        "gold" -> Color(0xFFC9A227)
        "copper" -> Color(0xFFB8733D)
        "transparent" -> Color(0xFFDCE6EA)
        else -> Color(0xFFD9DADF)
    }

    /** Заливка для кружка/плашки: для многоцветного — радуга */
    fun brush(code: String): Brush = if (code == "multi")
        Brush.linearGradient(listOf(Color(0xFFD63A3A), Color(0xFFF2C230), Color(0xFF3BA55C), Color(0xFF2F6FDB), Color(0xFF8B55D6)))
    else Brush.linearGradient(listOf(color(code), color(code)))

    /** Нужна ли тонкая рамка (светлые цвета на светлом фоне) */
    fun needsBorder(code: String) = code in setOf("white", "transparent", "other")
}
