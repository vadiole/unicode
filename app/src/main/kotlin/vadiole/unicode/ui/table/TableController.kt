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
import vadiole.unicode.data.ShownChars
import vadiole.unicode.data.Tasks
import vadiole.unicode.data.Threads
import vadiole.unicode.data.UnicodeData
import vadiole.unicode.data.UnicodeStorage
import vadiole.unicode.data.config.FontRepository
import vadiole.unicode.data.config.UserConfig
import vadiole.unicode.data.binarySearch
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.data.lowerBound
import vadiole.unicode.data.singleCodePoint

class TableController(
    private val unicodeStorage: UnicodeStorage,
    private val userConfig: UserConfig,
    private val fonts: FontRepository? = null,
) : CharLabels {
    enum class LoadResult { CHANGED, UNCHANGED, ABORTED }

    var tableChars: CodePointArray = CodePointArray(0)
    var replacedChars: CodePointArray = tableChars
        private set
    override var faces: CharFaces? = null
        private set
    private var wantedFaces: CharFaces? = null
    val shown = if (fonts == null) unicodeStorage.search.shown else ShownChars()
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
    private var facesTask: Tasks.Task? = null
    @Volatile
    private var loadedKey: String? = null
    private var charsKey: String? = null

    fun awaitSearch(tasks: Tasks, onReady: () -> Unit) {
        val wait = tasks.Task()
        unicodeStorage.search.whenReady { if (wait.isActive) onReady() }
    }

    fun needsRevalidation() = !systemStore.isRevalidated && (faces == null || needsSystemChars(faces, userConfig.showUnsupportedChars))

    fun isCurrent() = loadedKey == setKey(userConfig.showUnsupportedChars, wantedFaces)

    fun faceFor(text: String): CharFace {
        val faces = faces ?: return CharFace.System
        val codePoint = singleCodePoint(text)
        return if (codePoint >= 0 && isAbbreviation(codePoint)) CharFace.System else faces.faceFor(text)
    }

    fun isInTable(codePoint: CodePoint): Boolean {
        if (userConfig.showUnsupportedChars || abbreviations.isEmpty() || isAbbreviation(codePoint.value)) return true
        return (faces?.faceFor(codePoint.value) ?: CharFace.System).covers(codePoint.value)
    }

    fun loadCache(): Boolean {
        val showAll = userConfig.showUnsupportedChars
        val current = fonts?.faces
        wantedFaces = current
        faces = current
        val cache = storeOf(current).load(unicodeStorage, showAll, current) ?: return false
        if (cache.abbreviations.isEmpty()) return false
        tableChars = CodePointArray(cache.chars)
        abbreviations = cache.abbreviations
        synchronized(blocksLock) {
            blockList = cache.blockList
            blockTitles = cache.blockTitles
            scrollScale = cache.scrollScale
        }
        loadedKey = setKey(showAll, current)
        charsKey = loadedKey
        updateShown()
        return true
    }

    fun loadPreview(tasks: Tasks, untilCodePoint: Int, onLoaded: () -> Unit) {
        val showAll = userConfig.showUnsupportedChars
        val current = wantedFaces
        tasks.start(Threads.storage, { readPreview(untilCodePoint, showAll, current) }) { preview ->
            faces = current
            abbreviations = preview.abbreviations
            previewEnd = preview.end
            previewShowAll = showAll
            synchronized(blocksLock) {
                loadGeneration.incrementAndGet()
                loadedKey = null
            }
            charsKey = null
            tableChars = CodePointArray(preview.codePoints)
            onLoaded()
        }
    }

    private fun readPreview(untilCodePoint: Int, showAll: Boolean, faces: CharFaces?): Preview {
        var end = unicodeStorage.previewEnd(untilCodePoint, PREVIEW_SIZE)
        var codePoints = scan(0, end, showAll, faces, glyphPaint)
        val data = unicodeStorage.data()
        while (end < data.size && codePoints.size - codePoints.lowerBound(untilCodePoint) < PREVIEW_SIZE) {
            val next = unicodeStorage.previewEnd(data.codePointAt(end), PREVIEW_SIZE)
            codePoints += scan(end, next, showAll, faces, glyphPaint)
            end = next
        }
        return Preview(codePoints, end, unicodeStorage.getAbbreviations())
    }

    private fun scan(from: Int, to: Int, showAll: Boolean, faces: CharFaces?, paint: Paint): IntArray {
        if (faces == null || showAll) return unicodeStorage.getCodePoints(from, to) { showAll || paint.hasGlyph(it) }.storage
        val system = if (faces.isSystemOn) unicodeStorage.getCodePoints(from, to) { paint.hasGlyph(it) }.storage else IntArray(0)
        return withFonts(system, from, to, faces)
    }

    private fun withFonts(system: IntArray, from: Int, to: Int, faces: CharFaces): IntArray {
        val data = unicodeStorage.data()
        val end = if (to < 0) data.size else to
        val isShown = BooleanArray(end - from)
        var index = from
        while (index < end) {
            val runEnd = minOf(data.kindRunEnd(index), end)
            if (data.kindAt(index) == UnicodeData.KIND_ABBREVIATION) isShown.fill(true, index - from, runEnd - from)
            index = runEnd
        }
        for (face in faces.imported) {
            val coverage = face.coverage ?: continue
            for (range in 0 until coverage.rangeCount) {
                val first = data.lowerIndex(coverage.first(range)).coerceIn(from, end)
                val last = data.lowerIndex(coverage.last(range) + 1).coerceIn(from, end)
                isShown.fill(true, first - from, last - from)
            }
        }
        val all = data.codePoints(from, end)
        val result = IntArray(all.size)
        var size = 0
        var next = 0
        for (position in all.indices) {
            val codePoint = all[position]
            while (next < system.size && system[next] < codePoint) next++
            if (isShown[position] || next < system.size && system[next] == codePoint) result[size++] = codePoint
        }
        return result.copyOf(size)
    }

    private fun loadWithFonts(showAll: Boolean, faces: CharFaces, paint: Paint, background: Boolean): IntArray {
        if (!needsSystemChars(faces, showAll)) return scan(0, -1, showAll, faces, paint)
        val known = systemStore.load(unicodeStorage, showAll = false, faces = null)?.chars
        val system = if (known != null && !background) known else unicodeStorage.getCodePoints(0, -1) { paint.hasGlyph(it) }.storage
        if (system !== known) {
            if (known?.contentEquals(system) == true) systemStore.isRevalidated = true else saveSystem(system)
        }
        return withFonts(system, 0, -1, faces)
    }

    private fun saveSystem(chars: IntArray) {
        val generation = systemStore.generation.incrementAndGet()
        Threads.revalidation.execute { systemStore.save(unicodeStorage, buildCache(CodePointArray(chars), showAll = false, faces = null), showAll = false, faces = null, generation) }
    }

    fun loadFaces(tasks: Tasks, next: CharFaces?, onLoaded: () -> Unit) {
        val showAll = userConfig.showUnsupportedChars
        wantedFaces = next
        facesTask?.cancel()
        if (setKey(showAll, next) == charsKey) {
            faces = next
            replacedChars = tableChars
            onLoaded()
            return
        }
        facesTask = loadChars(tasks) { if (it == LoadResult.ABORTED) loadFaces(tasks, next, onLoaded) else onLoaded() }
    }

    fun loadChars(tasks: Tasks, background: Boolean = false, onLoaded: (LoadResult) -> Unit): Tasks.Task {
        val showAll = userConfig.showUnsupportedChars
        val next = wantedFaces
        val paint = if (background) Paint() else glyphPaint
        if (next != null || faces != null) {
            previewEnd = 0
            return tasks.start(if (background) Threads.revalidation else Threads.storage, {
                if (next == null) loadSystem(showAll, paint) else loadWithFonts(showAll, next, paint, background)
            }) { codePoints -> onLoaded(showChars(codePoints, showAll, next)) }
        }
        val prefix = tableChars.storage.takeIf { previewEnd > 0 && previewShowAll == showAll }
        val from = if (prefix != null) previewEnd else 0
        previewEnd = 0
        return tasks.start(if (background) Threads.revalidation else Threads.storage, {
            val rest = unicodeStorage.getCodePoints(from, -1) { showAll || paint.hasGlyph(it) }.storage
            if (prefix != null) prefix + rest else rest
        }) { codePoints -> onLoaded(showChars(codePoints, showAll, next)) }
    }

    private fun loadSystem(showAll: Boolean, paint: Paint): IntArray =
        systemStore.load(unicodeStorage, showAll, faces = null)?.chars ?: scan(0, -1, showAll, null, paint)

    private fun showChars(codePoints: IntArray, showAll: Boolean, next: CharFaces?): LoadResult {
        if (showAll != userConfig.showUnsupportedChars || next !== wantedFaces) return LoadResult.ABORTED
        val isChanged = !codePoints.contentEquals(tableChars.storage)
        if (!isChanged && next == null && faces == null) systemStore.isRevalidated = true
        faces = next
        replacedChars = tableChars
        tableChars = CodePointArray(codePoints)
        charsKey = setKey(showAll, next)
        updateShown()
        return if (isChanged) LoadResult.CHANGED else LoadResult.UNCHANGED
    }

    private fun updateShown() {
        val codePoints = if (userConfig.showUnsupportedChars) null else tableChars.storage
        shown.codePoints = codePoints
        if (faces == null) unicodeStorage.search.shown.codePoints = codePoints
    }

    fun loadBlocks(tasks: Tasks, onLoaded: () -> Unit) {
        val chars = tableChars
        val showAll = userConfig.showUnsupportedChars
        val faces = faces
        val generation = storeOf(faces).generation.incrementAndGet()
        val localGeneration = loadGeneration.incrementAndGet()
        tasks.start(Threads.workers, { buildBlocks(chars, showAll, faces, generation, localGeneration) }) { onLoaded() }
    }

    private fun buildCache(chars: CodePointArray, showAll: Boolean, faces: CharFaces?): TableCache {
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
            fillBlockIcons(block, source, data, chars.storage, icons, iconFlags, index * BlockList.ICON_SLOTS, showAll, faces, iconPaint)
        }
        val scale = ScrollScale.create(chars.storage, filteredBlocks, data)
        val list = BlockList(filteredBlocks, icons, iconFlags, types, labels)
        return TableCache(chars.storage, abbreviations.ifEmpty { unicodeStorage.getAbbreviations() }, list, scale)
    }

    private fun buildBlocks(chars: CodePointArray, showAll: Boolean, faces: CharFaces?, generation: Int, localGeneration: Int) {
        val cache = buildCache(chars, showAll, faces)
        synchronized(blocksLock) {
            if (localGeneration != loadGeneration.get()) return
            blockList = cache.blockList
            blockTitles = cache.blockTitles
            scrollScale = cache.scrollScale
            loadedKey = setKey(showAll, faces)
        }
        storeOf(faces).save(unicodeStorage, cache, showAll, faces, generation)
    }

    private fun fillBlockIcons(block: Block, source: BlockIconSource?, data: UnicodeData, chars: IntArray, out: IntArray, outFlags: ByteArray, offset: Int, showAll: Boolean, faces: CharFaces?, paint: Paint) {
        var size = 0
        if (source != null) {
            val codePoints = source.codePoints
            val rendered = BooleanArray(codePoints.size)
            for (index in codePoints.indices) {
                val flags = source.flags[index].toInt()
                rendered[index] = hasIconGlyph(faces, paint, codePoints[index], flags and BlockList.FLAG_MARK != 0)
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

    private fun hasIconGlyph(faces: CharFaces?, paint: Paint, codePoint: Int, mark: Boolean): Boolean {
        if (faces != null && faces.imported.any { it.covers(codePoint) }) return true
        if (faces?.isSystemOn == false) return false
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
        private const val PREVIEW_SIZE = 256
        private const val CACHE_FORMAT = 3
        private const val LABEL_CACHE_SIZE = 8192
        private const val EM_MEASURE_SIZE = 100f
        private val systemStore = Store("table")
        private val fontStore = Store("table-fonts")

        fun preload(storage: UnicodeStorage, showAll: Boolean) {
            val task = FutureTask { systemStore.read(storage, showAll, null) }
            systemStore.snapshot = Snapshot(setKey(showAll, null), task::get)
            Thread({
                task.run()
                if (task.get() == null) storage.data()
            }, "table-cache").start()
        }

        private class Snapshot(val key: String, val cache: () -> TableCache?)

        private class Store(private val name: String) {
            val generation = AtomicInteger()
            private val writeLock = Any()
            @Volatile
            var isRevalidated = false
            @Volatile
            var snapshot: Snapshot? = null

            fun load(storage: UnicodeStorage, showAll: Boolean, faces: CharFaces?): TableCache? {
                val key = setKey(showAll, faces)
                val snapshot = snapshot
                if (snapshot?.key == key) return snapshot.cache()
                return read(storage, showAll, faces)?.also { cache -> this.snapshot = Snapshot(key) { cache } }
            }

            fun read(storage: UnicodeStorage, showAll: Boolean, faces: CharFaces?) = TableCache.read(file(storage), fileKey(storage, showAll, faces))

            fun save(storage: UnicodeStorage, cache: TableCache, showAll: Boolean, faces: CharFaces?, generation: Int) {
                val isLatest = synchronized(writeLock) {
                    (generation == this.generation.get()).also { if (it) snapshot = Snapshot(setKey(showAll, faces)) { cache } }
                }
                if (!isLatest) return
                isRevalidated = true
                val file = file(storage)
                file.parentFile?.mkdirs()
                synchronized(writeLock) {
                    if (generation == this.generation.get()) cache.write(file, fileKey(storage, showAll, faces))
                }
            }

            private fun file(storage: UnicodeStorage) = File(storage.cacheDir, name)
        }

        private fun storeOf(faces: CharFaces?) = if (faces == null) systemStore else fontStore

        private fun setKey(showAll: Boolean, faces: CharFaces?) = if (faces == null) "$showAll" else "$showAll;${faces.charsKey}"

        private fun needsSystemChars(faces: CharFaces?, showAll: Boolean) = faces != null && faces.isSystemOn && !showAll

        private class Preview(val codePoints: IntArray, val end: Int, val abbreviations: Map<CodePoint, String>)

        private fun fileKey(storage: UnicodeStorage, showAll: Boolean, faces: CharFaces?) =
            "$CACHE_FORMAT;$showAll;${Build.FINGERPRINT};${storage.buildKey}" + if (faces == null) "" else ";${faces.charsKey}"
    }
}
