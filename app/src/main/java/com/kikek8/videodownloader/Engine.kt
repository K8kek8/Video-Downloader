package com.kikek8.videodownloader

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

object Engine {
    /** La primera vez descomprime Python y ffmpeg: llamar siempre fuera del hilo principal. */
    @Synchronized
    fun init(context: Context) {
        YoutubeDL.getInstance().init(context.applicationContext)
        FFmpeg.getInstance().init(context.applicationContext)
    }
}
