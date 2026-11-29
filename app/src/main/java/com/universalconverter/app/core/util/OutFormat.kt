package com.universalconverter.app.core.util

import android.graphics.Bitmap
import android.os.Build

enum class OutFormat(val label: String, val mime: String, val ext: String, val lossy: Boolean) {
    JPG("JPG", "image/jpeg", "jpg", true),
    PNG("PNG", "image/png", "png", false),
    WEBP("WEBP", "image/webp", "webp", true);

    @Suppress("DEPRECATION")
    fun compressFormat(): Bitmap.CompressFormat = when (this) {
        JPG -> Bitmap.CompressFormat.JPEG
        PNG -> Bitmap.CompressFormat.PNG
        WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    }
}
