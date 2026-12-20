package com.healthplus.app.ui.products

import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import com.healthplus.app.core.ApiResult
import androidx.lifecycle.ViewModel
import com.healthplus.app.data.shop.ShopRepository
import com.healthplus.app.domain.TrashClass
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

/** Trash classifications from shops-service. */
@HiltViewModel
class TrashManagementViewModel @Inject constructor(private val shop: ShopRepository) : ViewModel() {
    val classes: StateFlow<List<TrashClass>> = shop.trashSync.value
    val sync = shop.trashSync.status

    init { shop.trashSync.ensure() }

    fun retry() { shop.trashSync.refresh() }

    /** Adds ([id] null) or edits a classification; [done] gets the server's answer (TRASH_CLASS_NAME_TAKEN). */
    fun save(id: Long?, name: String, days: Int, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(shop.saveTrashClass(id, name.trim(), days)) }
    }

    fun delete(id: Long, done: (ApiResult<*>) -> Unit) {
        viewModelScope.launch { done(shop.deleteTrashClass(id)) }
    }

    companion object {
        /** Classification names have at most this many characters. */
        const val NAME_MAX = 10
        const val DAYS_MAX = 999
    }
}
