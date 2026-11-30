package homebudget.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import homebudget.feature_receipts.Images
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReceiptOcrTest {
    @Test fun bundledRecognizerParsesReceiptImage() = runBlocking {
        val image = Bitmap.createBitmap(1000, 640, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(image)
            canvas.drawColor(Color.WHITE)
            val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 45f; typeface = Typeface.MONOSPACE }
            val rows = listOf("MARKET XYZ", "2025-01-31 12:45", "PARAGON FISKALNY", "CHLEB 4,50 A", "SUMA PLN 4,50", "GOTÓWKA")
            rows.forEachIndexed { index, line -> canvas.drawText(line, 35f, 65f + 89f * index, ink) }
            val result = Images.recognize(image)
            assertEquals(450L, result.total)
            assertEquals(LocalDate.parse("2025-01-31"), result.day)
            assertEquals("CHLEB", result.items.single().name)
        } finally {
            image.recycle()
        }
    }
}
