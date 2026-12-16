package com.healthplus.app.ui.management

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.AboutDto
import com.healthplus.app.data.remote.shop.TeamMemberDto
import com.healthplus.app.data.site.SiteRepository
import com.healthplus.app.data.store.AppMode
import com.healthplus.app.ui.common.confirmPopup
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.inputBox
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vScroll
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.navigation.nav
import com.healthplus.app.ui.warehouse.OpsPageFragment
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SitePagesViewModel @Inject constructor(private val saved: SavedStateHandle, private val repo: SiteRepository) : ViewModel() {
    val tab = MutableStateFlow(saved.get<String>("tab")?.toIntOrNull() ?: saved[KEY_TAB] ?: 0)
    private val _about = MutableStateFlow<AboutDto?>(null)
    val about: StateFlow<AboutDto?> = _about.asStateFlow()
    private val _team = MutableStateFlow<List<TeamMemberDto>?>(null)
    val team: StateFlow<List<TeamMemberDto>?> = _team.asStateFlow()
    private val _sync = MutableStateFlow(SyncStatus(loading = true))
    val sync: StateFlow<SyncStatus> = _sync.asStateFlow()
    val busy = MutableStateFlow(false)

    init { load() }

    fun load() {
        _sync.value = _sync.value.copy(loading = true)
        viewModelScope.launch {
            val a = repo.about()
            val t = repo.team()
            a.data?.let { _about.value = it }
            t.data?.let { _team.value = it }
            val fromCache = a.fromCache || t.fromCache
            _sync.value = SyncStatus(false, if (fromCache) minOf(a.savedAt, t.savedAt) else null, a.failure ?: t.failure, a.data != null && t.data != null)
        }
    }

    fun setTab(i: Int) { tab.value = i; saved[KEY_TAB] = i }

    fun saveAbout(text: String?, done: (ApiResult<*>) -> Unit) = write(done) { repo.saveAbout(text).also { r -> if (r is ApiResult.Success) _about.value = r.data } }
    fun addMember(name: String, position: String, intro: String?, done: (ApiResult<*>) -> Unit) = write(done) { team(repo.addMember(name, position, intro)) }
    fun editMember(id: Long, name: String, position: String, intro: String?, done: (ApiResult<*>) -> Unit) = write(done) { team(repo.editMember(id, name, position, intro)) }
    fun deleteMember(id: Long, done: (ApiResult<*>) -> Unit) = write(done) { team(repo.deleteMember(id)) }

    /** Moves a member one place up (-1) or down (+1). */
    fun move(id: Long, by: Int, done: (ApiResult<*>) -> Unit) {
        val ids = _team.value?.map { it.id }?.toMutableList() ?: return
        val i = ids.indexOf(id)
        val j = i + by
        if (i < 0 || j !in ids.indices) return
        ids[i] = ids[j].also { ids[j] = id }
        write(done) { team(repo.reorder(ids)) }
    }

    private fun team(r: ApiResult<List<TeamMemberDto>>) = r.also { if (it is ApiResult.Success) _team.value = it.data }

    private fun write(done: (ApiResult<*>) -> Unit, call: suspend () -> ApiResult<*>) {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            val r = call()
            busy.value = false
            done(r)
        }
    }

    private companion object { const val KEY_TAB = "site_tab" }
}

/**
 * Management information → About us and Team. About us: the shop's introduction (up to 2000 characters), editable
 * with "Modifying About Us content". Team: the management team in order (name, position, short introduction), with
 * Add, Edit, Delete and Up / Down for "Updating management team information". Other Site roles only read them.
 */
@AndroidEntryPoint
class SitePagesFragment : OpsPageFragment() {
    private val vm: SitePagesViewModel by viewModels()
    override val selectedItem get() = DrawerItem.MANAGEMENT_INFO
    private lateinit var tabs: LinearLayout
    private lateinit var body: LinearLayout
    private val canAbout get() = AppMode.can("SITE_ABOUT")
    private val canTeam get() = AppMode.can("SITE_TEAM")

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        frame.setHeader(whiteHeader(getString(R.string.site_title), onBack = { nav.back() },
            actions = listOf(ctx.iconButton(R.drawable.ic_tb_refresh, UiColors.Title, getString(R.string.reload)) { vm.load() })).view)
        tabs = ctx.vertical()
        body = ctx.vertical { padDp(0, 0, 0, 24) }
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(tabs, lp(MATCH, WRAP))
            addView(syncStatusView(vm.sync) { vm.load() })
            addView(ctx.vScroll(body), lp(MATCH, 0, 1f))
        })
        collect(vm.tab) { render() }
        collect(vm.about) { if (vm.tab.value == 0) render() }
        collect(vm.team) { if (vm.tab.value == 1) render() }
    }

    private fun render() {
        val tab = vm.tab.value
        tabs.removeAllViews()
        tabs.addView(tabsBar(listOf(getString(R.string.site_about), getString(R.string.site_team) + (vm.team.value?.let { " ${it.size}" } ?: "")), tab) { vm.setTab(it) })
        body.removeAllViews()
        if (tab == 0) aboutTab() else teamTab()
    }

    private fun aboutTab() {
        val ctx = requireContext()
        val a = vm.about.value ?: return
        if (!canAbout) {
            body.addView(card {
                addView(ctx.text(a.content ?: getString(R.string.site_about_empty), 14, if (a.content == null) UiColors.Grey else UiColors.Body) { setLineSpacing(0f, 1.2f) })
                a.updatedAt?.let { addView(line(getString(R.string.site_updated), time(it))) }
            })
            body.addView(note(getString(R.string.site_view_only)), lp().apply { setMargins(ctx.dp(12), ctx.dp(10), ctx.dp(12), 0) })
            return
        }
        val counter = ctx.text("", 12, UiColors.Grey) { gravity = Gravity.END }
        val field = input(getString(R.string.site_about_hint), a.content.orEmpty(), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, maxLength = ABOUT_MAX, singleLine = false).apply {
            minLines = 8
            gravity = Gravity.TOP
        }
        fun count() { counter.text = getString(R.string.site_count, field.text.length, ABOUT_MAX) }
        count()
        field.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) = count()
        })
        body.addView(card {
            addView(ctx.text(getString(R.string.site_about_desc), 12, UiColors.Grey, maxLines = 4) { padDp(0, 0, 0, 8) })
            addView(ctx.inputBox(field, 160) { gravity = Gravity.TOP })
            addView(counter, lp().apply { topMargin = ctx.dp(4) })
            a.updatedAt?.let { addView(line(getString(R.string.site_updated), time(it))) }
            addView(actions(getString(R.string.save) to {
                vm.saveAbout(field.text.toString()) { r -> toastDone(r, R.string.site_saved) }
            }))
        })
    }

    private fun teamTab() {
        val ctx = requireContext()
        val team = vm.team.value ?: return
        if (canTeam) body.addView(ctx.text("+ " + getString(R.string.site_team_add), 15, UiColors.Blue, bold = true) {
            gravity = Gravity.CENTER
            background = ctx.pressable(UiColors.White, 12, UiColors.Blue)
            onClick { memberForm(null) }
        }, lp(MATCH, ctx.dp(44)).apply { setMargins(ctx.dp(12), ctx.dp(12), ctx.dp(12), 0) })
        if (team.isEmpty()) { body.addView(emptyRow(getString(R.string.site_team_empty))); return }
        team.forEachIndexed { i, m ->
            body.addView(card {
                addView(titleRow(m.name, m.position, UiColors.Blue, UiColors.SoftBlue))
                m.intro?.let { addView(ctx.text(it, 13, UiColors.Body, maxLines = 6) { padDp(0, 6, 0, 0) }) }
                if (canTeam) addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(0, 8, 0, 0)
                    if (i > 0) addView(ctx.iconButton(R.drawable.ic_tb_chevron_up, UiColors.Title, getString(R.string.site_up)) { vm.move(m.id, -1, ::toastFail) })
                    if (i < team.lastIndex) addView(ctx.iconButton(R.drawable.ic_tb_chevron_down, UiColors.Title, getString(R.string.site_down)) { vm.move(m.id, 1, ::toastFail) })
                    addView(View(ctx), lp(0, 1, 1f))
                    addView(actions(getString(R.string.edit) to { memberForm(m) }, getString(R.string.delete) to { confirmDelete(m) }, danger = 1))
                })
            })
        }
        if (!canTeam) body.addView(note(getString(R.string.site_view_only)), lp().apply { setMargins(ctx.dp(12), ctx.dp(10), ctx.dp(12), 0) })
    }

    private fun memberForm(m: TeamMemberDto?) {
        val name = input(getString(R.string.site_name_hint), m?.name.orEmpty(), maxLength = 40)
        val position = input(getString(R.string.site_position_hint), m?.position.orEmpty(), maxLength = 40)
        val intro = input(getString(R.string.site_intro_hint), m?.intro.orEmpty(), maxLength = 300, singleLine = false)
        formModal(getString(if (m == null) R.string.site_team_add else R.string.site_team_edit), null, getString(R.string.save), fields = {
            addView(field(R.string.site_name, box(name)))
            addView(field(R.string.site_position, box(position)))
            addView(field(R.string.site_intro, box(intro)))
        }) { showError ->
            val n = name.text.toString().trim()
            val p = position.text.toString().trim()
            if (n.isEmpty() || p.isEmpty()) { showError(getString(R.string.site_required)); return@formModal }
            val i = intro.text.toString().trim().ifEmpty { null }
            val after: (ApiResult<*>) -> Unit = { r -> done(r, showError, R.string.site_saved) }
            if (m == null) vm.addMember(n, p, i, after) else vm.editMember(m.id, n, p, i, after)
        }
    }

    private fun confirmDelete(m: TeamMemberDto) {
        track(requireContext().confirmPopup(
            icon = R.drawable.ic_tb_trash,
            message = getString(R.string.site_delete_confirm),
            detail = "${m.name} · ${m.position}",
            confirmLabel = getString(R.string.delete),
            cancelLabel = getString(R.string.cancel),
            onConfirm = { vm.deleteMember(m.id, ::toastFail) },
        ))
    }

    private fun toastDone(r: ApiResult<*>, ok: Int) {
        val ctx = context ?: return
        Toast.makeText(ctx, if (r is ApiResult.Failure) r.messageRes() else ok, Toast.LENGTH_SHORT).show()
    }

    private fun toastFail(r: ApiResult<*>) {
        if (r is ApiResult.Failure) context?.let { Toast.makeText(it, r.messageRes(), Toast.LENGTH_LONG).show() }
    }

    companion object {
        const val ABOUT_MAX = 2000
    }
}
