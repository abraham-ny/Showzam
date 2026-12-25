package com.vitalsoft.showzam.feature.results

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import coil.imageLoader
import coil.request.ImageRequest
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.vitalsoft.showzam.BuildConfig
import com.vitalsoft.showzam.core.Candidate
import com.vitalsoft.showzam.data.metadata.Metadata
import com.vitalsoft.showzam.data.metadata.image
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object ShareImage {
    suspend fun share(context: Context, c: Candidate, m: Metadata?) {
        val poster = image(m?.poster, 780)?.let { url ->
            val request = ImageRequest.Builder(context).data(url).allowHardware(false).build()
            (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap
        }
        val file = withContext(Dispatchers.IO) { render(context, c, m, poster) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "${m?.title ?: c.title}, found with ${BuildConfig.APP_NAME}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(send, "Share discovery"))
    }

    /** Install link as a QR code, dark on white so any scanner can read it. */
    private fun qr(canvas: Canvas, paint: Paint, url: String, left: Float, top: Float, size: Int) {
        val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, size, size)
        paint.color = Color.WHITE
        canvas.drawRect(left, top, left + size, top + size, paint)
        paint.color = Color.BLACK
        for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
            if (matrix[x, y]) canvas.drawRect(left + x, top + y, left + x + 1, top + y + 1, paint)
        }
    }

    private fun render(context: Context, c: Candidate, m: Metadata?, poster: Bitmap?): File {
        val w = 1080
        val bitmap = Bitmap.createBitmap(w, 1920, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = LinearGradient(0f, 0f, w.toFloat(), 1920f, 0xFF0B1630.toInt(), 0xFF123F4A.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), 1920f, paint)
        paint.shader = null
        if (poster != null) {
            val width = 720f
            val height = minOf(width * poster.height / poster.width, 1080f)
            canvas.drawBitmap(poster, null, RectF(180f, 120f, 180f + width, 120f + height), paint)
        }
        var y = if (poster != null) 1260f else 600f
        fun text(value: String, size: Float, lines: Int = 2, color: Int = Color.WHITE) {
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color }
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, tp, w - 160)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(lines)
                .setEllipsize(android.text.TextUtils.TruncateAt.END).build()
            canvas.save()
            canvas.translate(80f, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + 24f
        }
        text(m?.title ?: c.title, 72f)
        text(listOfNotNull((m?.year ?: c.year)?.toString(), c.season?.let { "Season $it, episode ${c.episode ?: "?"}" }).joinToString(" · "), 40f)
        m?.overview?.takeIf { it.isNotBlank() }?.let { text(it, 34f, 4, 0xFFD0D8EA.toInt()) }
        y = 1760f
        text("Found with ${BuildConfig.APP_NAME}", 44f, 1)
        if (poster != null) text("Artwork via TMDB, property of its owners.", 24f, 1, 0xFF9AA4BA.toInt())
        if (BuildConfig.GITHUB_REPO.isNotEmpty()) {
            qr(canvas, paint, "https://github.com/${BuildConfig.GITHUB_REPO}/releases/latest", 870f, 1700f, 180)
        }
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "discovery.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }
}
