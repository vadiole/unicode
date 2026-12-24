package vadiole.unicode.data.config

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executor
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import vadiole.unicode.R
import vadiole.unicode.data.CodePoint
import vadiole.unicode.data.Threads
import vadiole.unicode.data.font.CharFace
import vadiole.unicode.data.font.CharFaces
import vadiole.unicode.data.font.FontEntry
import vadiole.unicode.data.font.FontFile
import vadiole.unicode.data.font.FontList
import vadiole.unicode.data.font.NoCharactersException

class FontMessage(private val text: Int, private val arg: String? = null, val isSpoken: Boolean = false) {
    fun text(context: Context): String = when {
        text == R.string.fonts_error_size -> context.getString(text, Formatter.formatShortFileSize(context, FontRepository.MAX_FILE_SIZE))
        arg == null -> context.getString(text)
        else -> context.getString(text, arg)
    }
}

class FontRepository(private val context: Context, private val userConfig: UserConfig) {
    interface Listener {
        fun onFontListChanged() = Unit
        fun onFacesChanged() = Unit
        fun onFontMessage() = Unit
    }

    private class Loaded(val faces: Map<String, CharFace>, val broken: Set<String>)

    private class RejectedFontException(val reason: Int) : IOException()

    private class Imported(val id: String, val name: String, val face: CharFace)

    private class Removal(val entry: FontEntry, val index: Int, val before: FontList)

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
    private var isStarting = false

    var isImporting = false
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

    fun import(uri: Uri) {
        finishRemoval()
        val ids = list.fonts.map { it.id }
        val request = ++importRequest
        isImporting = true
        notifyListeners { it.onFontListChanged() }
        Thread({
            val result = runCatching { readImport(uri, request, ids) }
            Threads.main.execute { finishImport(request, result) }
        }, "font-import").start()
    }

    private fun readImport(uri: Uri, request: Int, ids: List<String>): Imported {
        deleteStrays(ids)
        val temp = File(directory, "$TEMP_PREFIX$request")
        try {
            val id = try {
                directory.mkdirs()
                copy(uri, temp, request)
            } catch (e: RejectedFontException) {
                throw e
            } catch (e: Exception) {
                throw RejectedFontException(R.string.fonts_error_copy)
            }
            val font = try {
                FontFile.read(temp)
            } catch (e: NoCharactersException) {
                throw RejectedFontException(R.string.fonts_error_no_characters)
            } catch (e: IOException) {
                throw RejectedFontException(R.string.fonts_error_unreadable)
            }
            val typeface = typefaceOf(temp)
            tryDrawing(typeface, font.coverage.sample(TRIAL_CHARS))
            if (!temp.renameTo(fileOf(id))) throw RejectedFontException(R.string.fonts_error_copy)
            return Imported(id, font.name ?: fileName(uri), CharFace(id, typefaceOf(fileOf(id)), font.coverage))
        } finally {
            temp.delete()
        }
    }

    private fun copy(uri: Uri, target: File, request: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        var size = 0L
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
        input.use {
            target.outputStream().use { output ->
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    if (size > MAX_FILE_SIZE) throw RejectedFontException(R.string.fonts_error_size)
                    if (request != importRequest) throw IOException()
                    digest.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        }
        return digest.digest().take(8).joinToString("") { "%02x".format(it) }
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

    private fun finishImport(request: Int, result: Result<Imported>) {
        if (request != importRequest) return
        isImporting = false
        val font = result.getOrElse { error ->
            show(FontMessage((error as? RejectedFontException)?.reason ?: R.string.fonts_error_unreadable))
            notifyListeners { it.onFontListChanged() }
            return
        }
        val known = list.indexOf(font.id) >= 0
        when {
            !known && list.fonts.size == FontList.MAX_SIZE -> {
                fileOf(font.id).delete()
                show(FontMessage(R.string.fonts_limit))
                notifyListeners { it.onFontListChanged() }
                return
            }
            known && font.id !in broken -> show(FontMessage(R.string.fonts_already_added, font.name))
            else -> show(FontMessage(R.string.fonts_added_status, font.name, isSpoken = true))
        }
        broken.remove(font.id)
        loaded[font.id] = font.face
        added = font.id
        change(list.add(FontEntry(font.id, font.name, isOn = true)))
    }

    fun show(message: FontMessage) {
        this.message = message
        notifyListeners { it.onFontMessage() }
    }

    fun takeMessage(): FontMessage? = message.also { message = null }

    fun takeAdded(): String? = added.also { added = null }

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
        const val MAX_FILE_SIZE = 64_000_000L
        private const val MAX_CRASHES = 2
        private const val TEMP_PREFIX = "import-"
        private const val TRIAL_CHARS = 64
        private const val TRIAL_SIZE = 64
    }
}
