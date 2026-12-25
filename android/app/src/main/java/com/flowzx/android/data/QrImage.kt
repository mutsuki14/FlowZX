package com.flowzx.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object QrImage {
    /** 内容超出二维码容量时返回 null。 */
    fun matrix(text: String, size: Int = 800): BitMatrix? = runCatching {
        val hints = HashMap<EncodeHintType, Any>()
        hints[EncodeHintType.MARGIN] = 2
        if (text.any { it.code > 127 }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
    }.getOrNull()

    fun encode(text: String): Bitmap? = matrix(text)?.let { m ->
        val pixels = IntArray(m.width * m.height) { i ->
            if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.RGB_565)
    }

    /** 识别相册图片中的二维码，全程在本机完成；没有二维码返回 null。 */
    suspend fun decode(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                ?: return@runCatching null
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            decode(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))
        }.getOrNull()
    }

    fun decode(source: LuminanceSource): String? {
        val hints = mapOf(
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.TRY_HARDER to true
        )
        // 深色主题截图里的二维码是反色的
        return sequenceOf(source, source.invert()).firstNotNullOfOrNull {
            runCatching { MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(it)), hints).text }.getOrNull()
        }
    }
}
