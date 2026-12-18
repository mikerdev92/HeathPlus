package com.healthplus.app.ui.files

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.healthplus.app.R
import com.healthplus.app.core.ApiResult
import com.healthplus.app.data.files.FileRepository
import com.healthplus.app.data.remote.SyncStatus
import com.healthplus.app.data.remote.shop.FileProductDto
import com.healthplus.app.data.remote.shop.FilesSummaryDto
import com.healthplus.app.data.remote.shop.ShopFileDto
import com.healthplus.app.data.shop.ProductRepository
import com.healthplus.app.data.store.RoleAccess
import com.healthplus.app.domain.ListingFilter
import com.healthplus.app.domain.ListingSort
import com.healthplus.app.domain.ShopProduct
import com.healthplus.app.ui.kit.LazyList
import com.healthplus.app.ui.kit.MATCH
import com.healthplus.app.ui.kit.UiColors
import com.healthplus.app.ui.kit.WRAP
import com.healthplus.app.ui.kit.collect
import com.healthplus.app.ui.kit.divider
import com.healthplus.app.ui.kit.dp
import com.healthplus.app.ui.kit.flp
import com.healthplus.app.ui.kit.frame
import com.healthplus.app.ui.kit.horizontal
import com.healthplus.app.ui.kit.icon
import com.healthplus.app.ui.kit.iconButton
import com.healthplus.app.ui.kit.lp
import com.healthplus.app.ui.kit.onClick
import com.healthplus.app.ui.kit.ShimmerKind
import com.healthplus.app.ui.kit.padDp
import com.healthplus.app.ui.kit.shimmerRows
import com.healthplus.app.ui.kit.pressable
import com.healthplus.app.ui.kit.PhotoSize
import com.healthplus.app.ui.kit.productPhoto
import com.healthplus.app.ui.kit.roundedDp
import com.healthplus.app.ui.kit.selectable
import com.healthplus.app.ui.kit.syncStatusView
import com.healthplus.app.ui.kit.text
import com.healthplus.app.ui.kit.vertical
import com.healthplus.app.ui.main.DrawerItem
import com.healthplus.app.ui.main.PageFrame
import com.healthplus.app.ui.messageRes
import com.healthplus.app.ui.warehouse.OpsPageFragment
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import javax.inject.Inject

/**
 * Sidebar → Files: the shop's pictures, newest first.
 * - Filter: All, Pictures, Idle, Draft (not submitted), Waiting; search by name.
 * - Camera / gallery icon buttons (bottom-right) upload JPEG/PNG (≤ 2 MB) as drafts — no admin notice until submit.
 * - Tap a file: preview, **Submit for approval** (drafts and rejected), **Open**, **Share**, **Rename**,
 *   **Use as product picture** (approved), **Delete** (idle files only).
 * The list is saved for offline viewing; changes need the network.
 */
@AndroidEntryPoint
class FilesFragment : OpsPageFragment() {
    private val vm: FilesViewModel by viewModels()
    override val selectedItem get() = DrawerItem.FILES
    private lateinit var topBar: LinearLayout
    private lateinit var lazy: LazyList
    private var lastKey: Any? = null
    private var searchJob: Job? = null

    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(::upload) }
    private var cameraFile: File? = null
    private val takePicture = registerForActivityResult(CaptureToFile()) { _ ->
        val file = cameraFile ?: return@registerForActivityResult
        // Some camera apps write the file but return RESULT_CANCELED.
        if (file.exists() && file.length() > 0) {
            val uri = FileProvider.getUriForFile(requireContext(), requireContext().packageName + ".files", file)
            upload(uri, "image/jpeg")
        }
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else Toast.makeText(requireContext(), R.string.fl_camera_denied, Toast.LENGTH_LONG).show()
    }

    override fun build(frame: PageFrame, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        lastKey = null
        frame.setHeader(whiteHeader(getString(R.string.menu_files)).view)
        topBar = ctx.vertical { setBackgroundColor(UiColors.White) }
        lazy = LazyList(ctx, dividers = false)
        lazy.view.clipToPadding = false
        lazy.view.setPadding(0, 0, 0, ctx.dp(140))
        frame.setBody(ctx.vertical {
            setBackgroundColor(UiColors.PageGrey)
            addView(syncStatusView(vm.sync) { vm.retry() })
            addView(topBar, lp(MATCH, WRAP))
            addView(ctx.divider())
            addView(ctx.frame {
                addView(lazy.view, flp())
                addView(fabs(), flp(WRAP, WRAP, Gravity.BOTTOM or Gravity.END) {
                    rightMargin = ctx.dp(16); bottomMargin = ctx.dp(16)
                })
            }, lp(MATCH, 0, 1f))
        })
        frame.hideNavWhileScrolling(lazy.view)
        collect(vm.state) { render(it) }
    }

    private fun render(s: FilesViewModel.State) {
        val ctx = requireContext()
        val topKey = listOf(s.filter, s.summary, s.drafts, s.pending)
        if (topKey != topBar.tag) {
            topBar.tag = topKey
            topBar.removeAllViews()
            topBar.addView(chipRow(listOf(
                getString(R.string.fl_all_n, s.summary.files), getString(R.string.fl_pictures_n, s.summary.images),
                getString(R.string.fl_idle_n, s.summary.idle), getString(R.string.fl_draft_n, s.drafts),
                getString(R.string.fl_pending_n, s.pending),
            ), s.filter) { vm.setFilter(it) })
            topBar.addView(searchBox(getString(R.string.fl_search), vm.query.value) { vm.setQuery(it) })
        }
        val key = listOf(s.filter, s.query, s.files)
        val same = key == lastKey
        lastKey = key
        val rows: List<() -> View> = if (s.loading && s.files.isEmpty()) {
            ctx.shimmerRows(ShimmerKind.LIST, 8)
        } else s.files.map { f -> { row(f) } }
        val tail = if (s.files.isEmpty() && !s.loading) listOf<() -> View>({ emptyRow(getString(R.string.fl_empty)) }) else emptyList()
        lazy.submit(emptyList(), rows, tail, same)
    }

    private fun fabs(): View {
        val ctx = requireContext()
        return ctx.vertical {
            addView(fab(R.drawable.ic_tb_camera, R.string.fl_take_photo, primary = true) { askCamera() },
                lp(ctx.dp(52), ctx.dp(52)).apply { bottomMargin = ctx.dp(12) })
            addView(fab(R.drawable.ic_tb_photo, R.string.fl_upload, primary = false) {
                pick.launch(arrayOf("image/jpeg", "image/png"))
            }, lp(ctx.dp(52), ctx.dp(52)))
        }
    }

    private fun fab(icon: Int, label: Int, primary: Boolean, onClick: () -> Unit): View {
        val ctx = requireContext()
        val bg = if (primary) ctx.pressable(UiColors.Blue, 26) else ctx.pressable(UiColors.White, 26, UiColors.Blue, 1.2f)
        val tint = if (primary) UiColors.OnColor else UiColors.Blue
        return ctx.frame {
            background = bg
            contentDescription = getString(label)
            onClick(onClick)
            addView(ctx.icon(icon, tint, 24), flp(ctx.dp(24), ctx.dp(24), Gravity.CENTER))
            if (android.os.Build.VERSION.SDK_INT >= 21) elevation = ctx.dp(4).toFloat()
        }
    }

    private fun thumb(f: ShopFileDto, sizeDp: Int): View {
        val ctx = requireContext()
        return if (f.kind == "IMAGE") ctx.productPhoto(f.url, 8, 2, PhotoSize.SMALL)
        else ctx.icon(R.drawable.ic_tb_file_text, UiColors.Price, sizeDp).apply {
            background = ctx.roundedDp(UiColors.SoftRed, 8)
            padDp(sizeDp / 5)
        }
    }

    private fun row(f: ShopFileDto): View {
        val ctx = requireContext()
        return card(onTap = { details(f) }) {
            addView(ctx.horizontal {
                gravity = Gravity.CENTER_VERTICAL
                addView(thumb(f, 56), lp(ctx.dp(56), ctx.dp(56)).apply { rightMargin = ctx.dp(12) })
                addView(ctx.vertical {
                    val (badge, colors) = rowBadge(f)
                    addView(titleRow(f.name, badge, colors.first, colors.second))
                    addView(ctx.text(listOf(getString(if (f.kind == "PDF") R.string.fl_pdf else R.string.fl_picture), reviewLabel(f), size(f.size.toLong()), time(f.uploadedAt)).joinToString(" · "),
                        12, UiColors.Grey, maxLines = 1) { padDp(0, 4, 0, 0) })
                    f.uploader?.let { addView(ctx.text(getString(R.string.fl_by, it), 12, UiColors.Grey, maxLines = 1)) }
                }, lp(0, WRAP, 1f))
                if (canSubmit(f)) addView(ctx.iconButton(R.drawable.ic_tb_send, UiColors.Blue, getString(R.string.fl_submit), 22) { submit(f) })
            })
        }
    }

    /** A file's sheet: preview, facts, products using it, actions. Submit (when a draft) or Open is the main button. */
    private fun details(f: ShopFileDto) {
        val ctx = requireContext()
        val usedList = ctx.vertical()
        val submitNow = canSubmit(f)
        formModal(f.name, null, getString(if (submitNow) R.string.fl_submit else R.string.fl_open), fields = {
            if (f.kind == "IMAGE") addView(ctx.productPhoto(f.url, 10, 4, PhotoSize.MEDIUM).apply { background = ctx.roundedDp(UiColors.PageGrey, 10) }, lp(MATCH, ctx.dp(200)))
            addView(line(getString(R.string.fl_kind), getString(if (f.kind == "PDF") R.string.fl_pdf else R.string.fl_picture)))
            if (f.kind == "IMAGE") addView(line(getString(R.string.fl_review), reviewLabel(f)))
            if (f.reviewStatus == "REJECTED" && !f.rejectReason.isNullOrBlank()) addView(line(getString(R.string.fl_reject_reason), f.rejectReason!!))
            addView(line(getString(R.string.fl_size), size(f.size.toLong())))
            addView(line(getString(R.string.fl_uploaded), time(f.uploadedAt)))
            f.uploader?.let { addView(line(getString(R.string.hs_by), it)) }
            if (f.kind == "IMAGE") {
                addView(ctx.text(getString(R.string.fl_used_by), 14, UiColors.Title, bold = true) { padDp(0, 10, 0, 4) })
                addView(usedList)
                usedList.addView(ctx.text(getString(if (f.usedBy > 0) R.string.sh_loading else R.string.fl_used_none), 13, UiColors.Grey))
            }
            addView(ctx.divider(), lp(MATCH, 1).apply { topMargin = ctx.dp(10) })
            fun action(label: Int, color: Int = UiColors.Blue, onTap: () -> Unit) = addView(ctx.text(getString(label), 15, color, bold = true) {
                padDp(0, 12)
                background = selectable(ctx)
                onClick(onTap)
            }, lp(MATCH, WRAP))
            if (submitNow) action(R.string.fl_open) { open(f, share = false) }
            action(R.string.fl_share) { open(f, share = true) }
            action(R.string.fl_rename) { rename(f) }
            if (f.kind == "IMAGE" && f.reviewStatus == "APPROVED" && RoleAccess.editProducts) action(R.string.fl_use_on_product) { pickProduct(f) }
            if (f.usedBy == 0) action(R.string.fl_delete, UiColors.Price) { delete(f) }
        }) { showError ->
            if (submitNow) vm.submit(f.key) { done(it, showError, R.string.fl_uploaded_pending) } else open(f, share = false)
        }
        if (f.kind == "IMAGE" && f.usedBy > 0) viewLifecycleOwner.lifecycleScope.launch {
            val r = vm.products(f.key)
            if (view == null) return@launch
            usedList.removeAllViews()
            when (r) {
                is ApiResult.Failure -> usedList.addView(ctx.text(getString(r.messageRes()), 13, UiColors.Price))
                is ApiResult.Success -> r.data.forEach { p -> usedList.addView(usedRow(f, p)) }
            }
        }
    }

    private fun usedRow(f: ShopFileDto, p: FileProductDto): View {
        val ctx = requireContext()
        return ctx.horizontal {
            gravity = Gravity.CENTER_VERTICAL
            padDp(0, 6)
            addView(ctx.vertical {
                addView(ctx.text(p.name, 14, UiColors.Title, maxLines = 2))
                addView(ctx.text(p.productNo, 12, UiColors.Grey, maxLines = 1))
            }, lp(0, WRAP, 1f))
            if (RoleAccess.editProducts) addView(ctx.text(getString(R.string.fl_take_off), 13, UiColors.Price, bold = true) {
                padDp(8, 6)
                background = selectable(ctx)
                onClick {
                    closeForm()
                    formModal(getString(R.string.fl_take_off), getString(R.string.fl_take_off_detail, f.name, p.name), getString(R.string.fl_take_off), fields = {}) { showError ->
                        vm.removeOnePicture(p.id, f.key) { done(it, showError, R.string.op_saved) }
                    }
                }
            })
        }
    }

    private fun rename(f: ShopFileDto) {
        closeForm()
        val name = input(getString(R.string.fl_name), f.name, maxLength = 200)
        formModal(getString(R.string.fl_rename), null, getString(R.string.save), fields = { addView(field(R.string.fl_name, box(name))) }) { showError ->
            val n = name.text.toString().trim()
            if (n.isEmpty()) showError(getString(R.string.fl_name_empty)) else vm.rename(f.key, n) { done(it, showError, R.string.op_saved) }
        }
    }

    private fun delete(f: ShopFileDto) {
        closeForm()
        formModal(getString(R.string.fl_delete), getString(R.string.fl_delete_detail, f.name), getString(R.string.fl_delete), fields = {}) { showError ->
            vm.delete(f.key) { done(it, showError, R.string.fl_deleted) }
        }
    }

    /** Choose a listing (search by name or No.) to show this picture. */
    private fun pickProduct(f: ShopFileDto) {
        closeForm()
        val ctx = requireContext()
        var chosen: ShopProduct? = null
        val results = ctx.vertical()
        val search = input(getString(R.string.fl_product_search), maxLength = 100)
        fun show(list: List<ShopProduct>?, failure: String?) {
            results.removeAllViews()
            if (failure != null) { results.addView(ctx.text(failure, 13, UiColors.Price)); return }
            if (list.isNullOrEmpty()) { results.addView(ctx.text(getString(R.string.fl_no_products), 13, UiColors.Grey) { padDp(0, 8) }); return }
            list.forEach { p ->
                val on = chosen?.id == p.id
                results.addView(ctx.horizontal {
                    gravity = Gravity.CENTER_VERTICAL
                    padDp(8, 8)
                    background = if (on) ctx.roundedDp(UiColors.SoftBlue, 8) else selectable(ctx)
                    addView(ctx.productPhoto(p.imageUrl, 6, 2), lp(ctx.dp(40), ctx.dp(40)).apply { rightMargin = ctx.dp(10) })
                    addView(ctx.vertical {
                        addView(ctx.text(p.name, 14, UiColors.Title, bold = on, maxLines = 2))
                        addView(ctx.text(p.number, 12, UiColors.Grey, maxLines = 1))
                    }, lp(0, WRAP, 1f))
                    onClick { chosen = p; show(list, null) }
                })
            }
        }
        fun load() {
            searchJob?.cancel()
            searchJob = viewLifecycleOwner.lifecycleScope.launch {
                delay(300)
                val (list, failure) = vm.searchProducts(search.text.toString())
                if (view != null) show(list, failure?.let { getString(it) })
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) { chosen = null; load() }
        })
        formModal(getString(R.string.fl_use_on_product), getString(R.string.fl_use_detail, f.name), getString(R.string.fl_use), fields = {
            addView(box(search))
            addView(results, lp(MATCH, WRAP).apply { topMargin = ctx.dp(8) })
        }) { showError ->
            val p = chosen ?: run { showError(getString(R.string.fl_choose_product)); return@formModal }
            vm.setPicture(p.id, f.key) { done(it, showError, R.string.fl_picture_set) }
        }
        load()
    }

    private fun askCamera() {
        val ctx = requireContext()
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launchCamera()
        else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun launchCamera() {
        val ctx = requireContext()
        try {
            val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
            val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
            if (!file.exists() && !file.createNewFile()) {
                Toast.makeText(ctx, R.string.fl_no_camera, Toast.LENGTH_LONG).show()
                return
            }
            cameraFile = file
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
            takePicture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, R.string.fl_no_camera, Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            Toast.makeText(ctx, R.string.fl_no_camera, Toast.LENGTH_LONG).show()
        }
    }

    private fun canSubmit(f: ShopFileDto) = f.kind == "IMAGE" && (f.reviewStatus == "DRAFT" || f.reviewStatus == "REJECTED")

    private fun rowBadge(f: ShopFileDto): Pair<String, Pair<Int, Int>> = when (f.reviewStatus) {
        "DRAFT" -> getString(R.string.fl_status_draft) to pendingColors()
        "PENDING" -> getString(R.string.fl_status_pending) to pendingColors()
        "REJECTED" -> getString(R.string.fl_status_rejected) to refusedColors()
        else -> if (f.usedBy > 0) getString(R.string.fl_used_n, f.usedBy) to doneColors()
            else getString(R.string.fl_idle) to neutralColors()
    }

    private fun reviewLabel(f: ShopFileDto): String = when (f.reviewStatus) {
        "DRAFT" -> getString(R.string.fl_status_draft)
        "PENDING" -> getString(R.string.fl_status_pending)
        "REJECTED" -> getString(R.string.fl_status_rejected)
        else -> getString(R.string.fl_status_approved)
    }

    private fun submit(f: ShopFileDto) {
        vm.submit(f.key) { done(it, null, R.string.fl_uploaded_pending) }
    }

    private fun upload(uri: Uri, forcedType: String? = null) {
        val ctx = requireContext()
        Toast.makeText(ctx, R.string.fl_uploading, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val msg: Int? = withContext(Dispatchers.IO) {
                val cr = ctx.contentResolver
                val type = forcedType ?: cr.getType(uri)
                if (type != "image/jpeg" && type != "image/png") return@withContext R.string.fl_bad_type
                val max = FileRepository.IMAGE_MAX
                val name = runCatching {
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: uri.lastPathSegment ?: "file"
                val bytes = runCatching {
                    cr.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > max) return@runCatching null
                        }
                        out.toByteArray()
                    }
                }.getOrNull() ?: return@withContext R.string.fl_too_large
                when (val r = vm.uploadNow(name, type, bytes)) {
                    is ApiResult.Failure -> r.messageRes()
                    else -> R.string.fl_uploaded_done
                }
            }
            if (view != null && msg != null) Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        }
    }

    /** Opens (or shares) a copy of the file: PDFs are not public, so the app fetches it with the shop's sign-in. */
    private fun open(f: ShopFileDto, share: Boolean) {
        val ctx = requireContext()
        Toast.makeText(ctx, R.string.fl_fetching, Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val r = vm.content(f.key)
            if (view == null) return@launch
            if (r is ApiResult.Failure) { Toast.makeText(ctx, r.messageRes(), Toast.LENGTH_LONG).show(); return@launch }
            val bytes = (r as ApiResult.Success).data
            val file = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "shared").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val safe = f.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { f.key }
                File(dir, safe).apply { writeBytes(bytes) }
            }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
            val intent = if (share) Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = f.contentType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, getString(R.string.fl_share)) else Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, f.contentType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(ctx, R.string.fl_no_app, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun size(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

@HiltViewModel
class FilesViewModel @Inject constructor(
    private val saved: SavedStateHandle,
    private val repo: FileRepository,
    private val products: ProductRepository,
) : ViewModel() {
    data class State(val filter: Int, val query: String, val summary: FilesSummaryDto, val files: List<ShopFileDto>, val drafts: Int, val pending: Int, val loading: Boolean)

    private val filter = saved.getStateFlow(KEY_FILTER, 0)
    val query: StateFlow<String> = saved.getStateFlow(KEY_QUERY, "")
    val sync: StateFlow<SyncStatus> = repo.files.status

    val state: StateFlow<State> = combine(filter, query, repo.summary.value, repo.files.value, repo.files.status) { f, q, summary, files, st ->
        val s = q.trim()
        val shown = files.filter { x ->
            when (f) {
                1 -> x.kind == "IMAGE"
                2 -> x.usedBy == 0
                3 -> x.kind == "IMAGE" && x.reviewStatus == "DRAFT"
                4 -> x.kind == "IMAGE" && x.reviewStatus == "PENDING"
                else -> true
            } && (s.isEmpty() || x.name.contains(s, true))
        }
        val drafts = files.count { it.kind == "IMAGE" && it.reviewStatus == "DRAFT" }
        val pending = files.count { it.kind == "IMAGE" && it.reviewStatus == "PENDING" }
        State(f, q, summary, shown, drafts, pending, st.loading)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, State(0, "", FilesSummaryDto(), emptyList(), 0, 0, true))

    init {
        repo.summary.ensure()
        repo.files.ensure()
    }

    fun retry() { repo.summary.refresh(); repo.files.refresh() }
    fun setFilter(i: Int) { saved[KEY_FILTER] = i }
    fun setQuery(q: String) { saved[KEY_QUERY] = q }

    private fun run(call: suspend () -> ApiResult<*>, done: (ApiResult<*>) -> Unit) { viewModelScope.launch { done(call()) } }

    fun submit(key: String, done: (ApiResult<*>) -> Unit) = run({ repo.submit(key) }, done)
    fun rename(key: String, name: String, done: (ApiResult<*>) -> Unit) = run({ repo.rename(key, name) }, done)
    fun delete(key: String, done: (ApiResult<*>) -> Unit) = run({ repo.delete(key) }, done)
    fun setPicture(productId: Long, key: String, done: (ApiResult<*>) -> Unit) = run({ repo.setPicture(productId, key) }, done)
    fun removePicture(productId: Long, done: (ApiResult<*>) -> Unit) = run({ repo.removePicture(productId) }, done)
    fun removeOnePicture(productId: Long, key: String, done: (ApiResult<*>) -> Unit) = run({ repo.removeOnePicture(productId, key) }, done)

    suspend fun uploadNow(name: String, type: String, bytes: ByteArray): ApiResult<*> = repo.upload(name, type, bytes)
    suspend fun products(key: String) = repo.products(key)
    suspend fun content(key: String) = repo.content(key)

    /** Listings matching [q] (newest first, 30 at most); or the reason they could not load. */
    suspend fun searchProducts(q: String): Pair<List<ShopProduct>?, Int?> {
        val l = products.approvedListings(null, null, q, ListingSort.LATEST, false, ListingFilter(), 1, 30)
        val list = l.data?.page?.items?.map { it.product }
        return list to (if (list == null) l.failure?.messageRes() else null)
    }

    private companion object {
        const val KEY_FILTER = "filter"
        const val KEY_QUERY = "query"
    }
}

/**
 * [ActivityResultContracts.TakePicture] does not grant the camera write access to a FileProvider URI.
 * Without that (and without a camera app at all) the launch throws and the process dies.
 */
private class CaptureToFile : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent {
        val intent = super.createIntent(context, input)
        val flags = Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION
        intent.addFlags(flags)
        intent.clipData = ClipData.newUri(context.contentResolver, "photo", input)
        context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).forEach { ri ->
            context.grantUriPermission(ri.activityInfo.packageName, input, flags)
        }
        return intent
    }
}
