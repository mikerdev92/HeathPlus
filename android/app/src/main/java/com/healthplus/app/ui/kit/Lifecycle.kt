package com.healthplus.app.ui.kit

import android.os.Build
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Collects [flow] while the fragment's view is started. */
fun <T> Fragment.collect(flow: Flow<T>, block: (T) -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { flow.collect { block(it) } }
    }
}

/** Back-key handler that is active only while [enabled] says so (checked on every press). */
fun Fragment.onBack(enabled: () -> Boolean, block: () -> Unit) {
    val callback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (enabled()) {
                block()
            } else {
                isEnabled = false
                requireActivity().onBackPressedDispatcher.onBackPressed()
                isEnabled = true
            }
        }
    }
    requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, callback)
}

/** Status bar colour for the page shown (API 21+); dark icons on light colours from API 23. */
fun Fragment.statusBar(color: Int, lightIcons: Boolean) {
    val window = activity?.window ?: return
    if (Build.VERSION.SDK_INT >= 21) window.statusBarColor = color
    if (Build.VERSION.SDK_INT >= 23) {
        val decor = window.decorView
        // Dark theme: light icons on the dark header too.
        decor.systemUiVisibility = if (lightIcons || UiColors.dark) {
            decor.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
        } else {
            decor.systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }
    }
}
