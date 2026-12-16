package by.belgeeby.linkbridge.car

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/** Gallery rendered in the same car presentation as the launcher. No external picker Activity. */
internal class CarWallpaperGallery private constructor(
    context: Context,
    private val host: FrameLayout,
    card: View,
    private val canChoose: () -> Boolean
) : FrameLayout(context) {
    companion object {
        private const val GALLERY_TAG = "belgee_wallpaper_gallery_v1"
        fun show(host: FrameLayout, card: View, canChoose: () -> Boolean) {
            if (!canChoose()) return
            val old = host.findViewWithTag<View>(GALLERY_TAG) as? CarWallpaperGallery
            if (old != null) {
                if (!old.closed) return
                host.removeView(old)
            }
            val gallery = CarWallpaperGallery(host.context, host, card, canChoose)
            gallery.tag = GALLERY_TAG
            host.addView(gallery, FrameLayout.LayoutParams(-1, -1))
            gallery.refresh()
        }
        fun dismiss(host: FrameLayout) {
            (host.findViewWithTag<View>(GALLERY_TAG) as? CarWallpaperGallery)?.close()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val thumbs = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<Uri, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Uri, value: Bitmap): Int = value.byteCount
    }
    private val resolver = context.applicationContext.contentResolver
    private var closed = false
    private var busy = false
    private var revision = 0
    private val dpScale = resources.displayMetrics.density
    private fun dp(v: Int) = (v * dpScale + .5f).toInt().coerceAtLeast(1)
    private fun rounded(fill: Int, radius: Int, border: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        if (border != Color.TRANSPARENT) setStroke(dp(1), border)
    }
    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(context).apply {
        this.text = value
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }
    private val status = text("Загрузка фотографий…", 13f).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.START }
    private val refreshButton = text("Обновить", 13f, true).apply {
        background = rounded(0xFF29343D.toInt(), 8)
        setOnClickListener { if (!busy) refresh() }
    }
    private val closeButton = text("×", 25f, true).apply {
        background = rounded(0xFF29343D.toInt(), 8)
        contentDescription = "Закрыть галерею"
        setOnClickListener { close() }
    }
    private val photos = mutableListOf<Uri>()
    private val photoAdapter = PhotoAdapter()
    private val grid = GridView(context).apply {
        numColumns = 5
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        horizontalSpacing = dp(6)
        verticalSpacing = dp(6)
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_NEVER
        adapter = photoAdapter
        setOnItemClickListener { _, _, position, _ ->
            photos.getOrNull(position)?.let { choose(it) }
        }
    }

    init {
        // Sibling overlay covers the existing card but leaves child index 0 intact for its animation.
        isClickable = true
        setBackgroundColor(0xB9000000.toInt())
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF101A20.toInt(), 14, 0xFF00C853.toInt())
            setPadding(dp(12), dp(6), dp(12), dp(8))
            clipToOutline = true
            isClickable = true
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(text("Выбрать обои", 16f, true).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(0, -1, 1f))
        header.addView(refreshButton, LinearLayout.LayoutParams(dp(96), -1).apply { marginEnd = dp(6) })
        header.addView(closeButton, LinearLayout.LayoutParams(dp(38), -1))
        content.addView(header, LinearLayout.LayoutParams(-1, dp(36)))
        content.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4); bottomMargin = dp(4) })
        content.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        val w = if (card.width > 0) card.width else (host.width * .85f).toInt().coerceAtLeast(1)
        val h = if (card.height > 0) card.height else -1
        addView(content, FrameLayout.LayoutParams(w, h, Gravity.CENTER))
    }

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    private fun access(): Int = when {
        Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_IMAGES) -> 2
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> 1
        Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> 2
        else -> 0
    }

    private fun refresh() {
        if (closed || busy) return
        val token = ++revision
        photos.clear()
        cache.evictAll()
        photoAdapter.notifyDataSetChanged()
        grid.setSelection(0)
        val permission = access()
        if (permission == 0) {
            status.text = "На телефоне: Настройки → Приложения → BelgeeBY → Разрешения → Фото и видео (или Файлы). Разрешите доступ, затем нажмите «Обновить» здесь."
            return
        }
        status.text = "Загрузка фотографий…"
        refreshButton.isEnabled = false
        worker.execute {
            val result = runCatching {
                val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                val list = ArrayList<Uri>()
                resolver.query(collection, arrayOf(MediaStore.Images.Media._ID), null, null,
                    "${MediaStore.Images.Media.DATE_ADDED} DESC, ${MediaStore.Images.Media._ID} DESC")?.use { cursor ->
                    val id = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    while (!Thread.currentThread().isInterrupted && cursor.moveToNext()) {
                        list.add(ContentUris.withAppendedId(collection, cursor.getLong(id)))
                    }
                } ?: error("MediaStore недоступен")
                list
            }
            main.post {
                if (closed || token != revision) return@post
                refreshButton.isEnabled = true
                result.onSuccess { list ->
                    if (access() == 0) { refresh(); return@onSuccess }
                    photos.addAll(list)
                    photoAdapter.notifyDataSetChanged()
                    status.text = when {
                        list.isEmpty() -> "Нет доступных фотографий. Проверьте разрешение и наличие фото в памяти телефона."
                        permission == 1 -> "Доступны выбранные фото: ${list.size}. Нажмите на фото, чтобы установить обои."
                        else -> "Фотографий: ${list.size}. Нажмите на фото, чтобы установить обои."
                    }
                }.onFailure { status.text = "Не удалось загрузить фотографии. Проверьте разрешения и нажмите «Обновить»." }
            }
        }
    }

    private fun choose(uri: Uri) {
        if (closed || busy || !canChoose()) return
        if (access() == 0) { refresh(); return }
        busy = true
        grid.isEnabled = false
        refreshButton.isEnabled = false
        status.text = "Сохраняем обои…"
        val app = context.applicationContext
        worker.execute {
            val saved = WallpaperPickerActivity.saveFromUri(app, uri)
            main.post {
                if (closed) return@post
                busy = false
                grid.isEnabled = true
                refreshButton.isEnabled = true
                if (saved) close() else status.text = "Не удалось сохранить фото. Попробуйте другое изображение."
            }
        }
    }

    private fun close() {
        dispose()
        host.removeView(this)
    }
    private fun dispose() {
        if (closed) return
        closed = true
        revision++
        worker.shutdownNow()
        thumbs.shutdownNow()
        cache.evictAll()
        photos.clear()
    }
    override fun onDetachedFromWindow() { dispose(); super.onDetachedFromWindow() }

    private inner class PhotoCell : ImageView(this@CarWallpaperGallery.context) {
        var signal: CancellationSignal? = null
        var uri: Uri? = null
        var binding = 0
        init {
            layoutParams = android.widget.AbsListView.LayoutParams(-1, dp(100))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(0xFF26343C.toInt(), 7)
            clipToOutline = true
            isClickable = false
            isFocusable = false
        }
        override fun onDetachedFromWindow() { signal?.cancel(); super.onDetachedFromWindow() }
    }
    private inner class PhotoAdapter : BaseAdapter() {
        override fun getCount() = photos.size
        override fun getItem(position: Int) = photos[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = convertView as? PhotoCell ?: PhotoCell()
            cell.signal?.cancel()
            val uri = getItem(position)
            val binding = ++cell.binding
            val epoch = revision
            cell.uri = uri
            cell.contentDescription = "Фото ${position + 1}"
            cell.setImageDrawable(null)
            val bitmap = cache.get(uri)
            if (bitmap != null) cell.setImageBitmap(bitmap)
            else if (!closed) {
                val signal = CancellationSignal()
                cell.signal = signal
                thumbs.execute {
                    if (signal.isCanceled || Thread.currentThread().isInterrupted) return@execute
                    val image = runCatching { resolver.loadThumbnail(uri, Size(320, 220), signal) }.getOrNull()
                    if (image != null && !signal.isCanceled) main.post {
                        if (!closed && epoch == revision && !signal.isCanceled && access() != 0) {
                            cache.put(uri, image)
                            if (cell.binding == binding && cell.uri == uri) cell.setImageBitmap(image)
                        }
                    }
                }
            }
            return cell
        }
    }
}
