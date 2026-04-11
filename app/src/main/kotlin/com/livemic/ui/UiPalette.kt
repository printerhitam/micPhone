package com.livemic.ui

import android.graphics.Color

data class UiPalette(
    val surfaceColor: Int,
    val cardColor: Int,
    val cardStrokeColor: Int,
    val buttonNeutralColor: Int,
    val buttonNeutralStrokeColor: Int,
    val textPrimaryColor: Int,
    val textSecondaryColor: Int,
    val actionPrimaryColor: Int,
    val actionDangerColor: Int,
    val actionWarningColor: Int
) {
    companion object {
        fun forTheme(isDarkMode: Boolean): UiPalette {
            return if (isDarkMode) {
                UiPalette(
                    surfaceColor = Color.parseColor("#0F1115"),
                    cardColor = Color.parseColor("#171A21"),
                    cardStrokeColor = Color.parseColor("#2A2F3A"),
                    buttonNeutralColor = Color.parseColor("#202532"),
                    buttonNeutralStrokeColor = Color.parseColor("#353C4A"),
                    textPrimaryColor = Color.parseColor("#F3F4F6"),
                    textSecondaryColor = Color.parseColor("#A1A1AA"),
                    actionPrimaryColor = Color.parseColor("#2563EB"),
                    actionDangerColor = Color.parseColor("#DC2626"),
                    actionWarningColor = Color.parseColor("#F59E0B")
                )
            } else {
                UiPalette(
                    surfaceColor = Color.parseColor("#F6F7FB"),
                    cardColor = Color.parseColor("#FFFFFF"),
                    cardStrokeColor = Color.parseColor("#E5E7EB"),
                    buttonNeutralColor = Color.parseColor("#F3F4F6"),
                    buttonNeutralStrokeColor = Color.parseColor("#D1D5DB"),
                    textPrimaryColor = Color.parseColor("#111827"),
                    textSecondaryColor = Color.parseColor("#6B7280"),
                    actionPrimaryColor = Color.parseColor("#2563EB"),
                    actionDangerColor = Color.parseColor("#DC2626"),
                    actionWarningColor = Color.parseColor("#F59E0B")
                )
            }
        }
    }
}