package com.example.textreader

import android.content.ContentResolver
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.style.LineHeightSpan
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatTextView
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.Locale

data class BookItem(
    val uri: String,
    val name: String,
    val isFolder: Boolean = false
)

data class FolderSearchResult(
    val fileUri: String,
    val fileName: String,
    val snippet: String,
    val matchOffset: Int,
    val matchStartInSnippet: Int,
    val matchLengthInSnippet: Int
)

class BracketTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyleAttr) {

    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 2f * resources.displayMetrics.density
    }
    private val tickLen = 5f * resources.displayMetrics.density

    init {
        highlightColor = Color.TRANSPARENT
        hideSelectionHandles()
    }

    override fun setTextIsSelectable(selectable: Boolean) {
        super.setTextIsSelectable(selectable)
        if (selectable) hideSelectionHandles()
    }

    private fun makeInvisibleHandle(sizePx: Int): Drawable = object : Drawable() {
        override fun draw(canvas: Canvas) {}
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSPARENT
        override fun getIntrinsicWidth(): Int = sizePx
        override fun getIntrinsicHeight(): Int = sizePx
    }

    private fun hideSelectionHandles() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val handleSize = (32f * resources.displayMetrics.density).toInt()
            setTextSelectHandle(makeInvisibleHandle(handleSize))
            setTextSelectHandleLeft(makeInvisibleHandle(handleSize))
            setTextSelectHandleRight(makeInvisibleHandle(handleSize))
        }
    }

    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = layout ?: return
        val content = text ?: return
        if (!hasSelection()) return

        val s = minOf(selectionStart, selectionEnd)
        val e = maxOf(selectionStart, selectionEnd)
        if (s < 0 || e <= s || s >= content.length) return
        val safeE = e.coerceAtMost(content.length)

        val halfStroke = markerPaint.strokeWidth / 2f

        val startLine = l.getLineForOffset(s)
        val startX = (totalPaddingLeft + l.getPrimaryHorizontal(s))
            .coerceIn(halfStroke, width - halfStroke)
        val startTop = totalPaddingTop + maxOf(
            l.getLineTop(startLine),
            l.getLineBaseline(startLine) + l.getLineAscent(startLine)
        ).toFloat()
        val startBottom = totalPaddingTop + minOf(
            l.getLineBottom(startLine),
            l.getLineBaseline(startLine) + l.getLineDescent(startLine)
        ).toFloat()

        canvas.drawLine(startX, startTop, startX, startBottom, markerPaint)
        canvas.drawLine(startX, startTop, (startX + tickLen).coerceAtMost(width.toFloat()), startTop, markerPaint)
        canvas.drawLine(startX, startBottom, (startX + tickLen).coerceAtMost(width.toFloat()), startBottom, markerPaint)

        val lastCharIdx = (safeE - 1).coerceIn(0, content.length - 1)
        val endLineByLastChar = l.getLineForOffset(lastCharIdx)
        val endLineByE = l.getLineForOffset(safeE)
        val (endLine, rawEndX) = if (endLineByE == endLineByLastChar) {
            endLineByE to (totalPaddingLeft + l.getPrimaryHorizontal(safeE))
        } else {
            endLineByLastChar to (totalPaddingLeft + l.getLineRight(endLineByLastChar))
        }
        val endX = rawEndX.coerceIn(halfStroke, width - halfStroke)
        val endTop = totalPaddingTop + maxOf(
            l.getLineTop(endLine),
            l.getLineBaseline(endLine) + l.getLineAscent(endLine)
        ).toFloat()
        val endBottom = totalPaddingTop + minOf(
            l.getLineBottom(endLine),
            l.getLineBaseline(endLine) + l.getLineDescent(endLine)
        ).toFloat()

        canvas.drawLine(endX, endTop, endX, endBottom, markerPaint)
        canvas.drawLine((endX - tickLen).coerceAtLeast(0f), endTop, endX, endTop, markerPaint)
        canvas.drawLine((endX - tickLen).coerceAtLeast(0f), endBottom, endX, endBottom, markerPaint)
    }
}

class BlankLineSpan(private val factor: Float) : LineHeightSpan {
    override fun chooseHeight(
        text: CharSequence, start: Int, end: Int,
        spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt
    ) {
        fm.ascent = (fm.ascent * factor).toInt()
        fm.descent = (fm.descent * factor).toInt()
        fm.top = (fm.top * factor).toInt()
        fm.bottom = (fm.bottom * factor).toInt()
    }
}

object TextFileManager {

    private const val MAX_MATCHES_PER_FILE = 20
    private const val MAX_TOTAL_MATCHES = 300

    fun normalizeQuery(raw: String): String =
        Normalizer.normalize(raw, Normalizer.Form.NFC)
            .replace("\u200B", "")
            .replace("\uFEFF", "")
            .trim()

    fun readTextFile(contentResolver: ContentResolver, uriStr: String): String? {
        val bytes = contentResolver.openInputStream(Uri.parse(uriStr))?.use { it.readBytes() }
            ?: return null
        return decodeBytes(bytes)
    }

    fun decodeBytes(bytes: ByteArray): String =
        Normalizer.normalize(decodeRaw(bytes), Normalizer.Form.NFC)

    private fun decodeRaw(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            val cs = try { Charset.forName("MS949") } catch (_: Exception) { Charset.forName("EUC-KR") }
            String(bytes, cs)
        }
    }

    fun scanBlankLines(text: String): Pair<IntArray, IntArray> {
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        val n = text.length
        var ls = 0
        while (ls < n) {
            var nl = text.indexOf('\n', ls)
            val hasNl = nl != -1
            if (!hasNl) nl = n
            var blank = true
            var i = ls
            while (i < nl) {
                if (!text[i].isWhitespace()) {
                    blank = false
                    break
                }
                i++
            }
            if (blank && hasNl) {
                starts.add(ls)
                ends.add(nl + 1)
            }
            ls = nl + 1
        }
        return Pair(starts.toIntArray(), ends.toIntArray())
    }

    fun getFileName(contentResolver: ContentResolver, uri: Uri): String {
        var result = "문서.txt"
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) result = cursor.getString(idx) ?: result
                }
            }
        } catch (_: Exception) { }
        return result
    }

    fun getFolderName(contentResolver: ContentResolver, treeUri: Uri): String {
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) { }

        val segment = treeUri.lastPathSegment ?: return "폴더"
        return segment.substringAfterLast(':').substringAfterLast('/').ifBlank { "폴더" }
    }

    /** 선택한 폴더 바로 아래에 있는 .txt 파일만 조회 (하위 폴더 및 목록에서 삭제한 항목 제외) */
    fun listTxtFilesInFolder(
        contentResolver: ContentResolver,
        treeUriStr: String,
        excludedUris: Set<String> = emptySet()
    ): List<BookItem> {
        val result = ArrayList<BookItem>()
        try {
            val treeUri = Uri.parse(treeUriStr)
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) else null
                    if (docId.isNullOrEmpty() || name.isNullOrEmpty()) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) continue

                    val isTxt = name.endsWith(".txt", ignoreCase = true) ||
                        mime.equals("text/plain", ignoreCase = true)
                    if (isTxt) {
                        val childUriStr = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId).toString()
                        if (childUriStr !in excludedUris) {
                            result.add(BookItem(childUriStr, name, isFolder = false))
                        }
                    }
                }
            }
        } catch (_: Exception) { }

        return result.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

    /** 폴더 내 모든 .txt 파일을 하나씩 열어보지 않고 텍스트만 읽어 검색 + 앞뒤 문맥 추출 */
    fun searchInFolder(
        contentResolver: ContentResolver,
        treeUriStr: String,
        rawQuery: String,
        excludedUris: Set<String> = emptySet(),
        isCancelled: () -> Boolean,
        onProgress: (done: Int, total: Int) -> Unit,
        onComplete: (results: List<FolderSearchResult>, totalFiles: Int, truncated: Boolean) -> Unit
    ) {
        val query = normalizeQuery(rawQuery)
        if (query.isEmpty()) {
            onComplete(emptyList(), 0, false)
            return
        }

        val files = listTxtFilesInFolder(contentResolver, treeUriStr, excludedUris)
        val results = ArrayList<FolderSearchResult>()
        var truncated = false

        for (i in files.indices) {
            if (isCancelled()) return
            onProgress(i + 1, files.size)

            val file = files[i]
            val text = try {
                readTextFile(contentResolver, file.uri)
            } catch (_: Throwable) {
                null
            } ?: continue

            var searchFrom = 0
            var matchesInThisFile = 0
            while (true) {
                if (isCancelled()) return
                val idx = text.indexOf(query, searchFrom, ignoreCase = true)
                if (idx == -1) break

                results.add(buildSearchResult(file, text, idx, query.length))
                matchesInThisFile++
                searchFrom = idx + query.length

                if (results.size >= MAX_TOTAL_MATCHES) {
                    truncated = true
                    break
                }
                if (matchesInThisFile >= MAX_MATCHES_PER_FILE) break
            }

            if (truncated) break
        }

        if (!isCancelled()) {
            onComplete(results, files.size, truncated)
        }
    }

    private fun buildSearchResult(
        file: BookItem,
        text: String,
        matchIdx: Int,
        queryLen: Int
    ): FolderSearchResult {
        val beforeChars = 24
        val afterChars = 34
        val sliceStart = (matchIdx - beforeChars).coerceAtLeast(0)
        val sliceEnd = (matchIdx + queryLen + afterChars).coerceAtMost(text.length)

        val cleanBefore = cleanInline(text.substring(sliceStart, matchIdx))
        val cleanMatched = cleanInline(text.substring(matchIdx, matchIdx + queryLen))
        val cleanAfter = cleanInline(text.substring(matchIdx + queryLen, sliceEnd))

        val prefix = if (sliceStart > 0) "…" else ""
        val suffix = if (sliceEnd < text.length) "…" else ""
        val snippet = prefix + cleanBefore + cleanMatched + cleanAfter + suffix
        val matchStart = prefix.length + cleanBefore.length

        return FolderSearchResult(
            fileUri = file.uri,
            fileName = file.name,
            snippet = snippet,
            matchOffset = matchIdx,
            matchStartInSnippet = matchStart,
            matchLengthInSnippet = cleanMatched.length
        )
    }

    private fun cleanInline(s: String): String =
        s.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ')
}
