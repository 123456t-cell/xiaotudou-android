package com.xiaotudou.app

import android.app.Application
import coil.Coil
import coil.ImageLoader
import coil.decode.BitmapFactoryDecoder

/**
 * 文采源的图床是 obs.3688baihuo.com，返回的 Content-Type 是
 * application/octet-stream（实际是 webp），Coil 默认的 ImageDecoder 会按
 * MIME 判断然后直接放弃。这里强制走 BitmapFactory 解码，不看 content-type。
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .crossfade(true)
                .components { add(BitmapFactoryDecoder.Factory()) }
                .build()
        )
    }
}
