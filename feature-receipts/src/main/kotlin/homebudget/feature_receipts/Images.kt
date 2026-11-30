package homebudget.feature_receipts

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import homebudget.domain.Receipt
import homebudget.domain.ReceiptParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

object Images {
    private const val SOURCE_LIMIT = 24_000_000

    suspend fun read(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val result = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val size = input.read(buffer)
                if (size < 0) break
                require(result.size() + size <= SOURCE_LIMIT)
                result.write(buffer, 0, size)
            }
            result.toByteArray()
        }
        decode(bytes)
    }

    fun decode(bytes: ByteArray, rotation: Int? = null): Bitmap {
        require(bytes.size <= SOURCE_LIMIT)
        val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, dimensions)
        require(dimensions.outWidth in 1..24_000 && dimensions.outHeight in 1..24_000)
        var sample = 1
        while (maxOf(dimensions.outWidth, dimensions.outHeight) / sample > 2200) sample *= 2
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }))
        if (rotation != null) return rotate(bitmap, rotation.toFloat())
        val exif = runCatching { ExifInterface(bytes.inputStream()) }.getOrNull() ?: return bitmap
        val matrix = Matrix().apply {
            if (exif.isFlipped) postScale(-1f, 1f)
            postRotate(exif.rotationDegrees.toFloat())
        }
        return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun rotate(bitmap: Bitmap, degrees: Float = 90f): Bitmap = if (degrees == 0f) bitmap else
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)

    fun contrast(bitmap: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val matrix = ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(1.4f, 0f, 0f, 0f, -50f, 0f, 1.4f, 0f, 0f, -50f,
            0f, 0f, 1.4f, 0f, -50f, 0f, 0f, 0f, 1f, 0f)))
        Canvas(output).drawBitmap(bitmap, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) })
        return output
    }

    fun compress(bitmap: Bitmap): ByteArray {
        for (quality in listOf(88, 72, 56, 40)) {
            val output = ByteArrayOutputStream()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output))
            if (output.size() <= 1_500_000) return output.toByteArray()
        }
        error("Image exceeds size limit")
    }

    suspend fun recognize(bitmap: Bitmap): Receipt = withContext(Dispatchers.Default) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            ReceiptParser.parse(recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text)
        } finally {
            recognizer.close()
        }
    }
}
