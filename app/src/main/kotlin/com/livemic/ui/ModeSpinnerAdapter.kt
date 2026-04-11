package com.livemic.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView

class ModeSpinnerAdapter(
    context: Context,
    private val labels: List<String>,
    private val palette: UiPalette
) : ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, labels) {

    override fun getCount(): Int = labels.size

    override fun getItem(position: Int): String = labels[position]

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val tv = (convertView as? TextView) ?: TextView(context)
        val label = labels[position]
        val headline = "Playback Mode"
        val lineBreak = "\n"
        val content = headline + lineBreak + label
        val styled = SpannableString(content)
        styled.setSpan(
            ForegroundColorSpan(palette.textSecondaryColor),
            0,
            headline.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        styled.setSpan(
            AbsoluteSizeSpan(11, true),
            0,
            headline.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        styled.setSpan(
            StyleSpan(Typeface.BOLD),
            headline.length + lineBreak.length,
            content.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        tv.text = styled
        tv.setTextColor(palette.textPrimaryColor)
        tv.textSize = 14f
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setLineSpacing(0f, 1.05f)
        tv.setPadding(dp(14), dp(8), dp(14), dp(8))
        return tv
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val tv = (convertView as? TextView) ?: TextView(context)
        tv.text = "${labels[position]}  "
        tv.setTextColor(palette.textPrimaryColor)
        tv.textSize = 14f
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setPadding(dp(14), dp(12), dp(14), dp(12))
        val bg = if (position % 2 == 0) palette.cardColor else palette.buttonNeutralColor
        tv.setBackgroundColor(bg)
        tv.setTypeface(tv.typeface, Typeface.NORMAL)
        return tv
    }

    private fun dp(value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }
}