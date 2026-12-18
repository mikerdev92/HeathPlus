package com.healthplus.app.ui.common

import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.NumberPicker
import androidx.core.os.ConfigurationCompat
import com.healthplus.app.R
import com.healthplus.app.data.shop.ShootRegions
import com.healthplus.app.domain.Region
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.blackButton
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical

/**
 * One-sheet China address picker: province, city and district wheels side by side.
 * Confirm returns [province, city, district].
 */
fun Context.locationPicker(
    current: List<Region>,
    onPicked: (List<Region>) -> Unit,
): Dialog {
    lateinit var sheet: Dialog
    val provinces = ShootRegions.provinces()
    val path = current.dropWhile { it.en == ShootRegions.CHINA.en }
    var pIdx = path.getOrNull(0)?.let { provinces.indexOf(it) }?.takeIf { it >= 0 } ?: 0
    var cities = provinces[pIdx].children
    var cIdx = path.getOrNull(1)?.let { cities.indexOf(it) }?.takeIf { it >= 0 } ?: 0
    var districts = cities.getOrNull(cIdx)?.children.orEmpty()
    var dIdx = path.getOrNull(2)?.let { districts.indexOf(it) }?.takeIf { it >= 0 } ?: 0

    fun labels(list: List<Region>) = list.map { regionName(it) }

    fun wheel() = NumberPicker(this).apply {
        wrapSelectorWheel = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    fun NumberPicker.bind(items: List<String>, selected: Int) {
        val names = if (items.isEmpty()) listOf("") else items
        val last = names.lastIndex
        displayedValues = null
        minValue = 0
        if (maxValue > last) maxValue = last
        displayedValues = names.toTypedArray()
        maxValue = last
        value = selected.coerceIn(0, last)
    }

    val provinceWheel = wheel()
    val cityWheel = wheel()
    val districtWheel = wheel()
    provinceWheel.bind(labels(provinces), pIdx)
    cityWheel.bind(labels(cities), cIdx)
    districtWheel.bind(labels(districts), dIdx)

    fun syncDistricts(cityIndex: Int, districtIndex: Int = 0) {
        cIdx = cityIndex
        districts = cities.getOrNull(cIdx)?.children.orEmpty()
        dIdx = districtIndex.coerceIn(0, (districts.size - 1).coerceAtLeast(0))
        districtWheel.bind(labels(districts), dIdx)
    }

    provinceWheel.setOnValueChangedListener { _, _, newP ->
        pIdx = newP
        cities = provinces[pIdx].children
        cIdx = 0
        cityWheel.bind(labels(cities), 0)
        syncDistricts(0)
    }
    cityWheel.setOnValueChangedListener { _, _, newC -> syncDistricts(newC) }
    districtWheel.setOnValueChangedListener { _, _, newD -> dIdx = newD }

    fun column(title: Int, picker: NumberPicker) = vertical {
        gravity = Gravity.CENTER_HORIZONTAL
        addView(text(getString(title), 12, UiColors.Grey) { gravity = Gravity.CENTER })
        addView(picker, lp(MATCH, WRAP))
    }

    val content = vertical {
        padDp(16, 14, 16, 16)
        addView(text(getString(R.string.address_select), 17, UiColors.Title, bold = true) {
            gravity = Gravity.CENTER
        })
        addView(horizontal {
            gravity = Gravity.CENTER
            addView(column(R.string.address_province, provinceWheel), lp(0, WRAP, 1f))
            addView(column(R.string.address_city, cityWheel), lp(0, WRAP, 1f))
            addView(column(R.string.address_district, districtWheel), lp(0, WRAP, 1f))
        }, lp().apply { topMargin = dp(8) })
        addView(blackButton(getString(R.string.confirm)) {
            val p = provinces[provinceWheel.value]
            val y = p.children.getOrNull(cityWheel.value) ?: return@blackButton
            val d = y.children.getOrNull(districtWheel.value) ?: return@blackButton
            onPicked(listOf(p, y, d))
            sheet.dismiss()
        }, lp(MATCH, dp(48)).apply { topMargin = dp(12) })
    }
    sheet = bottomSheet(content)
    return sheet
}

fun Context.regionName(r: Region): String =
    if (ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "zh") r.zh else r.en

fun List<Region>.locationLabel(ctx: Context): String =
    dropWhile { it.en == ShootRegions.CHINA.en }.joinToString(" / ") { ctx.regionName(it) }
