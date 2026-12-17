package com.example.textreader

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    // ───────── 뷰 ─────────
    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var searchBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var homeView: LinearLayout
    private lateinit var folderHeaderBar: LinearLayout
    private lateinit var tvCurrentFolder: TextView
    private lateinit var viewerView: LinearLayout
    private lateinit var tvViewerTitle: TextView
    private lateinit var settingsView: LinearLayout

    private lateinit var btnHome: TextView
    private lateinit var btnFile: TextView
    private lateinit var btnSearch: TextView
    private lateinit var btnBack: TextView
    private lateinit var btnSettings: TextView

    private lateinit var btnDelete: TextView
    private lateinit var btnDeleteAll: TextView

    private lateinit var etSearchQuery: EditText
    private lateinit var tvSearchCount: TextView
    private lateinit var btnGoMatch: TextView
    private lateinit var btnCloseSearch: TextView

    private lateinit var lvFiles: ListView
    private lateinit var tvEmptyHome: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var tvContent: TextView
    private lateinit var tvPageInfo: TextView

    private lateinit var viewerBottomBar: LinearLayout
    private lateinit var btnAudioLink: TextView
    private lateinit var btnAbRepeat: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnRewind: TextView
    private lateinit var btnForward: TextView
    private lateinit var tvAbStatus: TextView
    private lateinit var tvAudioTime: TextView
    private lateinit var seekBar: SeekBar

    private lateinit var btnSaveSettings: TextView
    private lateinit var etBoxHeight: EditText
    private lateinit var etBtnTextSize: EditText
    private lateinit var etListTextSize: EditText
    private lateinit var etListSpacing: EditText
    private lateinit var etBodyTextSize: EditText
    private lateinit var etBodySpacing: EditText
    private lateinit var etParaGap: EditText
    private lateinit var etPageTextSize: EditText
    private lateinit var etRewindSeconds: EditText
    private lateinit var etForwardSeconds: EditText

    // ───────── 데이터 ─────────
    private val bookList = mutableListOf<BookItem>()
    private val folderFiles = mutableListOf<BookItem>()
    private val displayedList = mutableListOf<BookItem>()
    private lateinit var fileAdapter: ArrayAdapter<BookItem>

    private var openedFolderItem: BookItem? = null
    private var folderLoadToken = 0

    // 목록 선택 상태 (○ -> ◉)
    private val selectedUris = mutableSetOf<String>()

    private var currentScreen = "HOME"
    private var previousScreenBeforeSettings = "HOME"

    private var fullText = ""
    private var currentUriString = ""
    private var currentCharOffset = 0

    // 상세페이지 내 검색
    private val matchOffsets = mutableListOf<Int>()
    private var currentMatchIdx = -1
    private var lastSearchQuery = ""

    // 설정 값
    private var boxHeightDp = 40f
    private var btnTextSizeSp = 15f
    private var listTextSizeSp = 17f
    private var listSpacingDp = 4f
    private var bodyTextSizeSp = 20f
    private var bodySpacing = 1.35f
    private var pageTextSizeSp = 14f
    private var rewindSeconds = 10
    private var forwardSeconds = 10
    private var paragraphGap = 1.0f

    private var blankStarts = IntArray(0)
    private var blankEnds = IntArray(0)

    // 키보드 단축키
    private val keyCodes = IntArray(4)
    private val tempKeyCodes = IntArray(4)
    private val keyPrefNames = arrayOf("key_play", "key_rewind", "key_forward", "key_ab_repeat")
    private val keyActionLabels = arrayOf(
        "▶  재생 / 일시정지",
        "⏮  뒤로 건너뛰기",
        "⏭  앞으로 건너뛰기",
        "↹  구간 반복"
    )
    private var capturingKeyIndex = -1
    private lateinit var keyMapContainer: LinearLayout
    private lateinit var keyMapBtns: Array<TextView>

    private val uiHandler = Handler(Looper.getMainLooper())
    private var loadToken = 0
    private var restoreToken = 0
    private var isRestoring = false
    private val saveRunnable = Runnable { saveCurrentState() }

    private val prefs by lazy { getSharedPreferences("TextReaderPrefs", Context.MODE_PRIVATE) }
    private lateinit var audioController: AudioController

    // ───────── 런처 ─────────
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val audioPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            audioController.onAudioPicked(it)
        }
    }

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }

            val name = TextFileManager.getFileName(contentResolver, it)
            val uriStr = it.toString()
            if (bookList.none { item -> item.uri == uriStr }) {
                bookList.add(0, BookItem(uriStr, name, isFolder = false))
                saveBookList()
            } else {
                Toast.makeText(this, "이미 목록에 있는 파일입니다.", Toast.LENGTH_SHORT).show()
            }
            openedFolderItem = null
            selectedUris.clear()
            switchScreen("HOME")
        }
    }

    private val openFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }

            val name = TextFileManager.getFolderName(contentResolver, it)
            val uriStr = it.toString()
            if (bookList.none { item -> item.uri == uriStr }) {
                bookList.add(0, BookItem(uriStr, name, isFolder = true))
                saveBookList()
            } else {
                Toast.makeText(this, "이미 목록에 있는 폴더입니다.", Toast.LENGTH_SHORT).show()
            }
            openedFolderItem = null
            selectedUris.clear()
            switchScreen("HOME")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupSystemBars()

        bindViews()
        tvContent.setTextIsSelectable(true)
        tvContent.highlightColor = Color.TRANSPARENT

        audioController = AudioController(
            context = this,
            prefs = prefs,
            views = AudioController.Views(
                viewerBottomBar = viewerBottomBar,
                btnAudioLink = btnAudioLink,
                btnAbRepeat = btnAbRepeat,
                btnPlayPause = btnPlayPause,
                btnRewind = btnRewind,
                btnForward = btnForward,
                tvAbStatus = tvAbStatus,
                tvAudioTime = tvAudioTime,
                seekBar = seekBar
            ),
            onPickAudioRequested = { audioPickerLauncher.launch(arrayOf("audio/*")) },
            onRequestNotificationPermission = {
                try {
                    notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                } catch (_: Exception) { }
            }
        )
        audioController.init()

        buildKeyMapRows()
        setupImeInsets()
        applyButtonBorders()
        loadSavedPreferences()
        audioController.updateSeekSeconds(rewindSeconds, forwardSeconds)
        applyAllSizes()
        setupFileList()
        setupListeners()
        setupBackNavigation()
        fillSettingsInputs()

        val savedScreen = prefs.getString("last_screen", "HOME") ?: "HOME"
        val savedUri = prefs.getString("last_uri", "") ?: ""
        val savedFolderUri = prefs.getString("last_folder_uri", "") ?: ""
        val savedFolder = if (savedFolderUri.isNotEmpty()) {
            bookList.find { it.isFolder && it.uri == savedFolderUri }
        } else {
            null
        }

        if (savedScreen == "VIEWER" && savedUri.isNotEmpty()) {
            if (savedFolder != null) {
                openedFolderItem = savedFolder
                tvCurrentFolder.text = "[폴더] ${savedFolder.name}"
                refreshOpenedFolderInBackground(savedFolder)
            }
            switchScreen("HOME")
            openBook(savedUri)
        } else if (savedFolder != null) {
            openedFolderItem = savedFolder
            switchScreen("HOME")
            openFolder(savedFolder)
        } else {
            switchScreen("HOME")
        }
    }

    // ───────── 스타일 & 흑백 팝업 공통 ─────────
    private fun createBoxDrawable(bold: Boolean = false): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.WHITE)
            setStroke(dpToPx(if (bold) 3f else 1.5f), Color.BLACK)
            cornerRadius = dpToPx(8f).toFloat()
        }
    }

    /** E-ink 흑백 리더기용: 순수 흰 배경 + 검은 테두리 + 그림자/어두운 배경 없음 */
    private fun createBwDialog(contentView: View): Dialog {
        contentView.background = createBoxDrawable()
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(contentView)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0f)
            val widthPx = (resources.displayMetrics.widthPixels * 0.90f).toInt()
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        return dialog
    }

    private fun createPopupButton(label: String): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(Color.BLACK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = createBoxDrawable()
            setPadding(dpToPx(14f), 0, dpToPx(14f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(maxOf(40f, boxHeightDp))
            )
        }
    }

    private fun updateBoxStyle(btn: TextView, active: Boolean) {
        btn.background = createBoxDrawable(bold = active)
        btn.setTextColor(Color.BLACK)
    }

    private fun updateTopBarButtonStyles() {
        updateBoxStyle(btnHome, currentScreen == "HOME")
        updateBoxStyle(btnFile, false)
        updateBoxStyle(btnSearch, currentScreen == "VIEWER" && searchBar.visibility == View.VISIBLE)
        updateBoxStyle(btnBack, false)
        updateBoxStyle(btnSettings, currentScreen == "SETTINGS")
    }

    private fun applyButtonBorders() {
        val boxViews = listOf<View>(
            btnHome, btnFile, btnSearch, btnBack, btnSettings,
            etSearchQuery, btnGoMatch, btnCloseSearch,
            btnSaveSettings,
            btnDelete, btnDeleteAll,
            etBoxHeight, etBtnTextSize, etListTextSize, etListSpacing,
            etBodyTextSize, etBodySpacing, etParaGap, etPageTextSize,
            etRewindSeconds, etForwardSeconds
        )
        for (v in boxViews) {
            v.background = createBoxDrawable()
        }
        val inputs = listOf(
            etSearchQuery, etBoxHeight, etBtnTextSize, etListTextSize,
            etListSpacing, etBodyTextSize, etBodySpacing, etParaGap, etPageTextSize,
            etRewindSeconds, etForwardSeconds
        )
        for (e in inputs) {
            e.setPadding(dpToPx(10f), 0, dpToPx(10f), 0)
        }
        etSearchQuery.gravity = Gravity.CENTER_VERTICAL or Gravity.START
    }

    private fun setupImeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
    }

    private fun bindViews() {
        rootLayout = findViewById(R.id.rootLayout)
        topBar = findViewById(R.id.topBar)
        searchBar = findViewById(R.id.searchBar)
        bottomBar = findViewById(R.id.bottomBar)
        homeView = findViewById(R.id.homeView)
        folderHeaderBar = findViewById(R.id.folderHeaderBar)
        tvCurrentFolder = findViewById(R.id.tvCurrentFolder)
        viewerView = findViewById(R.id.viewerView)
        tvViewerTitle = findViewById(R.id.tvViewerTitle)
        settingsView = findViewById(R.id.settingsView)

        btnHome = findViewById(R.id.btnHome)
        btnFile = findViewById(R.id.btnFile)
        btnSearch = findViewById(R.id.btnSearch)
        btnBack = findViewById(R.id.btnBack)
        btnSettings = findViewById(R.id.btnSettings)

        btnDelete = findViewById(R.id.btnDelete)
        btnDeleteAll = findViewById(R.id.btnDeleteAll)

        etSearchQuery = findViewById(R.id.etSearchQuery)
        tvSearchCount = findViewById(R.id.tvSearchCount)
        btnGoMatch = findViewById(R.id.btnGoMatch)
        btnCloseSearch = findViewById(R.id.btnCloseSearch)

        lvFiles = findViewById(R.id.lvFiles)
        tvEmptyHome = findViewById(R.id.tvEmptyHome)
        scrollView = findViewById(R.id.scrollView)
        tvContent = findViewById(R.id.tvContent)
        tvPageInfo = findViewById(R.id.tvPageInfo)
        viewerBottomBar = findViewById(R.id.viewerBottomBar)
        btnAudioLink = findViewById(R.id.btnAudioLink)
        btnAbRepeat = findViewById(R.id.btnAbRepeat)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnRewind = findViewById(R.id.btnRewind)
        btnForward = findViewById(R.id.btnForward)
        tvAbStatus = findViewById(R.id.tvAbStatus)
        tvAudioTime = findViewById(R.id.tvAudioTime)
        seekBar = findViewById(R.id.seekBar)

        btnSaveSettings = findViewById(R.id.btnSaveSettings)
        etBoxHeight = findViewById(R.id.etBoxHeight)
        etBtnTextSize = findViewById(R.id.etBtnTextSize)
        etListTextSize = findViewById(R.id.etListTextSize)
        etListSpacing = findViewById(R.id.etListSpacing)
        etBodyTextSize = findViewById(R.id.etBodyTextSize)
        etBodySpacing = findViewById(R.id.etBodySpacing)
        etParaGap = findViewById(R.id.etParaGap)
        keyMapContainer = findViewById(R.id.keyMapContainer)
        etPageTextSize = findViewById(R.id.etPageTextSize)
        etRewindSeconds = findViewById(R.id.etRewindSeconds)
        etForwardSeconds = findViewById(R.id.etForwardSeconds)
    }

    // ───────── 목록 (메인 목록 & 폴더 내부 목록 공용) ─────────
    private class RowHolder(val tvMark: TextView, val tvTitle: TextView)

    private fun setupFileList() {
        fileAdapter = object : ArrayAdapter<BookItem>(this, 0, displayedList) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row: LinearLayout
                val holder: RowHolder
                if (convertView is LinearLayout && convertView.tag is RowHolder) {
                    row = convertView
                    holder = convertView.tag as RowHolder
                } else {
                    val tvMark = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        gravity = Gravity.CENTER
                    }
                    val tvTitle = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        layoutParams = LinearLayout.LayoutParams(
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                        )
                    }
                    row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundColor(Color.WHITE)
                        addView(tvMark)
                        addView(tvTitle)
                    }
                    holder = RowHolder(tvMark, tvTitle)
                    row.tag = holder
                }

                val item = getItem(position)!!
                val padV = dpToPx(listTextSizeSp * 0.6f)
                val padH = dpToPx(8f)

                holder.tvMark.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)
                holder.tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, listTextSizeSp)

                holder.tvMark.visibility = View.VISIBLE
                holder.tvMark.text = if (selectedUris.contains(item.uri)) "◉" else "○"
                holder.tvMark.setPadding(padH + dpToPx(10f), padV, dpToPx(8f), padV)
                holder.tvTitle.setPadding(0, padV, padH, padV)

                val displayText = if (item.isFolder) {
                    "[폴더] ${item.name}"
                } else {
                    val savedOffset = prefs.getInt("offset_${item.uri}", 0)
                    val statusText = if (savedOffset > 0) " (읽는 중)" else ""
                    "${item.name}$statusText"
                }
                holder.tvTitle.text = displayText

                holder.tvMark.setOnClickListener {
                    if (!selectedUris.add(item.uri)) selectedUris.remove(item.uri)
                    fileAdapter.notifyDataSetChanged()
                }

                holder.tvTitle.setOnClickListener {
                    if (item.isFolder) {
                        openFolder(item)
                    } else {
                        openBook(item.uri, knownName = item.name)
                    }
                }

                return row
            }
        }
        lvFiles.adapter = fileAdapter
        refreshFileListUI()
    }

    private fun openFolder(folder: BookItem) {
        openedFolderItem = folder
        selectedUris.clear()
        tvCurrentFolder.text = "[폴더] ${folder.name}"
        folderHeaderBar.visibility = View.VISIBLE

        val myToken = ++folderLoadToken
        folderFiles.clear()
        refreshFileListUI()
        tvEmptyHome.text = "폴더를 불러오는 중..."
        tvEmptyHome.visibility = View.VISIBLE

        val excluded = getHiddenUrisForFolder(folder.uri)
        Thread {
            val files = TextFileManager.listTxtFilesInFolder(contentResolver, folder.uri, excluded)
            runOnUiThread {
                if (isFinishing || isDestroyed || myToken != folderLoadToken) return@runOnUiThread
                if (openedFolderItem?.uri != folder.uri) return@runOnUiThread
                folderFiles.clear()
                folderFiles.addAll(files)
                refreshFileListUI()
            }
        }.start()
    }

    /** 앱 시작 시 상세페이지 뒤쪽의 폴더 파일 목록도 백그라운드에서 최신 상태로 갱신 */
    private fun refreshOpenedFolderInBackground(folder: BookItem) {
        val myToken = ++folderLoadToken
        val excluded = getHiddenUrisForFolder(folder.uri)
        Thread {
            val files = TextFileManager.listTxtFilesInFolder(contentResolver, folder.uri, excluded)
            runOnUiThread {
                if (isFinishing || isDestroyed || myToken != folderLoadToken) return@runOnUiThread
                if (openedFolderItem?.uri != folder.uri) return@runOnUiThread
                folderFiles.clear()
                folderFiles.addAll(files)
                if (currentScreen == "HOME") {
                    refreshFileListUI()
                }
            }
        }.start()
    }

    private fun closeFolderView() {
        folderLoadToken++
        openedFolderItem = null
        folderFiles.clear()
        selectedUris.clear()
        folderHeaderBar.visibility = View.GONE
        refreshFileListUI()
        saveCurrentState()
    }

    private fun getHiddenUrisForFolder(folderUri: String): Set<String> {
        val raw = prefs.getString("hidden_folder_$folderUri", "") ?: ""
        if (raw.isEmpty()) return emptySet()
        val set = HashSet<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) set.add(arr.getString(i))
        } catch (_: Exception) { }
        return set
    }

    private fun addHiddenUrisForFolder(folderUri: String, urisToHide: Set<String>) {
        val merged = getHiddenUrisForFolder(folderUri).toMutableSet()
        merged.addAll(urisToHide)
        val arr = JSONArray()
        for (u in merged) arr.put(u)
        prefs.edit().putString("hidden_folder_$folderUri", arr.toString()).apply()
    }

    private fun deleteSelected() {
        if (selectedUris.isEmpty()) {
            Toast.makeText(this, "삭제할 항목 앞의 ○를 먼저 선택하세요.", Toast.LENGTH_SHORT).show()
            return
        }
        val folder = openedFolderItem
        if (folder != null) {
            removeFolderFilesFromList(folder, selectedUris.toSet())
        } else {
            removeBooks(selectedUris.toSet())
        }
    }

    private fun confirmDeleteAll() {
        val folder = openedFolderItem
        val targetCount = if (folder != null) folderFiles.size else bookList.size
        if (targetCount == 0) {
            Toast.makeText(this, "삭제할 항목이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(18f), dpToPx(18f), dpToPx(18f), dpToPx(16f))
        }

        val tvMessage = TextView(this).apply {
            text = "목록의 항목 ${targetCount}개를 모두 삭제할까요?\n(원본 파일과 폴더는 지워지지 않습니다)"
            setTextColor(Color.BLACK)
            textSize = 16f
            setPadding(0, 0, 0, dpToPx(16f))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val btnCancel = createPopupButton("취소").apply {
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(maxOf(40f, boxHeightDp)), 1f)
                .apply { marginEnd = dpToPx(6f) }
        }

        val btnConfirm = createPopupButton("전체삭제").apply {
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(maxOf(40f, boxHeightDp)), 1f)
                .apply { marginStart = dpToPx(6f) }
        }

        btnRow.addView(btnCancel)
        btnRow.addView(btnConfirm)
        container.addView(tvMessage)
        container.addView(btnRow)

        val dialog = createBwDialog(container)
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnConfirm.setOnClickListener {
            dialog.dismiss()
            if (folder != null) {
                removeFolderFilesFromList(folder, folderFiles.map { it.uri }.toSet())
            } else {
                removeBooks(bookList.map { it.uri }.toSet())
            }
        }
        dialog.show()
    }

    private fun removeFolderFilesFromList(folder: BookItem, uris: Set<String>) {
        loadToken++
        audioController.onBooksRemoved(uris)
        addHiddenUrisForFolder(folder.uri, uris)

        val editor = prefs.edit()
        for (u in uris) {
            editor.remove("audio_$u")
            editor.remove("audiopos_$u")
            editor.remove("offset_$u")
            if (prefs.getString("last_uri", "") == u) editor.remove("last_uri")
        }
        editor.apply()

        folderFiles.removeAll { it.uri in uris }
        if (currentUriString in uris) {
            currentUriString = ""
            fullText = ""
            currentCharOffset = 0
            tvContent.text = ""
            tvViewerTitle.text = ""
            audioController.onActiveBookCleared()
        }
        selectedUris.clear()
        refreshFileListUI()
    }

    private fun removeBooks(uris: Set<String>) {
        loadToken++
        audioController.onBooksRemoved(uris)
        val editor = prefs.edit()
        for (u in uris) {
            editor.remove("audio_$u")
            editor.remove("audiopos_$u")
            editor.remove("hidden_folder_$u")
            try {
                contentResolver.releasePersistableUriPermission(
                    Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) { }
            editor.remove("offset_$u")
            if (prefs.getString("last_uri", "") == u) editor.remove("last_uri")
            if (prefs.getString("last_folder_uri", "") == u) editor.remove("last_folder_uri")
        }
        editor.apply()

        bookList.removeAll { it.uri in uris }
        if (currentUriString in uris) {
            currentUriString = ""
            fullText = ""
            currentCharOffset = 0
            tvContent.text = ""
            tvViewerTitle.text = ""
            audioController.onActiveBookCleared()
        }
        if (openedFolderItem?.uri in uris) {
            openedFolderItem = null
            folderFiles.clear()
        }
        saveBookList()
        selectedUris.clear()
        refreshFileListUI()
    }

    // ───────── 리스너 & 상단 [←뒤로] / [검색] ─────────
    @SuppressLint("ClickableViewAccessibility")
    private fun setupListeners() {
        btnHome.setOnClickListener {
            hideSearchBar()
            saveCurrentState()
            openedFolderItem = null
            folderFiles.clear()
            selectedUris.clear()
            switchScreen("HOME")
        }

        btnFile.setOnClickListener {
            hideSearchBar()
            showAddFileOrFolderDialog()
        }

        btnSearch.setOnClickListener {
            handleSearchButtonClick()
        }

        btnBack.setOnClickListener {
            handleTopBackButtonClick()
        }

        btnSettings.setOnClickListener {
            hideSearchBar()
            if (currentScreen != "SETTINGS") {
                previousScreenBeforeSettings = currentScreen
            }
            fillSettingsInputs()
            switchScreen("SETTINGS")
        }

        btnDelete.setOnClickListener { deleteSelected() }
        btnDeleteAll.setOnClickListener { confirmDeleteAll() }

        etSearchQuery.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                performSearch()
                true
            } else {
                false
            }
        }

        btnGoMatch.setOnClickListener {
            val query = TextFileManager.normalizeQuery(etSearchQuery.text.toString())
            if (query.isEmpty()) {
                Toast.makeText(this, "검색어를 입력하세요.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (query != lastSearchQuery || matchOffsets.isEmpty()) {
                performSearch()
            }
            if (matchOffsets.isNotEmpty()) {
                currentMatchIdx = (currentMatchIdx + 1) % matchOffsets.size
                tvSearchCount.text = "${currentMatchIdx + 1}/${matchOffsets.size}"
                scrollToOffset(matchOffsets[currentMatchIdx])
                hideKeyboard()
            }
        }

        btnCloseSearch.setOnClickListener { hideSearchBar() }
        btnSaveSettings.setOnClickListener { saveSettings() }

        scrollView.viewTreeObserver.addOnScrollChangedListener {
            if (currentScreen == "VIEWER" && fullText.isNotEmpty() && !isRestoring) {
                updatePageInfoOnScroll()
            }
        }
    }

    private fun handleTopBackButtonClick() {
        when {
            searchBar.visibility == View.VISIBLE -> hideSearchBar()
            currentScreen == "SETTINGS" -> {
                val target = if (previousScreenBeforeSettings == "VIEWER" && fullText.isNotEmpty()) {
                    "VIEWER"
                } else {
                    "HOME"
                }
                switchScreen(target)
            }
            currentScreen == "VIEWER" -> {
                saveCurrentState()
                switchScreen("HOME")
            }
            currentScreen == "HOME" && openedFolderItem != null -> {
                closeFolderView()
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    searchBar.visibility == View.VISIBLE -> hideSearchBar()
                    currentScreen == "SETTINGS" -> {
                        val target = if (previousScreenBeforeSettings == "VIEWER" && fullText.isNotEmpty()) {
                            "VIEWER"
                        } else {
                            "HOME"
                        }
                        switchScreen(target)
                    }
                    currentScreen == "VIEWER" -> {
                        saveCurrentState()
                        switchScreen("HOME")
                    }
                    currentScreen == "HOME" && openedFolderItem != null -> {
                        closeFolderView()
                    }
                    else -> {
                        saveCurrentState()
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    private fun showAddFileOrFolderDialog() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(18f), dpToPx(16f), dpToPx(18f), dpToPx(16f))
        }

        val tvTitle = TextView(this).apply {
            text = "추가할 항목 선택"
            setTextColor(Color.BLACK)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dpToPx(12f))
        }

        val btnAddFile = createPopupButton("파일 추가 (TXT)").apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dpToPx(8f)
        }
        val btnAddFolder = createPopupButton("폴더 추가").apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dpToPx(8f)
        }
        val btnCancel = createPopupButton("취소")

        container.addView(tvTitle)
        container.addView(btnAddFile)
        container.addView(btnAddFolder)
        container.addView(btnCancel)

        val dialog = createBwDialog(container)
        btnAddFile.setOnClickListener {
            dialog.dismiss()
            openDocumentLauncher.launch(arrayOf("text/plain", "text/*"))
        }
        btnAddFolder.setOnClickListener {
            dialog.dismiss()
            openFolderLauncher.launch(null)
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    /** 검색 모드 2가지: (1) 상세페이지 내 검색 (2) 폴더 선택 상태에서 폴더 내 전체 TXT 검색 */
    private fun handleSearchButtonClick() {
        if (currentScreen == "VIEWER") {
            if (fullText.isEmpty()) {
                Toast.makeText(this, "먼저 파일을 열어주세요.", Toast.LENGTH_SHORT).show()
            } else {
                searchBar.visibility = View.VISIBLE
                updateTopBarButtonStyles()
                etSearchQuery.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(etSearchQuery, InputMethodManager.SHOW_IMPLICIT)
            }
            return
        }

        if (currentScreen != "HOME") {
            Toast.makeText(this, "상세페이지 또는 폴더를 선택한 상태에서 검색할 수 있습니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val currentFolder = openedFolderItem
        if (currentFolder != null) {
            showFolderSearchDialog(currentFolder)
            return
        }

        val selectedItems = bookList.filter { it.uri in selectedUris }
        val selectedFolders = selectedItems.filter { it.isFolder }
        val hasSelectedFiles = selectedItems.any { !it.isFolder }

        when {
            selectedFolders.size == 1 && !hasSelectedFiles -> {
                showFolderSearchDialog(selectedFolders[0])
            }
            selectedFolders.size > 1 -> {
                Toast.makeText(this, "검색할 폴더를 1개만 선택하세요.", Toast.LENGTH_SHORT).show()
            }
            else -> {
                Toast.makeText(this, "폴더를 선택하거나 파일을 연 상태에서 검색하세요.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showFolderSearchDialog(folder: BookItem) {
        var searchCancelled = false
        var searchJobId = 0
        val results = ArrayList<FolderSearchResult>()
        val excluded = getHiddenUrisForFolder(folder.uri)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(14f), dpToPx(14f), dpToPx(14f), dpToPx(12f))
        }

        val tvTitle = TextView(this).apply {
            text = "폴더 검색: ${folder.name}"
            setTextColor(Color.BLACK)
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dpToPx(10f))
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val etPopupQuery = EditText(this).apply {
            hint = "검색어 입력"
            setHintTextColor(Color.BLACK)
            setTextColor(Color.BLACK)
            textSize = 15f
            isSingleLine = true
            maxLines = 1
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = createBoxDrawable()
            setPadding(dpToPx(10f), 0, dpToPx(10f), 0)
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            layoutParams = LinearLayout.LayoutParams(0, dpToPx(42f), 1f)
        }

        val btnDoSearch = TextView(this).apply {
            text = "검색"
            setTextColor(Color.BLACK)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = createBoxDrawable()
            setPadding(dpToPx(14f), 0, dpToPx(14f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(42f)
            ).apply { marginStart = dpToPx(6f) }
        }

        val btnClosePopup = TextView(this).apply {
            text = "닫기"
            setTextColor(Color.BLACK)
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = createBoxDrawable()
            setPadding(dpToPx(12f), 0, dpToPx(12f), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(42f)
            ).apply { marginStart = dpToPx(6f) }
        }

        inputRow.addView(etPopupQuery)
        inputRow.addView(btnDoSearch)
        inputRow.addView(btnClosePopup)

        val tvStatus = TextView(this).apply {
            text = "검색어를 입력하고 검색을 누르세요."
            setTextColor(Color.BLACK)
            textSize = 13f
            setPadding(0, dpToPx(8f), 0, dpToPx(6f))
        }

        val listTopDivider = View(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1f)
            )
        }

        val listHeightPx = (resources.displayMetrics.heightPixels * 0.45f).toInt()
            .coerceIn(dpToPx(180f), dpToPx(420f))

        val lvResults = ListView(this).apply {
            setBackgroundColor(Color.WHITE)
            setDivider(
                GradientDrawable().apply {
                    setColor(Color.BLACK)
                    setSize(0, dpToPx(1f))
                }
            )
            dividerHeight = dpToPx(1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, listHeightPx
            )
        }

        class ResultHolder(val tvName: TextView, val tvSnippet: TextView)

        val resultAdapter = object : ArrayAdapter<FolderSearchResult>(this, 0, results) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row: LinearLayout
                val holder: ResultHolder
                if (convertView is LinearLayout && convertView.tag is ResultHolder) {
                    row = convertView
                    holder = convertView.tag as ResultHolder
                } else {
                    val tvName = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                    }
                    val tvSnippet = TextView(context).apply {
                        setTextColor(Color.BLACK)
                        textSize = 13.5f
                        setPadding(0, dpToPx(3f), 0, 0)
                    }
                    row = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundColor(Color.WHITE)
                        setPadding(dpToPx(4f), dpToPx(10f), dpToPx(4f), dpToPx(10f))
                        addView(tvName)
                        addView(tvSnippet)
                    }
                    holder = ResultHolder(tvName, tvSnippet)
                    row.tag = holder
                }

                val item = getItem(position)!!
                holder.tvName.text = item.fileName

                val sp = SpannableString(item.snippet)
                val end = (item.matchStartInSnippet + item.matchLengthInSnippet).coerceAtMost(sp.length)
                if (item.matchStartInSnippet in 0 until end) {
                    sp.setSpan(
                        StyleSpan(Typeface.BOLD),
                        item.matchStartInSnippet,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    sp.setSpan(
                        UnderlineSpan(),
                        item.matchStartInSnippet,
                        end,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                holder.tvSnippet.text = sp
                return row
            }
        }
        lvResults.adapter = resultAdapter

        container.addView(tvTitle)
        container.addView(inputRow)
        container.addView(tvStatus)
        container.addView(listTopDivider)
        container.addView(lvResults)

        val dialog = createBwDialog(container)

        dialog.setOnDismissListener {
            searchCancelled = true
        }

        btnClosePopup.setOnClickListener {
            dialog.dismiss()
        }

        val startFolderSearch = {
            val query = TextFileManager.normalizeQuery(etPopupQuery.text.toString())
            if (query.isEmpty()) {
                Toast.makeText(this, "검색어를 입력하세요.", Toast.LENGTH_SHORT).show()
            } else {
                val myJob = ++searchJobId
                searchCancelled = false
                results.clear()
                resultAdapter.notifyDataSetChanged()
                tvStatus.text = "검색 준비 중..."

                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(etPopupQuery.windowToken, 0)

                Thread {
                    TextFileManager.searchInFolder(
                        contentResolver = contentResolver,
                        treeUriStr = folder.uri,
                        rawQuery = query,
                        excludedUris = excluded,
                        isCancelled = { searchCancelled || myJob != searchJobId || isFinishing || isDestroyed },
                        onProgress = { done, total ->
                            runOnUiThread {
                                if (!searchCancelled && myJob == searchJobId && dialog.isShowing) {
                                    tvStatus.text = "검색 중... ($done / $total 파일)"
                                }
                            }
                        },
                        onComplete = { found, totalFiles, truncated ->
                            runOnUiThread {
                                if (searchCancelled || myJob != searchJobId || !dialog.isShowing) return@runOnUiThread
                                results.clear()
                                results.addAll(found)
                                resultAdapter.notifyDataSetChanged()
                                tvStatus.text = when {
                                    totalFiles == 0 -> "폴더에 TXT 파일이 없습니다."
                                    found.isEmpty() -> "검색 결과가 없습니다. (${totalFiles}개 파일 검색)"
                                    truncated -> "검색 결과: ${found.size}건 (최대 표시 한도 도달)"
                                    else -> "검색 결과: ${found.size}건 (${totalFiles}개 파일 검색)"
                                }
                            }
                        }
                    )
                }.start()
            }
        }

        btnDoSearch.setOnClickListener { startFolderSearch() }
        etPopupQuery.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                startFolderSearch()
                true
            } else {
                false
            }
        }

        lvResults.setOnItemClickListener { _, _, position, _ ->
            val selected = results.getOrNull(position) ?: return@setOnItemClickListener
            dialog.dismiss()
            openBook(selected.fileUri, overrideOffset = selected.matchOffset, knownName = selected.fileName)
        }

        dialog.show()
        etPopupQuery.requestFocus()
    }

    // ───────── 설정 ─────────
    private fun fmt(v: Float): String =
        if (v % 1f == 0f) v.toInt().toString() else v.toString()

    private fun fillSettingsInputs() {
        etBoxHeight.setText(fmt(boxHeightDp))
        etBtnTextSize.setText(fmt(btnTextSizeSp))
        etListTextSize.setText(fmt(listTextSizeSp))
        etListSpacing.setText(fmt(listSpacingDp))
        etBodyTextSize.setText(fmt(bodyTextSizeSp))
        etBodySpacing.setText(fmt(bodySpacing))
        etParaGap.setText(fmt(paragraphGap))
        etPageTextSize.setText(fmt(pageTextSizeSp))
        etRewindSeconds.setText(rewindSeconds.toString())
        etForwardSeconds.setText(forwardSeconds.toString())
        for (i in keyCodes.indices) tempKeyCodes[i] = keyCodes[i]
        capturingKeyIndex = -1
        updateKeyMapButtons()
    }

    private fun parseInput(et: EditText, current: Float, min: Float, max: Float): Float {
        val v = et.text.toString().trim().replace(',', '.').toFloatOrNull() ?: return current
        return v.coerceIn(min, max)
    }

    private fun parseIntInput(et: EditText, current: Int, min: Int, max: Int): Int {
        val value = et.text.toString().trim().toIntOrNull() ?: return current
        return value.coerceIn(min, max)
    }

    private fun saveSettings() {
        boxHeightDp = parseInput(etBoxHeight, boxHeightDp, 20f, 120f)
        btnTextSizeSp = parseInput(etBtnTextSize, btnTextSizeSp, 8f, 40f)
        listTextSizeSp = parseInput(etListTextSize, listTextSizeSp, 8f, 60f)
        listSpacingDp = parseInput(etListSpacing, listSpacingDp, 0f, 60f)
        bodyTextSizeSp = parseInput(etBodyTextSize, bodyTextSizeSp, 8f, 80f)
        bodySpacing = parseInput(etBodySpacing, bodySpacing, 0.8f, 4f)
        pageTextSizeSp = parseInput(etPageTextSize, pageTextSizeSp, 8f, 40f)
        rewindSeconds = parseIntInput(etRewindSeconds, rewindSeconds, 1, 600)
        forwardSeconds = parseIntInput(etForwardSeconds, forwardSeconds, 1, 600)
        val oldGap = paragraphGap
        paragraphGap = parseInput(etParaGap, paragraphGap, 0f, 5f)
        for (i in keyCodes.indices) keyCodes[i] = tempKeyCodes[i]
        capturingKeyIndex = -1

        val ed = prefs.edit()
        for (i in keyCodes.indices) ed.putInt(keyPrefNames[i], keyCodes[i])
        ed.putFloat("paragraph_gap", paragraphGap)
            .putInt("audio_rewind_seconds", rewindSeconds)
            .putInt("audio_forward_seconds", forwardSeconds)
            .putFloat("box_height_dp", boxHeightDp)
            .putFloat("btn_text_size", btnTextSizeSp)
            .putFloat("list_text_size", listTextSizeSp)
            .putFloat("list_spacing_dp", listSpacingDp)
            .putFloat("body_text_size", bodyTextSizeSp)
            .putFloat("body_line_spacing", bodySpacing)
            .putFloat("page_text_size", pageTextSizeSp)
            .apply()

        audioController.updateSeekSeconds(rewindSeconds, forwardSeconds)

        hideKeyboard()
        fillSettingsInputs()

        val offsetToKeep = currentCharOffset
        applyAllSizes()
        if (oldGap != paragraphGap && fullText.isNotEmpty()) renderBody()
        fileAdapter.notifyDataSetChanged()
        Toast.makeText(this, "저장되었습니다.", Toast.LENGTH_SHORT).show()

        if (previousScreenBeforeSettings == "VIEWER" && fullText.isNotEmpty()) {
            switchScreen("VIEWER")
            restoreScroll(offsetToKeep)
        } else {
            switchScreen("HOME")
        }
    }

    private fun applyAllSizes() {
        val heightPx = dpToPx(boxHeightDp)
        val heightViews = listOf<TextView>(
            btnHome, btnFile, btnSearch, btnBack, btnSettings,
            btnGoMatch, btnCloseSearch, btnSaveSettings,
            btnDelete, btnDeleteAll
        )
        for (v in heightViews) {
            val lp = v.layoutParams
            lp.height = heightPx
            v.layoutParams = lp
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        }

        val etHeight = maxOf(heightPx, dpToPx(btnTextSizeSp * 2.1f))
        val etLp = etSearchQuery.layoutParams
        etLp.height = etHeight
        etSearchQuery.layoutParams = etLp
        etSearchQuery.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)

        tvSearchCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnTextSizeSp)
        tvContent.setTextSize(TypedValue.COMPLEX_UNIT_SP, bodyTextSizeSp)
        tvContent.setLineSpacing(0f, bodySpacing)
        tvPageInfo.setTextSize(TypedValue.COMPLEX_UNIT_SP, pageTextSizeSp)
        tvPageInfo.minWidth = dpToPx(pageTextSizeSp * 5.2f)

        audioController.applySizes(heightPx, btnTextSizeSp)
        lvFiles.dividerHeight = dpToPx(listSpacingDp)
    }

    // ───────── 상세페이지 내 검색 ─────────
    private fun performSearch() {
        val query = TextFileManager.normalizeQuery(etSearchQuery.text.toString())
        matchOffsets.clear()
        currentMatchIdx = -1
        lastSearchQuery = query

        if (query.isEmpty() || fullText.isEmpty()) {
            tvSearchCount.text = "0/0"
            return
        }

        var idx = fullText.indexOf(query, 0, ignoreCase = true)
        while (idx != -1) {
            matchOffsets.add(idx)
            idx = fullText.indexOf(query, idx + query.length, ignoreCase = true)
        }

        if (matchOffsets.isEmpty()) {
            tvSearchCount.text = "0/0"
            Toast.makeText(this, "검색 결과가 없습니다.", Toast.LENGTH_SHORT).show()
        } else {
            tvSearchCount.text = "0/${matchOffsets.size}"
            hideKeyboard()
        }
    }

    private fun resetSearchState() {
        matchOffsets.clear()
        currentMatchIdx = -1
        lastSearchQuery = ""
        etSearchQuery.setText("")
        tvSearchCount.text = "0/0"
    }

    private fun hideSearchBar() {
        searchBar.visibility = View.GONE
        updateTopBarButtonStyles()
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val token = currentFocus?.windowToken ?: etSearchQuery.windowToken
        imm.hideSoftInputFromWindow(token, 0)
        currentFocus?.clearFocus()
    }

    // ───────── 화면 전환 ─────────
    private fun switchScreen(screen: String) {
        currentScreen = screen
        homeView.visibility = if (screen == "HOME") View.VISIBLE else View.GONE
        viewerView.visibility = if (screen == "VIEWER") View.VISIBLE else View.GONE
        settingsView.visibility = if (screen == "SETTINGS") View.VISIBLE else View.GONE

        val insideFolder = openedFolderItem != null
        folderHeaderBar.visibility = if (screen == "HOME" && insideFolder) View.VISIBLE else View.GONE
        bottomBar.visibility = if (screen == "HOME") View.VISIBLE else View.GONE

        topBar.visibility = View.VISIBLE
        updateTopBarButtonStyles()
        if (screen == "HOME") {
            refreshFileListUI()
        } else {
            selectedUris.clear()
        }
        saveCurrentState()
    }

    // ───────── 파일 열기 & 본문 표시 ─────────
    private fun openBook(uriStr: String, overrideOffset: Int? = null, knownName: String? = null) {
        saveCurrentState()
        val myToken = ++loadToken
        val hintName = knownName
            ?: bookList.find { !it.isFolder && it.uri == uriStr }?.name
            ?: folderFiles.find { it.uri == uriStr }?.name

        Thread {
            var text: String? = null
            var blanks: Pair<IntArray, IntArray> = Pair(IntArray(0), IntArray(0))
            var resolvedName = hintName
            try {
                text = TextFileManager.readTextFile(contentResolver, uriStr)
                if (text != null) {
                    blanks = TextFileManager.scanBlankLines(text)
                    if (resolvedName.isNullOrBlank()) {
                        resolvedName = TextFileManager.getFileName(contentResolver, Uri.parse(uriStr))
                    }
                }
            } catch (_: Throwable) {
                text = null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || myToken != loadToken) return@runOnUiThread
                if (text == null) {
                    Toast.makeText(
                        this,
                        "파일을 열 수 없습니다. 목록에서 삭제 후 다시 추가해 보세요.",
                        Toast.LENGTH_LONG
                    ).show()
                    if (currentScreen != "VIEWER") switchScreen("HOME")
                } else {
                    blankStarts = blanks.first
                    blankEnds = blanks.second
                    showBook(uriStr, resolvedName ?: "문서.txt", text, overrideOffset)
                }
            }
        }.start()
    }

    private fun showBook(
        uriStr: String,
        fileName: String,
        text: String,
        overrideOffset: Int? = null
    ) {
        val targetOffset = (overrideOffset ?: prefs.getInt("offset_$uriStr", 0))
            .coerceIn(0, text.length)

        isRestoring = true
        fullText = text
        currentUriString = uriStr
        currentCharOffset = targetOffset
        tvViewerTitle.text = fileName
        resetSearchState()
        searchBar.visibility = View.GONE

        renderBody()
        scrollView.scrollTo(0, 0)
        switchScreen("VIEWER")
        restoreScroll(targetOffset)
        audioController.onBookOpened(uriStr)
    }

    private fun renderBody() {
        tvContent.clearFocus()
        if (paragraphGap == 1.0f || blankStarts.isEmpty()) {
            tvContent.setText(fullText, TextView.BufferType.NORMAL)
        } else {
            val sp = SpannableString(fullText)
            for (i in blankStarts.indices) {
                sp.setSpan(
                    BlankLineSpan(paragraphGap), blankStarts[i], blankEnds[i],
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
            tvContent.setText(sp, TextView.BufferType.SPANNABLE)
        }
    }

    private fun restoreScroll(offset: Int) {
        val myToken = ++restoreToken
        isRestoring = true
        var done = false

        fun finish() {
            if (done || myToken != restoreToken) return
            done = true
            applyScrollToOffset(offset)
            isRestoring = false
            updatePageInfoOnScroll()
        }

        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val vto = tvContent.viewTreeObserver
                if (vto.isAlive) vto.removeOnPreDrawListener(this)
                finish()
                return true
            }
        }
        tvContent.viewTreeObserver.addOnPreDrawListener(listener)
        tvContent.requestLayout()
        uiHandler.postDelayed({
            if (myToken == restoreToken) {
                if (!done) finish()
                isRestoring = false
            }
        }, 3000)
    }

    private fun applyScrollToOffset(offset: Int) {
        val layout = tvContent.layout ?: return
        val safeOffset = offset.coerceIn(0, fullText.length)
        val line = layout.getLineForOffset(safeOffset)
        scrollView.scrollTo(0, layout.getLineTop(line))
        currentCharOffset = safeOffset
    }

    private fun scrollToOffset(offset: Int) {
        applyScrollToOffset(offset)
        saveCurrentState()
    }

    private fun updatePageInfoOnScroll() {
        val layout = tvContent.layout ?: return
        val scrollY = scrollView.scrollY
        val viewHeight = scrollView.height
        val contentHeight = tvContent.height

        if (viewHeight > 0 && contentHeight > 0) {
            val totalPages = ((contentHeight + viewHeight - 1) / viewHeight).coerceAtLeast(1)
            val currentPage = ((scrollY + viewHeight / 2) / viewHeight + 1).coerceIn(1, totalPages)
            tvPageInfo.text = "$currentPage/$totalPages"
        }

        val topLine = layout.getLineForVertical(scrollY.coerceAtLeast(0))
        currentCharOffset = layout.getLineStart(topLine)
        scheduleSave()
    }

    // ───────── 저장/복원 ─────────
    private fun scheduleSave() {
        uiHandler.removeCallbacks(saveRunnable)
        uiHandler.postDelayed(saveRunnable, 500)
    }

    private fun saveCurrentState() {
        uiHandler.removeCallbacks(saveRunnable)
        audioController.savePosition()
        val editor = prefs.edit()
        val screenToSave = if (currentScreen == "SETTINGS") previousScreenBeforeSettings else currentScreen
        editor.putString("last_screen", screenToSave)

        val folderUri = openedFolderItem?.uri ?: ""
        if (folderUri.isNotEmpty()) {
            editor.putString("last_folder_uri", folderUri)
        } else {
            editor.remove("last_folder_uri")
        }

        if (currentUriString.isNotEmpty()) {
            editor.putString("last_uri", currentUriString)
            editor.putInt("offset_$currentUriString", currentCharOffset)
        }
        editor.apply()
    }

    private fun saveBookList() {
        val arr = JSONArray()
        for (item in bookList) {
            val obj = JSONObject()
            obj.put("uri", item.uri)
            obj.put("name", item.name)
            obj.put("isFolder", item.isFolder)
            arr.put(obj)
        }
        prefs.edit().putString("book_list", arr.toString()).apply()
    }

    private fun loadSavedPreferences() {
        boxHeightDp = prefs.getFloat("box_height_dp", 40f)
        btnTextSizeSp = prefs.getFloat("btn_text_size", 15f)
        listTextSizeSp = prefs.getFloat("list_text_size", 17f)
        listSpacingDp = prefs.getFloat("list_spacing_dp", 4f)
        bodyTextSizeSp = prefs.getFloat("body_text_size", 20f)
        bodySpacing = prefs.getFloat("body_line_spacing", 1.35f)
        pageTextSizeSp = prefs.getFloat("page_text_size", 14f)
        rewindSeconds = prefs.getInt("audio_rewind_seconds", 10).coerceIn(1, 600)
        forwardSeconds = prefs.getInt("audio_forward_seconds", 10).coerceIn(1, 600)
        paragraphGap = prefs.getFloat("paragraph_gap", 1.0f)
        for (i in keyCodes.indices) keyCodes[i] = prefs.getInt(keyPrefNames[i], 0)

        bookList.clear()
        val jsonStr = prefs.getString("book_list", "") ?: ""
        try {
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                bookList.add(
                    BookItem(
                        uri = obj.getString("uri"),
                        name = obj.getString("name"),
                        isFolder = obj.optBoolean("isFolder", false)
                    )
                )
            }
        } catch (_: Exception) { }
    }

    private fun refreshFileListUI() {
        displayedList.clear()
        val folder = openedFolderItem
        if (folder != null) {
            displayedList.addAll(folderFiles)
            tvEmptyHome.text = "이 폴더에 TXT 파일이 없습니다."
        } else {
            displayedList.addAll(bookList)
            tvEmptyHome.text = "상단 '파일' 버튼을 눌러 TXT 파일이나 폴더를 추가하세요."
        }
        fileAdapter.notifyDataSetChanged()
        tvEmptyHome.visibility = if (displayedList.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics
        ).toInt()
    }

    // ───────── 키보드 단축키 설정 ─────────
    private fun buildKeyMapRows() {
        val btns = ArrayList<TextView>()
        for (i in keyActionLabels.indices) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dpToPx(4f), 0, dpToPx(4f))
            }
            val label = TextView(this).apply {
                text = keyActionLabels[i]
                setTextColor(Color.BLACK)
                textSize = 16f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val keyBtn = TextView(this).apply {
                text = "미지정"
                setTextColor(Color.BLACK)
                textSize = 14f
                gravity = Gravity.CENTER
                minWidth = dpToPx(110f)
                setPadding(dpToPx(8f), 0, dpToPx(8f), 0)
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dpToPx(40f)
                ).apply { setMargins(dpToPx(6f), 0, dpToPx(6f), 0) }
                setOnClickListener {
                    capturingKeyIndex = if (capturingKeyIndex == i) -1 else i
                    updateKeyMapButtons()
                }
            }
            val clearBtn = TextView(this).apply {
                text = "✕"
                setTextColor(Color.BLACK)
                textSize = 14f
                gravity = Gravity.CENTER
                background = createBoxDrawable()
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(dpToPx(40f), dpToPx(40f))
                setOnClickListener {
                    tempKeyCodes[i] = 0
                    if (capturingKeyIndex == i) capturingKeyIndex = -1
                    updateKeyMapButtons()
                }
            }
            btns.add(keyBtn)
            row.addView(label)
            row.addView(keyBtn)
            row.addView(clearBtn)
            keyMapContainer.addView(row)
        }
        keyMapBtns = btns.toTypedArray()
        updateKeyMapButtons()
    }

    private fun keyDisplayName(code: Int): String =
        if (code == 0) "미지정" else KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

    private fun updateKeyMapButtons() {
        if (!::keyMapBtns.isInitialized) return
        for (i in keyMapBtns.indices) {
            val capturing = capturingKeyIndex == i
            keyMapBtns[i].text = if (capturing) "키를 누르세요…" else keyDisplayName(tempKeyCodes[i])
            keyMapBtns[i].background = createBoxDrawable(bold = capturing)
            keyMapBtns[i].setTypeface(null, if (capturing) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    private fun assignKey(index: Int, code: Int) {
        for (i in tempKeyCodes.indices) {
            if (i != index && tempKeyCodes[i] == code) tempKeyCodes[i] = 0
        }
        tempKeyCodes[index] = code
        capturingKeyIndex = -1
        updateKeyMapButtons()
    }

    private fun cancelKeyCapture() {
        capturingKeyIndex = -1
        updateKeyMapButtons()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode

        if (capturingKeyIndex >= 0) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (code == KeyEvent.KEYCODE_BACK) cancelKeyCapture() else assignKey(capturingKeyIndex, code)
            }
            return true
        }

        if (currentScreen == "SETTINGS" || etSearchQuery.hasFocus()) return super.dispatchKeyEvent(event)

        if (code != KeyEvent.KEYCODE_UNKNOWN) {
            val idx = keyCodes.indexOf(code)
            if (idx >= 0) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    audioController.handleShortcutIndex(idx)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        audioController.syncUi()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(saveRunnable)
        saveCurrentState()
    }

    override fun onStop() {
        super.onStop()
        saveCurrentState()
    }

    override fun onDestroy() {
        loadToken++
        restoreToken++
        folderLoadToken++
        audioController.destroy()
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun setupSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.show(WindowInsetsCompat.Type.systemBars())
            controller.isAppearanceLightStatusBars = true
            controller.isAppearanceLightNavigationBars = true
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (currentScreen == "VIEWER") {
            val step = (scrollView.height * 0.85).toInt()
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    scrollView.smoothScrollBy(0, -step)
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    scrollView.smoothScrollBy(0, step)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
