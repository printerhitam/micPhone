package com.livemic.ui

import android.graphics.PorterDuff
import android.widget.Button
import androidx.core.content.ContextCompat

object IconStyler {
    fun setTintedStartIcon(button: Button, iconRes: Int, tintColor: Int, paddingPx: Int) {
        button.setCompoundDrawablesWithIntrinsicBounds(iconRes, 0, 0, 0)
        button.compoundDrawablePadding = paddingPx
        button.compoundDrawables.forEach { drawable ->
            drawable?.mutate()?.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        }
    }
}