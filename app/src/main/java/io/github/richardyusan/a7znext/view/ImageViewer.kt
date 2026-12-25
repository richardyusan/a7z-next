package io.github.richardyusan.a7znext.view

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import io.github.richardyusan.a7znext.lang.Ids
import io.github.richardyusan.a7znext.lang.Lang
import io.github.richardyusan.a7znext.lang.tr
import io.github.richardyusan.a7znext.logic.App
import io.github.richardyusan.a7znext.logic.FileTypes
import io.github.richardyusan.a7znext.logic.FolderRef
import io.github.richardyusan.a7znext.logic.PropertiesDialog
import io.github.richardyusan.a7znext.logic.Screen
import io.github.richardyusan.a7znext.logic.run
import io.github.richardyusan.a7znext.logic.sizeInfo
import io.github.richardyusan.a7znext.logic.startViewer
import io.github.richardyusan.a7znext.logic.uriFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class Picture(val bitmap: Bitmap?, val drawable: Drawable?, val width: Int, val height: Int, val file: File, val fileSize: Long)

/** Decoding of images with limited size */
object ImageLoader {
    private const val MAX_SIDE = 4096

    fun load(file: File, maxSide: Int = MAX_SIDE): Picture {
        val size = file.length()
        // animated images
        if (Build.VERSION.SDK_INT >= 28 && maxSide == MAX_SIDE && FileTypes.ext(file.name) in setOf("gif", "webp")) {
            var w = 0
            var h = 0
            val d = runCatching {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    w = info.size.width
                    h = info.size.height
                    val m = maxOf(w, h)
                    if (m > MAX_SIDE) decoder.setTargetSize(maxOf(1, w * MAX_SIDE / m), maxOf(1, h * MAX_SIDE / m))
                }
            }.getOrNull()
            if (d is AnimatedImageDrawable) return Picture(null, d, w, h, file, size)
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) throw IOException(tr("Cannot read the image"))
        val w = o.outWidth
        val h = o.outHeight
        var sample = 1
        while (maxOf(w, h) / sample > maxSide * if (maxSide < 1000) 2 else 1) sample *= 2
        val b = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException(tr("Cannot read the image"))
        val m = orientation(file)
        val rotated = if (m == null) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
        val swap = (rotated.width > rotated.height) != (b.width > b.height)
        return Picture(rotated, null, if (swap) h else w, if (swap) w else h, file, size)
    }

    private fun orientation(file: File): Matrix? {
        if (FileTypes.ext(file.name) !in setOf("jpg", "jpeg", "jfif", "webp")) return null
        val v = runCatching { ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
        val m = Matrix()
        when (v) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            else -> return null
        }
        return m
    }

    // ---------- thumbnails for list of files ----------

    private val cache = object : LruCache<String, Bitmap>(24 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val bad = HashSet<String>()
    private val gate = kotlinx.coroutines.sync.Semaphore(3)

    fun cached(key: String): Bitmap? = cache.get(key)

    suspend fun thumbnail(path: String, key: String, side: Int): Bitmap? {
        cache.get(key)?.let { return it }
        if (key in bad) return null
        gate.acquire()
        try {
            return withContext(Dispatchers.IO) {
                val b = runCatching { load(File(path), side).bitmap }.getOrNull()
                val small = b?.let { if (maxOf(it.width, it.height) <= side * 3 / 2) it else scale(it, side) }
                if (small != null) cache.put(key, small) else synchronized(bad) { bad += key }
                small
            }
        } finally {
            gate.release()
        }
    }

    private fun scale(b: Bitmap, side: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        return Bitmap.createScaledBitmap(b, maxOf(1, b.width * side / m), maxOf(1, b.height * side / m), true)
    }
}

/** Images of the folder or archive. Images of archives are extracted to temporary folder one by one. */
class ImageSource(
    private val app: App, private val folder: FolderRef, private val indices: List<Int>,
    val names: List<String>, private val dir: String,
) {
    val count get() = names.size

    /** the last image that was shown */
    var current = -1
    var wasChanged = false
    private val temps = HashMap<Int, String>()
    private val files = HashMap<Int, File>()
    private val lock = Mutex()
    private val cache = LruCache<Int, Picture>(3)
    val isArchive get() = !folder.isFs
    val isDirect get() = folder.isFs && folder.engine === app.engine

    fun fullPath(k: Int) = dir + names[k]

    suspend fun file(k: Int): File = lock.withLock {
        files[k]?.takeIf { it.exists() }?.let { return it }
        val direct = File(dir + names[k])
        if (isDirect) return direct.also { files[k] = it }
        val temp = app.newTempDir()
        val res = app.run(folder.engine, names[k], showErrors = false, showProgress = false) { op ->
            folder.engine.opCopyTo(op.handle, folder.handle, intArrayOf(indices[k]), temp, move = false, test = false, streamMode = false, hashMethods = emptyArray())
        }
        val f = withContext(Dispatchers.IO) {
            app.takeOwnership(temp, folder.engine)
            File(temp).listFiles()?.firstOrNull { it.isFile }
        }
        if (f == null) {
            app.deleteTemp(temp, folder.engine)
            throw IOException(res.messages.firstOrNull() ?: res.errorText.ifEmpty { app.errorText(res.code) })
        }
        temps[k] = temp
        files[k] = f
        f
    }

    suspend fun load(k: Int): Picture {
        cache.get(k)?.let { return it }
        val f = file(k)
        val p = withContext(Dispatchers.IO) { ImageLoader.load(f) }
        cache.put(k, p)
        return p
    }

    suspend fun close() {
        for (t in temps.values) app.deleteTemp(t, folder.engine)
        temps.clear()
    }
}

class ImageViewer(val app: App, val source: ImageSource, val start: Int) : Screen<Unit>() {
    var page by mutableIntStateOf(start)
    var showBars by mutableStateOf(true)
    val rotations = HashMap<Int, androidx.compose.runtime.MutableIntState>()
    /** images that were deleted */
    var pages by mutableStateOf(List(source.count) { it })
        private set

    fun rotation(k: Int) = rotations.getOrPut(k) { mutableIntStateOf(0) }
    val currentImage get() = pages.getOrElse(page) { -1 }

    fun rotate() {
        rotation(currentImage).let { it.intValue += 90 }
    }

    suspend fun delete() {
        val k = currentImage
        if (k < 0 || source.isArchive) return
        val path = source.fullPath(k)
        if (!app.confirm(Lang[Ids.IDS_CONFIRM_FILE_DELETE], Lang.format(Ids.IDS_WANT_TO_DELETE_FILE, source.names[k]))) return
        val e = if (source.isDirect) app.engine else app.rootEngine ?: return
        val errno = withContext(Dispatchers.IO) { e.fileDelete(path) }
        if (errno != 0) return app.errno(errno, path)
        app.scanMedia(path)
        source.wasChanged = true
        val list = pages.toMutableList().also { it.remove(k) }
        if (list.isEmpty()) return close(Unit)
        page = minOf(page, list.size - 1)
        pages = list
    }

    suspend fun share() {
        val f = source.file(currentImage)
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
            .putExtra(android.content.Intent.EXTRA_STREAM, app.uriFor(f.path)).setType(FileTypes.mime(f.name))
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        app.context.startActivity(
            android.content.Intent.createChooser(intent, tr("Share")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    suspend fun info() {
        val k = currentImage
        val p = source.load(k)
        val list = ArrayList<Pair<String, String>>()
        list += Lang[Ids.IDS_PROP_NAME] to source.names[k]
        list += Lang[Ids.IDS_PROP_PATH] to source.fullPath(k)
        list += Lang[Ids.IDS_PROP_SIZE] to sizeInfo(p.fileSize)
        list += tr("Dimensions") to "${p.width} x ${p.height}"
        withContext(Dispatchers.IO) {
            runCatching {
                val e = ExifInterface(p.file.path)
                fun add(name: String, tag: String, suffix: String = "") = e.getAttribute(tag)?.trim()?.takeIf { it.isNotEmpty() }?.let { list += name to it + suffix }
                add(tr("Date taken"), ExifInterface.TAG_DATETIME)
                val model = listOfNotNull(e.getAttribute(ExifInterface.TAG_MAKE), e.getAttribute(ExifInterface.TAG_MODEL)).joinToString(" ").trim()
                if (model.isNotEmpty()) list += tr("Camera model") to model
                add(tr("Aperture"), ExifInterface.TAG_F_NUMBER)
                add(tr("Exposure time"), ExifInterface.TAG_EXPOSURE_TIME, " s")
                add("ISO", ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                e.latLong?.let { (lat, lon) -> list += tr("Location") to "$lat, $lon" }
            }
        }
        app.show(PropertiesDialog(Lang[Ids.IDS_PROPERTIES], list))
    }

    suspend fun openOutside() {
        val f = source.file(currentImage)
        app.startViewer(f.path, f.name)
    }
}
