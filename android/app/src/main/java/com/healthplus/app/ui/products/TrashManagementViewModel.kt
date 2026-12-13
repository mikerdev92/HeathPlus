package com.healthplus.app.ui.products

import androidx.lifecycle.ViewModel
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.TrashClass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** Trash classifications (example data, kept for the session). */
@HiltViewModel
class TrashManagementViewModel @Inject constructor(private val shop: ShopRepository) : ViewModel() {
    private val _classes = MutableStateFlow(shop.trashClasses())
    val classes: StateFlow<List<TrashClass>> = _classes.asStateFlow()

    /** Adds ([id] null) or edits a classification; false when the name is already used. */
    fun save(id: Long?, name: String, days: Int): Boolean {
        val ok = shop.saveTrashClass(id, name.trim(), days)
        if (ok) _classes.value = shop.trashClasses()
        return ok
    }

    fun delete(id: Long) {
        shop.deleteTrashClass(id)
        _classes.value = shop.trashClasses()
    }

    companion object {
        /** Classification names have at most this many characters. */
        const val NAME_MAX = 10
        const val DAYS_MAX = 999
    }
}
