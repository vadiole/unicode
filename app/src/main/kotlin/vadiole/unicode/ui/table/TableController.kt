package vadiole.unicode.ui.table

import android.graphics.Paint
import android.os.Build
import android.util.Log
import java.io.File
import java.util.Arrays
import java.util.Collections
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicInteger
import vadiole.unicode.data.Block
import vadiole.unicode.data.BlockIconSource
import vadiole.unicode.data.BlockList
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.CodePointArray
import vadiole.unicode.data.Tasks
import vadiole.unicode.data.Threads
import vadiole.unicode.data.UnicodeData
import vadiole.unicode.data.UnicodeStorage
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.data.binarySearch
import vadiole.unicode.data.lowerBound

class TableController(
    private val unicodeStorage: UnicodeStorage,
    private val userConfig: UserConfig,
) : CharLabels {
    enum class LoadResult { CHANGED, UNCHANGED, ABORTED }

    var tableChars: CodePointArray = CodePointArray(0)
    var abbreviations: Map<CodePoint, String> = Collections.emptyMap()
        set(value) {
            field = value
            val codes = IntArray(value.size)
            var index = 0
            for (key in value.keys) codes[index++] = key.value
            codes.sort()
            abbreviationCodes = codes
            abbreviationLabels = Array(codes.size) { value.getValue(CodePoint(codes[it])) }
            val paint = Paint().apply { textSize = EM_MEASURE_SIZE }
            var widest = 0f
            for (label in abbreviationLabels) widest = maxOf(widest, paint.measureText(label))
            widestAbbreviationEm = widest / EM_MEASURE_SIZE
        }
    override var widestAbbreviationEm = 0f
        private set
    private var abbreviationCodes = IntArray(0)
    private var abbreviationLabels = emptyArray<String>()
    private val labelKeys = IntArray(LABEL_CACHE_SIZE) { -1 }
    private val labelValues = arrayOfNulls<String>(LABEL_CACHE_SIZE)
    @Volatile
    var blockList: BlockList = BlockList.EMPTY
        private set
    val blocks: Array<Block>
        get() = blockList.blocks
    @Volatile
    var scrollScale: ScrollScale? = null
        private set
    @Volatile
    private var blockTitles = BlockTitles.EMPTY
    private val blocksLock = Any()
    private val loadGeneration = AtomicInteger()
    private val glyphPaint = Paint()
    private var previewEnd = 0
    private var previewShowAll = false
    private var lastBlockIndex = -1
    @Volatile
    private var loadedShowAll: Boolean? = null

    fun awaitSearch(tasks: Tasks, onReady: () -> Unit) {
        val wait = tasks.Task()
        unicodeStorage.search.whenReady { if (wait.isActive) onReady() }
    }

    fun needsRevalidation() = !isRevalidated

    fun isCurrent() = loadedShowAll == userConfig.showUnsupportedChars

    fun loadCache(): Boolean {
        val showAll = userConfig.showUnsupportedChars
        val snapshot = snapshot
        val cache = if (snapshot?.showAll == showAll) {
            snapshot.cache()
        } else {
            TableCache.read(cacheFile(unicodeStorage), cacheKey(unicodeStorage, showAll))?.also { cache -> Companion.snapshot = Snapshot(showAll) { cache } }
        } ?: return false
        if (cache.abbreviations.isEmpty()) return false
        tableChars = CodePointArray(cache.chars)
        abbreviations = cache.abbreviations
        synchronized(blocksLock) {
            blockList = cache.blockList
            blockTitles = cache.blockTitles
            scrollScale = cache.scrollScale
        }
        loadedShowAll = showAll
        updateShown()
        return true
    }

    fun loadPreview(tasks: Tasks, untilCodePoint: Int, onLoaded: () -> Unit) {
        val showAll = userConfig.showUnsupportedChars
        tasks.start(Threads.storage, { readPreview(untilCodePoint, showAll) }) { preview ->
            abbreviations = preview.abbreviations
            previewEnd = preview.end
            previewShowAll = showAll
            synchronized(blocksLock) {
                loadGeneration.incrementAndGet()
                loadedShowAll = null
            }
            tableChars = CodePointArray(preview.codePoints)
            onLoaded()
        }
    }

    private fun readPreview(untilCodePoint: Int, showAll: Boolean): Preview {
        val accept = { char: String -> showAll || glyphPaint.hasGlyph(char) }
        var end = unicodeStorage.previewEnd(untilCodePoint, PREVIEW_SIZE)
        var codePoints = unicodeStorage.getCodePoints(0, end, accept).storage
        val data = unicodeStorage.data()
        while (end < data.size && codePoints.size - codePoints.lowerBound(untilCodePoint) < PREVIEW_SIZE) {
            val next = unicodeStorage.previewEnd(data.codePointAt(end), PREVIEW_SIZE)
            codePoints += unicodeStorage.getCodePoints(end, next, accept).storage
            end = next
        }
        return Preview(codePoints, end, unicodeStorage.getAbbreviations())
    }

    fun loadChars(tasks: Tasks, background: Boolean = false, onLoaded: (LoadResult) -> Unit) {
        val showAll = userConfig.showUnsupportedChars
        val paint = if (background) Paint() else glyphPaint
        val prefix = tableChars.storage.takeIf { previewEnd > 0 && previewShowAll == showAll }
        val from = if (prefix != null) previewEnd else 0
        previewEnd = 0
        tasks.start(if (background) Threads.revalidation else Threads.storage, {
            val rest = unicodeStorage.getCodePoints(from, -1) { showAll || paint.hasGlyph(it) }.storage
            if (prefix != null) prefix + rest else rest
        }) { codePoints -> onLoaded(showChars(codePoints, showAll)) }
    }

    private fun showChars(codePoints: IntArray, showAll: Boolean): LoadResult {
        if (showAll != userConfig.showUnsupportedChars) return LoadResult.ABORTED
        val isChanged = !codePoints.contentEquals(tableChars.storage)
        if (!isChanged) isRevalidated = true
        tableChars = CodePointArray(codePoints)
        updateShown()
        return if (isChanged) LoadResult.CHANGED else LoadResult.UNCHANGED
    }

    private fun updateShown() {
        unicodeStorage.search.setShown(if (userConfig.showUnsupportedChars) null else tableChars.storage)
    }

    fun loadBlocks(tasks: Tasks, onLoaded: () -> Unit) {
        val chars = tableChars
        val showAll = userConfig.showUnsupportedChars
        val generation = blocksGeneration.incrementAndGet()
        val localGeneration = loadGeneration.incrementAndGet()
        tasks.start(Threads.workers, { buildBlocks(chars, showAll, generation, localGeneration) }) { onLoaded() }
    }

    private fun buildBlocks(chars: CodePointArray, showAll: Boolean, generation: Int, localGeneration: Int) {
        val allBlocks = unicodeStorage.getBlocks()
        val filteredBlocks = allBlocks.filter { block ->
            getPosition(block, chars) != 0 || block.start == 0
        }.toTypedArray()
        val sources = unicodeStorage.getBlockIcons()
        val icons = IntArray(filteredBlocks.size * BlockList.ICON_SLOTS)
        val iconFlags = ByteArray(icons.size)
        val types = ByteArray(filteredBlocks.size)
        val labels = arrayOfNulls<String>(filteredBlocks.size)
        val iconPaint = Paint()
        val data = unicodeStorage.data()
        filteredBlocks.forEachIndexed { index, block ->
            val source = sources.get(block.start)
            types[index] = (source?.type ?: BlockList.TYPE_SYMBOL).toByte()
            labels[index] = source?.label
            fillBlockIcons(block, source, data, chars.storage, icons, iconFlags, index * BlockList.ICON_SLOTS, showAll, iconPaint)
        }
        val scale = ScrollScale.create(chars.storage, filteredBlocks, data)
        val list = BlockList(filteredBlocks, icons, iconFlags, types, labels)
        val cache = TableCache(chars.storage, abbreviations.ifEmpty { unicodeStorage.getAbbreviations() }, list, scale)
        synchronized(blocksLock) {
            if (localGeneration != loadGeneration.get()) return
            blockList = list
            blockTitles = cache.blockTitles
            scrollScale = scale
            loadedShowAll = showAll
        }
        val isLatest = synchronized(writeLock) {
            (generation == blocksGeneration.get()).also { if (it) snapshot = Snapshot(showAll) { cache } }
        }
        if (!isLatest) return
        isRevalidated = true
        val file = cacheFile(unicodeStorage)
        file.parentFile?.mkdirs()
        synchronized(writeLock) {
            if (generation == blocksGeneration.get()) cache.write(file, cacheKey(unicodeStorage, showAll))
        }
    }

    private fun fillBlockIcons(block: Block, source: BlockIconSource?, data: UnicodeData, chars: IntArray, out: IntArray, outFlags: ByteArray, offset: Int, showAll: Boolean, paint: Paint) {
        var size = 0
        if (source != null) {
            val codePoints = source.codePoints
            val rendered = BooleanArray(codePoints.size)
            for (index in codePoints.indices) {
                val flags = source.flags[index].toInt()
                rendered[index] = hasIconGlyph(paint, codePoints[index], flags and BlockList.FLAG_MARK != 0)
                if (rendered[index] && size < BlockList.ICON_SLOTS) {
                    out[offset + size] = codePoints[index]
                    outFlags[offset + size++] = flags.toByte()
                }
            }
            if (showAll) {
                for (index in codePoints.indices) {
                    if (size == BlockList.ICON_SLOTS) break
                    if (rendered[index]) continue
                    out[offset + size] = codePoints[index]
                    outFlags[offset + size++] = source.flags[index]
                }
            }
            if (source.type == BlockList.TYPE_NOTHING) return
        }
        val markFlag = if (source?.type == BlockList.TYPE_MARKS) BlockList.FLAG_MARK.toByte() else 0
        var index = chars.lowerBound(block.start)
        while (size < BlockList.ICON_SLOTS && index < chars.size && chars[index] <= block.end) {
            val codePoint = chars[index++]
            val dataIndex = data.indexOf(codePoint)
            if (dataIndex < 0 || data.kindAt(dataIndex) == UnicodeData.KIND_ABBREVIATION) continue
            if (!out.contains(codePoint, offset, offset + size)) {
                out[offset + size] = codePoint
                outFlags[offset + size++] = markFlag
            }
        }
    }

    private fun IntArray.contains(value: Int, from: Int, to: Int): Boolean {
        for (i in from until to) if (this[i] == value) return true
        return false
    }

    private fun hasIconGlyph(paint: Paint, codePoint: Int, mark: Boolean): Boolean {
        val char = CodePoint(codePoint).char
        return paint.hasGlyph(char) || (mark && paint.hasGlyph(BlockList.MARK_BASE + char))
    }

    fun getBlock(position: Int): Block? {
        if (position < 0) return null
        val blocks = blocks
        if (blocks.isEmpty()) return null
        if (position >= tableChars.size) return null
        val codePoint = tableChars[position]
        val last = blocks.getOrNull(lastBlockIndex)
        val index = when {
            last == null -> blocks.binarySearch { block -> block.contains(codePoint) }
            codePoint.value < last.start -> blocks.binarySearch(toIndex = lastBlockIndex) { block -> block.contains(codePoint) }
            codePoint.value > last.end -> blocks.binarySearch(fromIndex = lastBlockIndex) { block -> block.contains(codePoint) }
            else -> return last
        }
        if (index < 0 || index >= blocks.size) {
            if (last == null) Log.e("TableController", "Code point $codePoint with index $index was not found in blocks (size: ${blocks.size})")
            return null
        }
        lastBlockIndex = index
        return blocks[index]
    }

    fun getPosition(block: Block, tableChars: CodePointArray = this.tableChars): Int {
        if (tableChars.isEmpty() || block.start == 0) return 0
        val i = tableChars.storage.lowerBound(block.start)
        return if (i < tableChars.size && tableChars.storage[i] <= block.end) i else 0
    }

    fun fillChars(row: Int, columns: Int, out: IntArray): Int {
        val storage = tableChars.storage
        val from = row * columns
        val size = (storage.size - from).coerceIn(0, columns)
        System.arraycopy(storage, from.coerceAtMost(storage.size), out, 0, size)
        return size
    }

    fun findBlockEdges(row: Int, columns: Int, out: BlockEdges, namesFirst: Boolean) = out.update(blockTitles, tableChars.storage, row, columns, namesFirst)

    override fun isAbbreviation(codePoint: Int) = Arrays.binarySearch(abbreviationCodes, codePoint) >= 0

    override fun label(codePoint: Int): String {
        val abbreviation = Arrays.binarySearch(abbreviationCodes, codePoint)
        if (abbreviation >= 0) return abbreviationLabels[abbreviation]
        val slot = codePoint and (LABEL_CACHE_SIZE - 1)
        if (labelKeys[slot] == codePoint) return labelValues[slot]!!
        val label = String(Character.toChars(codePoint))
        labelKeys[slot] = codePoint
        labelValues[slot] = label
        return label
    }

    companion object {
        private const val CACHE_NAME = "table"
        private const val PREVIEW_SIZE = 256
        private const val CACHE_FORMAT = 3
        private const val LABEL_CACHE_SIZE = 8192
        private const val EM_MEASURE_SIZE = 100f
        private val blocksGeneration = AtomicInteger()
        private val writeLock = Any()
        @Volatile
        private var isRevalidated = false
        @Volatile
        private var snapshot: Snapshot? = null

        fun preload(storage: UnicodeStorage, showAll: Boolean) {
            val task = FutureTask { TableCache.read(cacheFile(storage), cacheKey(storage, showAll)) }
            snapshot = Snapshot(showAll, task::get)
            Thread({
                task.run()
                if (task.get() == null) storage.data()
            }, "table-cache").start()
        }

        private class Snapshot(val showAll: Boolean, val cache: () -> TableCache?)

        private class Preview(val codePoints: IntArray, val end: Int, val abbreviations: Map<CodePoint, String>)

        private fun cacheFile(storage: UnicodeStorage) = File(storage.cacheDir, CACHE_NAME)

        private fun cacheKey(storage: UnicodeStorage, showAll: Boolean) = "$CACHE_FORMAT;$showAll;${Build.FINGERPRINT};${storage.buildKey}"
    }
}
