package by.belgeeby.linkbridge.car

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Bundle
import android.util.AtomicFile
import android.view.Display
import android.widget.Toast
import java.io.File

class WallpaperPickerActivity : Activity() {
    companion object {
        const val PREFS = "belgee_menu_appearance"
        const val KEY = "wallpaperRevision"
        private const val REQUEST_IMAGE = 401

        private fun storage(context: Context) = AtomicFile(
            File(context.filesDir, "belgee_custom_wallpaper.jpg")
        )

        fun launch(context: Context) {
            val intent = Intent(context, WallpaperPickerActivity::class.java)
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val options = ActivityOptions.makeBasic()
                .setLaunchDisplayId(Display.DEFAULT_DISPLAY)
            context.startActivity(intent, options.toBundle())
        }

        // Shared import path for the gallery on the car display.
        fun saveFromUri(context: Context, uri: android.net.Uri): Boolean {
            val app = context.applicationContext
            return try {
                val bitmap = ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(app.contentResolver, uri)
                ) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val ratio = minOf(1.0, 2560.0 / maxOf(w, h))
                    decoder.setTargetSize(
                        (w * ratio).toInt().coerceAtLeast(1),
                        (h * ratio).toInt().coerceAtLeast(1)
                    )
                }
                try {
                    val file = storage(app)
                    val stream = file.startWrite()
                    try {
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream))
                        file.finishWrite(stream)
                    } catch (e: Exception) {
                        file.failWrite(stream)
                        throw e
                    }
                } finally {
                    bitmap.recycle()
                }
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putLong(KEY, System.currentTimeMillis()).apply()
                true
            } catch (_: Exception) {
                false
            }
        }

        fun reset(context: Context) {
            storage(context).delete()
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().remove(KEY).apply()
        }

        fun load(context: Context, atlasMenu: Boolean): Bitmap? {
            return try {
                val source = storage(context).openRead().use {
                    BitmapFactory.decodeStream(it)
                } ?: return null
                val targetWidth = if (atlasMenu) 1920 else 1760
                val targetHeight = 720
                val cropWidth: Int
                val cropHeight: Int
                if (source.width.toLong() * targetHeight >
                    source.height.toLong() * targetWidth) {
                    cropWidth = (source.height.toLong() * targetWidth / targetHeight)
                        .toInt().coerceIn(1, source.width)
                    cropHeight = source.height
                } else {
                    cropWidth = source.width
                    cropHeight = (source.width.toLong() * targetHeight / targetWidth)
                        .toInt().coerceIn(1, source.height)
                }
                val cropped = Bitmap.createBitmap(
                    source,
                    (source.width - cropWidth) / 2,
                    (source.height - cropHeight) / 2,
                    cropWidth, cropHeight
                )
                if (cropped !== source) source.recycle()
                cropped
            } catch (_: Exception) {
                null
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
            }, REQUEST_IMAGE)
        } catch (_: Exception) {
            Toast.makeText(this, "Не удалось открыть выбор фото", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    @Deprecated("System document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMAGE) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            finish()
            return
        }
        val app = applicationContext
        Thread {
            var saved = false
            try {
                val bitmap = ImageDecoder.decodeBitmap(
                    ImageDecoder.createSource(app.contentResolver, uri)
                ) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val ratio = minOf(1.0, 2560.0 / maxOf(w, h))
                    decoder.setTargetSize(
                        (w * ratio).toInt().coerceAtLeast(1),
                        (h * ratio).toInt().coerceAtLeast(1)
                    )
                }
                try {
                    val file = storage(app)
                    val stream = file.startWrite()
                    try {
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, stream))
                        file.finishWrite(stream)
                    } catch (e: Exception) {
                        file.failWrite(stream)
                        throw e
                    }
                } finally {
                    bitmap.recycle()
                }
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putLong(KEY, System.currentTimeMillis()).apply()
                saved = true
            } catch (_: Exception) {
                // Keep the previous wallpaper if importing the image failed.
            }
            runOnUiThread {
                Toast.makeText(this,
                    if (saved) "Обои сохранены" else "Не удалось сохранить фото",
                    Toast.LENGTH_SHORT).show()
                finish()
            }
        }.start()
    }
}
