package com.umar.tailly.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File

/**
 * Turns a photo the user picked into a small square file in the app's own storage.
 *
 * A phone camera photo is around 4000 x 3000 pixels and several megabytes. The profile picture is
 * never shown bigger than a thumb, so keeping the original would waste storage and make every
 * screen that shows it slow. We keep a 256 x 256 JPEG instead, which is about 20 KB.
 */
object ProfilePhoto {

    /** Side of the saved square, in pixels. The largest place it shows (Edit profile) is 88dp. */
    private const val SIZE = 256

    /** JPEG quality, 0 to 100. 80 looks the same as the original at this size. */
    private const val QUALITY = 80

    /**
     * Reads [source], cuts the middle square out of it, shrinks it and saves it.
     * Returns the new file, or null if the photo couldn't be read. Call it off the main thread.
     */
    fun save(context: Context, source: Uri): File? = runCatching {
        val resolver = context.contentResolver

        // 1. Ask only for the photo's size (no pixels loaded yet), to know how much to shrink it.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val shortSide = minOf(bounds.outWidth, bounds.outHeight)
        if (shortSide <= 0) return null

        // 2. Load it already shrunk. inSampleSize = 4 loads every 4th pixel each way: 16 times less memory.
        //    This is what stops a huge photo from crashing the app with "out of memory".
        var sample = 1
        while (shortSide / (sample * 2) >= SIZE) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val loaded = resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null

        // 3. Cut out the middle square, then scale it to exactly SIZE x SIZE.
        val side = minOf(loaded.width, loaded.height)
        val square = Bitmap.createBitmap(loaded, (loaded.width - side) / 2, (loaded.height - side) / 2, side, side)
        val small = Bitmap.createScaledBitmap(square, SIZE, SIZE, true)

        // 4. Save as JPEG. A new file name each time, so screens showing the old one notice the change.
        val file = File(context.filesDir, "avatar-${System.currentTimeMillis()}.jpg")
        file.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        file
    }.getOrNull()
}
