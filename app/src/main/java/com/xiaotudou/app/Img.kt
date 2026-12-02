package com.xiaotudou.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 极简图片加载：直接 HttpURLConnection 拉字节 + BitmapFactory 解码。
 * 文采图床返回 application/octet-stream（实际 webp/png），任何依赖 MIME 的加载器都会放弃，
 * 所以这里绕开 MIME，只要能解码就显示。带 Referer / UA，按宽度降采样防 OOM。
 */
object Img {

    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())

    private val cache = object : LruCache<String, Bitmap>(80 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun load(view: ImageView, url: String) {
        if (url.isEmpty()) {
            view.setImageDrawable(null)
            return
        }
        view.tag = url
        val hit = cache.get(url)
        if (hit != null) {
            view.setImageBitmap(hit)
            return
        }
        view.setImageDrawable(null)
        pool.execute {
            val bmp = fetch(url)
            if (bmp != null) cache.put(url, bmp)
            main.post {
                if (view.tag == url && bmp != null && !bmp.isRecycled) {
                    view.setImageBitmap(bmp)
                }
            }
        }
    }

    private fun fetch(url: String): Bitmap? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12000
        c.readTimeout = 20000
        c.requestMethod = "GET"
        c.setRequestProperty("User-Agent", Wencai.USER_AGENT)
        c.setRequestProperty("Referer", "https://www.sizhengxt.com/")
        c.setRequestProperty("Accept", "image/webp,image/png,image/jpeg,*/*")
        val bytes = c.inputStream.use { it.readBytes() }
        decode(bytes)
    } catch (e: Exception) {
        null
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, probe)
        if (probe.outWidth <= 0) return null
        var sample = 1
        while (probe.outWidth / sample > 720) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }
}
