package com.healthplus.app.data.notice

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.healthplus.app.core.ApiResult
import com.healthplus.app.core.map
import com.healthplus.app.data.local.NoticeDao
import com.healthplus.app.data.local.NoticeEntity
import com.healthplus.app.data.local.NoticeReadEntity
import com.healthplus.app.domain.Notice
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

private val Context.noticePrefs by preferencesDataStore(name = "notice_prefs")

/** Notices cached in Room (offline-first), plus the state of the bottom notice panel. */
@Singleton
class NoticeRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: NoticeDao,
    private val source: NoticeSource,
) {
    val notices: Flow<List<Notice>> = dao.observeAll().map { rows ->
        rows.map { Notice(it.id, it.title, it.body, it.important, it.publishedAt, it.isRead) }
    }

    /** Local day (yyyymmdd) on which "Don't show for a day" was ticked; the white strip is hidden for that day. */
    private val stripHiddenDay: Flow<Long> = context.noticePrefs.data.map { it[STRIP_HIDDEN_DAY] ?: 0L }

    /** Highest notice id when the red panel's X was pressed; the panel stays hidden until a newer notice exists. */
    private val panelDismissedUpTo: Flow<Long> = context.noticePrefs.data.map { it[PANEL_DISMISSED_UP_TO] ?: 0L }

    /** True while "Don't show for a day" is in effect (until local midnight). The app then opens on Home. */
    val hiddenForADay: Flow<Boolean> = stripHiddenDay.map { it == today() }

    /**
     * Red panel: the first unread notice (important ones come first in [notices]). Once it is read it is not
     * shown. Not affected by "Don't show for a day"; after its X it stays hidden until a new notice is posted.
     */
    val panelNotice: Flow<Notice?> = combine(notices, panelDismissedUpTo) { all, upTo ->
        if (all.none { it.id > upTo }) null else all.firstOrNull { !it.read }
    }

    /** White strip: the newest notice not already in the red panel, unless hidden for today. */
    val stripNotice: Flow<Notice?> = combine(notices, panelNotice, hiddenForADay) { all, panel, hidden ->
        if (hidden) null else all.filter { it.id != panel?.id }.maxByOrNull { it.publishedAt }
    }

    suspend fun refresh(): ApiResult<Unit> = source.fetch().also { result ->
        if (result is ApiResult.Success) {
            dao.replaceAll(result.data.map { NoticeEntity(it.id, it.title, it.body, it.important, it.publishedAt) })
        }
    }.map { }

    suspend fun markRead(id: Long) = dao.markRead(NoticeReadEntity(id, System.currentTimeMillis()))

    /** X on the red panel: hide it until a notice newer than every current one is posted. */
    suspend fun dismissPanelUntilNewNotice(maxId: Long) {
        context.noticePrefs.edit { it[PANEL_DISMISSED_UP_TO] = maxId }
    }

    /** "Don't show for a day" ticked: hide the white strip until tomorrow. */
    suspend fun hideStripForToday() {
        context.noticePrefs.edit { it[STRIP_HIDDEN_DAY] = today() }
    }

    /** Local calendar day as yyyymmdd. */
    private fun today(): Long = Calendar.getInstance().run {
        get(Calendar.YEAR) * 10_000L + (get(Calendar.MONTH) + 1) * 100L + get(Calendar.DAY_OF_MONTH)
    }

    private companion object {
        val STRIP_HIDDEN_DAY = longPreferencesKey("strip_hidden_day")
        val PANEL_DISMISSED_UP_TO = longPreferencesKey("panel_dismissed_up_to")
    }
}
