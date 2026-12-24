package vadiole.unicode.data.config

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.concurrent.CancellationException
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.zip.ZipException
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.Threads
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.data.font.FontArchive
import vadiole.unicode.data.font.FontEntry
import vadiole.unicode.data.font.FontFile
import vadiole.unicode.data.font.FontList
import vadiole.unicode.data.font.FontTooLargeException
import vadiole.unicode.data.font.NoCharactersException
import vadiole.unicode.data.font.NotAFontException
import vadiole.unicode.data.font.UnreadableFontException
import vadiole.unicode.data.font.UnsafeArchiveException
import vadiole.unicode.ui.common.formatNumber

class FontMessage private constructor(private val parts: List<Part>) {
    private class Part(val text: Int, val arg: String?, val count: Int)

    constructor(text: Int, arg: String? = null) : this(listOf(Part(text, arg, -1)))

    fun text(context: Context): String = parts.joinToString("\n") { part ->
        when {
            part.text == R.string.fonts_error_size -> context.getString(part.text, Formatter.formatShortFileSize(context, FontArchive.MAX_FONT_SIZE))
            part.count >= 0 -> context.resources.getQuantityString(part.text, part.count, context.resources.formatNumber(part.count))
            part.arg == null -> context.getString(part.text)
            else -> context.getString(part.text, part.arg)
        }
    }

    class Builder {
        private val parts = ArrayList<Part>()

        private fun add(text: Int, arg: String?) = apply { parts.add(Part(text, arg, -1)) }

        fun count(one: Int, many: Int, names: List<String>) = apply {
            when (names.size) {
                0 -> Unit
                1 -> add(one, names[0])
                else -> count(many, names.size)
            }
        }

        fun count(text: Int, count: Int) = apply { if (count > 0) parts.add(Part(text, null, count)) }

        fun build(): FontMessage? = if (parts.isEmpty()) null else FontMessage(parts)
    }
}

class OpenedFile(val uri: Uri, val type: String?, val isShared: Boolean)

class FontRepository(private val context: Context, private val userConfig: UserConfig) {
    interface Listener {
        fun onFontListChanged() = Unit
        fun onFacesChanged() = Unit
        fun onFontMessage() = Unit
        fun onImportChanged() = Unit
        fun onNoFonts() = Unit
    }

    private class Loaded(val faces: Map<String, CharFace>, val broken: Set<String>)

    private class RejectedFontException(val reason: Int) : IOException()

    private class Found(val id: String, val name: String, val face: CharFace?)

    private class Batch(val found: List<Found>, val notFonts: Int, val failed: Int, val overflow: Int, val error: Int?, val isEmptyArchive: Boolean)

    private class Removal(val entry: FontEntry, val index: Int, val before: FontList)

    private class Import(val uris: List<Uri>, var opened: OpenedFile?)

    private val directory = File(context.filesDir, "fonts")
    private val listeners = ArrayList<Listener>()
    private val executor: Executor = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { task -> Thread(task, "fonts") }
    private val loaded = HashMap<String, CharFace>()
    private val broken = HashSet<String>()
    private val loadGuard = CrashCounter(File(directory, "loading"))
    private val startGuard = CrashCounter(File(directory, "starting"))
    private var current = FontList.decode(userConfig.characterFonts)
    private var previewed: FontList? = null
    private var currentFaces: CharFaces? = null
    private var faceRequest = 0
    @Volatile
    private var importRequest = 0
    private var startup: FutureTask<Loaded>? = null
    private var message: FontMessage? = null
    private var added: String? = null
    private var removal: Removal? = null
    private val queued = ArrayDeque<Import>()
    private var opened: OpenedFile? = null
    private var noFonts: OpenedFile? = null
    private var isStarting = false

    var isImporting = false
        private set
    var importsMany = false
        private set
    val list: FontList
        get() = finishStartup().let { current }
    val faces: CharFaces?
        get() = finishStartup().let { currentFaces }
    val isPreview: Boolean
        get() = previewed != null

    init {
        if (current.fonts.any { it.isOn } && (loadGuard.count() >= MAX_CRASHES || startGuard.count() >= MAX_CRASHES)) {
            current = current.fonts.fold(current.withSystem(true)) { list, font -> list.with(font.id, isOn = false) }
            save()
            loadGuard.clear()
            startGuard.clear()
            message = FontMessage(R.string.fonts_turned_off)
        }
    }

    fun preload() {
        val removed = userConfig.removedFont
        if (removed != null) {
            userConfig.removedFont = null
            if (current.indexOf(removed) < 0) executor.execute { fileOf(removed).delete() }
        }
        val fonts = current.fonts
        if (fonts.isEmpty()) return
        val task = FutureTask {
            deleteStrays(fonts.map { it.id })
            loadAtStart(fonts)
        }
        startup = task
        Thread(task, "font-cache").start()
    }

    private fun loadAtStart(fonts: List<FontEntry>): Loaded {
        val enabled = fonts.filter { it.isOn }
        val missing = fonts.filterNot { it.isOn || fileOf(it.id).exists() }.map { it.id }
        if (enabled.isEmpty()) return Loaded(emptyMap(), missing.toSet())
        loadGuard.enter()
        val result = load(enabled.map { it.id })
        loadGuard.clear()
        return Loaded(result.faces, result.broken + missing)
    }

    private fun finishStartup() {
        val task = startup ?: return
        startup = null
        accept(task.get())
        currentFaces = facesOf(current)
    }

    private fun accept(result: Loaded) {
        loaded.putAll(result.faces)
        broken.addAll(result.broken)
        current = current.without(broken)
        previewed = previewed?.without(broken)
    }

    private fun load(ids: List<String>): Loaded {
        val faces = HashMap<String, CharFace>()
        val broken = HashSet<String>()
        for (id in ids) {
            val face = try {
                val file = fileOf(id)
                CharFace(id, typefaceOf(file), FontFile.read(file).coverage)
            } catch (e: IOException) {
                null
            }
            if (face == null) broken.add(id) else faces[id] = face
        }
        return Loaded(faces, broken)
    }

    private fun typefaceOf(file: File): Typeface {
        val typeface = try {
            Typeface.createFromFile(file)
        } catch (e: RuntimeException) {
            throw RejectedFontException(R.string.fonts_error_unreadable)
        }
        if (typeface == null || typeface == Typeface.DEFAULT) throw RejectedFontException(R.string.fonts_error_unreadable)
        return typeface
    }

    private fun fileOf(id: String) = File(directory, id)

    fun isBroken(id: String) = finishStartup().let { id in broken }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    fun setSystemOn(isOn: Boolean) = change(list.withSystem(isOn))

    fun setOn(id: String, isOn: Boolean) = change(list.with(id, isOn))

    fun move(id: String, to: Int) = change(list.move(id, to))

    fun remove(id: String) {
        finishRemoval()
        val list = list
        val index = list.indexOf(id)
        if (index < 0) return
        removal = Removal(list.fonts[index], index, list)
        userConfig.removedFont = id
        change(list.remove(id))
    }

    fun undoRemoval(): String? {
        val removal = removal ?: return null
        this.removal = null
        userConfig.removedFont = null
        val id = removal.entry.id
        val list = list
        if (list.indexOf(id) < 0) change(if (list.encode() == removal.before.remove(id).encode()) removal.before else list.insert(removal.index, removal.entry))
        return id
    }

    fun finishRemoval() {
        val id = removal?.entry?.id ?: return
        removal = null
        if (list.indexOf(id) < 0) {
            loaded.remove(id)
            broken.remove(id)
            fileOf(id).delete()
        }
        userConfig.removedFont = null
    }

    fun preview(list: FontList?) {
        if (list == null && previewed == null) return
        previewed = list?.without(broken)
        resolveFaces()
    }

    private fun change(next: FontList) {
        previewed = null
        current = next.without(broken)
        save()
        notifyListeners { it.onFontListChanged() }
        resolveFaces()
    }

    private fun save() {
        userConfig.characterFonts = current.encode()
    }

    private fun resolveFaces() {
        val request = ++faceRequest
        val target = previewed ?: current
        val missing = target.fonts.filter { it.isOn && it.id !in loaded }.map { it.id }
        if (missing.isEmpty()) {
            publish(facesOf(target))
            return
        }
        executor.execute {
            val result = load(missing)
            Threads.main.execute {
                accept(result)
                if (result.broken.isNotEmpty()) {
                    save()
                    notifyListeners { it.onFontListChanged() }
                }
                if (request == faceRequest) publish(facesOf(previewed ?: current))
            }
        }
    }

    private fun facesOf(list: FontList): CharFaces? {
        val imported = list.fonts.mapNotNull { font -> if (font.isOn) loaded[font.id] else null }
        return if (imported.isEmpty()) null else CharFaces(list.isSystemOn, imported)
    }

    private fun publish(faces: CharFaces?) {
        val known = currentFaces
        if (faces == null || known == null || !faces.isSame(known)) currentFaces = faces
        notifyListeners { it.onFacesChanged() }
    }

    private inline fun notifyListeners(event: (Listener) -> Unit) {
        for (listener in listeners.toTypedArray()) event(listener)
    }

    fun import(uris: List<Uri>, opened: OpenedFile? = null) {
        if (uris.isEmpty()) return
        if (isImporting) {
            queued.add(Import(uris, opened))
            return
        }
        finishRemoval()
        val list = list
        val ids = list.fonts.map { it.id }
        val known = ids.filterNot { it in broken }.toSet()
        val room = FontList.MAX_SIZE - ids.size
        val request = ++importRequest
        isImporting = true
        importsMany = uris.size > 1
        this.opened = opened
        notifyListeners { it.onFontListChanged() }
        Thread({
            val result = runCatching { readImport(uris, request, ids, known, room) }
            Threads.main.execute { finishImport(request, result) }
        }, "font-import").start()
    }

    private fun readImport(uris: List<Uri>, request: Int, ids: List<String>, known: Set<String>, room: Int): Batch {
        deleteStrays(ids)
        directory.mkdirs()
        val check = { if (request != importRequest) throw CancellationException() }
        val found = ArrayList<Found>()
        var left = room
        var notFonts = 0
        var failed = 0
        var overflow = 0
        var error: Int? = null
        var hasEmptyArchive = false
        fun accept(file: File, id: String, font: FontFile, fallbackName: String) {
            val name = font.name ?: fallbackName
            if (id in known || found.any { it.id == id }) {
                found.add(Found(id, name, null))
                return
            }
            if (left <= 0) {
                overflow++
                return
            }
            tryDrawing(typefaceOf(file), font.coverage.sample(TRIAL_CHARS))
            if (!file.renameTo(fileOf(id))) throw RejectedFontException(R.string.fonts_error_copy)
            found.add(Found(id, name, CharFace(id, typefaceOf(fileOf(id)), font.coverage)))
            left--
        }
        for (uri in uris) {
            check()
            try {
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
                BufferedInputStream(input, 1 shl 16).use { stream ->
                    val header = ByteArray(4)
                    stream.mark(header.size)
                    var size = 0
                    while (size < header.size) {
                        val read = stream.read(header, size, header.size - size)
                        if (read < 0) break
                        size += read
                    }
                    stream.reset()
                    if (FontArchive.isArchive(header, size)) {
                        if (uris.size == 1) Threads.main.execute { onArchiveFound(request) }
                        val archive = FontArchive.read(stream, directory, "$TEMP_PREFIX$request-", check = check)
                        try {
                            failed += archive.failed
                            if (!archive.hasFontFiles) {
                                hasEmptyArchive = true
                                notFonts++
                                error = R.string.fonts_error_no_fonts
                            }
                            val archiveName = if (archive.fonts.any { it.font.name == null }) fileName(uri) else ""
                            for (entry in archive.fonts) {
                                check()
                                try {
                                    accept(entry.file, entry.id, entry.font, archiveName)
                                } catch (e: IOException) {
                                    failed++
                                }
                            }
                        } finally {
                            for (entry in archive.fonts) entry.file.delete()
                        }
                    } else {
                        val temp = File(directory, "$TEMP_PREFIX$request")
                        try {
                            val id = temp.outputStream().use { FontArchive.copy(stream, it, FontArchive.MAX_FONT_SIZE, check) }
                            accept(temp, id, FontFile.read(temp), fileName(uri))
                        } finally {
                            temp.delete()
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is NotAFontException) notFonts++ else failed++
                error = when (e) {
                    is FontTooLargeException -> R.string.fonts_error_size
                    is NoCharactersException -> R.string.fonts_error_no_characters
                    is UnreadableFontException -> R.string.fonts_error_unreadable
                    is RejectedFontException -> e.reason
                    is UnsafeArchiveException, is ZipException -> R.string.fonts_error_archive
                    else -> R.string.fonts_error_copy
                }
            }
        }
        val isSingle = uris.size == 1
        return Batch(found, notFonts, failed, overflow, if (isSingle) error else null, isSingle && hasEmptyArchive)
    }

    private fun onArchiveFound(request: Int) {
        if (request != importRequest || importsMany) return
        importsMany = true
        notifyListeners { it.onImportChanged() }
    }

    private fun tryDrawing(typeface: Typeface, codePoints: IntArray) {
        val bitmap = Bitmap.createBitmap(TRIAL_SIZE, TRIAL_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = TRIAL_SIZE * 0.75f
        }
        for (codePoint in codePoints) canvas.drawText(CodePoint(codePoint).char, 0f, TRIAL_SIZE * 0.75f, paint)
        bitmap.recycle()
    }

    private fun fileName(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        return FontFile.cleanName(name.orEmpty().substringBeforeLast('.')) ?: "Font"
    }

    private fun finishImport(request: Int, result: Result<Batch>) {
        if (request != importRequest) return
        isImporting = false
        val opened = opened
        this.opened = null
        applyImport(result, opened)
        queued.poll()?.let { import(it.uris, it.opened) }
    }

    private fun applyImport(result: Result<Batch>, opened: OpenedFile?) {
        val batch = result.getOrElse {
            notifyListeners { it.onFontListChanged() }
            show(FontMessage(R.string.fonts_error_copy))
            return
        }
        if (opened != null && batch.isEmptyArchive) {
            noFonts = opened
            notifyListeners { it.onFontListChanged() }
            notifyListeners { it.onNoFonts() }
            return
        }
        val list = list
        var next = list
        val added = ArrayList<String>()
        val already = ArrayList<String>()
        var limited = batch.overflow
        for (font in batch.found) {
            val index = next.indexOf(font.id)
            if (index < 0 && font.face == null) continue
            if (index < 0 && next.fonts.size >= FontList.MAX_SIZE) {
                if (font.face != null) fileOf(font.id).delete()
                limited++
                continue
            }
            val name = next.fonts.getOrNull(index)?.name ?: font.name
            if (index >= 0 && font.id !in broken) already.add(name) else added.add(name)
            broken.remove(font.id)
            font.face?.let { loaded[font.id] = it }
            next = next.add(FontEntry(font.id, font.name, isOn = true))
            this.added = font.id
        }
        val isOnlyLimited = added.isEmpty() && already.isEmpty() && batch.notFonts == 0 && batch.failed == 0
        val message = when {
            batch.error != null -> FontMessage(batch.error)
            limited > 0 && isOnlyLimited -> FontMessage(R.string.fonts_limit)
            else -> FontMessage.Builder()
                .count(R.string.fonts_added_status, R.plurals.fonts_added_count, added)
                .count(R.string.fonts_already_added, R.plurals.fonts_already_added_count, already)
                .count(R.plurals.fonts_skipped_limit, limited)
                .count(R.plurals.fonts_skipped_not_fonts, batch.notFonts)
                .count(R.plurals.fonts_skipped_failed, batch.failed)
                .build()
        }
        if (next !== list) change(next) else notifyListeners { it.onFontListChanged() }
        message?.let(::show)
    }

    fun show(message: FontMessage) {
        this.message = message
        notifyListeners { it.onFontMessage() }
    }

    fun takeMessage(): FontMessage? = message.also { message = null }

    fun takeAdded(): String? = added.also { added = null }

    fun takeNoFonts(): OpenedFile? = noFonts.also { noFonts = null }

    fun forgetOpenedFiles() {
        opened = null
        noFonts = null
        for (import in queued) import.opened = null
    }

    fun onScreenStarting() {
        if (faces == null) return
        isStarting = true
        startGuard.enter()
    }

    fun onScreenStarted() {
        if (!isStarting) return
        isStarting = false
        startGuard.clear()
    }

    private fun deleteStrays(ids: List<String>) {
        directory.listFiles()?.forEach { file ->
            if (file.name !in ids && file.name != loadGuard.name && file.name != startGuard.name) file.delete()
        }
    }

    private class CrashCounter(private val file: File) {
        val name: String
            get() = file.name

        fun count(): Int = try {
            if (file.exists()) file.length().toInt() else 0
        } catch (e: SecurityException) {
            0
        }

        fun enter() {
            runCatching { file.appendText(".") }
        }

        fun clear() {
            file.delete()
        }
    }

    companion object {
        private const val MAX_CRASHES = 2
        private const val TEMP_PREFIX = "import-"
        private const val TRIAL_CHARS = 64
        private const val TRIAL_SIZE = 64
    }
}
