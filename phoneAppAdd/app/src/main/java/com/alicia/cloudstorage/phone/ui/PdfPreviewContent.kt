package com.alicia.cloudstorage.phone.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private data class RenderedPdfPage(val bitmap: Bitmap, val count: Int)

@Composable
internal fun PdfPreviewContent(filePath: String) {
    var pageIndex by key(filePath) { rememberSaveable { mutableIntStateOf(0) } }
    val requestedPage = pageIndex
    val result = key(filePath, requestedPage) {
        produceState<Result<RenderedPdfPage>?>(initialValue = null) {
            value = try {
                Result.success(withContext(Dispatchers.IO) { renderPdfPage(filePath, requestedPage) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }.value
    }
    if (result == null) {
        Text("正在加载 PDF 页面")
        return
    }
    val page = result.getOrNull()
    if (page == null) {
        Text("PDF 预览加载失败，请下载查看。", color = MaterialTheme.colorScheme.error)
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (page.count > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
                    enabled = pageIndex > 0,
                    modifier = Modifier.weight(1f),
                ) { Text("上一页") }
                Text("${pageIndex + 1} / ${page.count}", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                OutlinedButton(
                    onClick = { pageIndex = (pageIndex + 1).coerceAtMost(page.count - 1) },
                    enabled = pageIndex < page.count - 1,
                    modifier = Modifier.weight(1f),
                ) { Text("下一页") }
            }
        }
        Image(
            bitmap = page.bitmap.asImageBitmap(),
            contentDescription = "PDF 页面",
            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

private fun renderPdfPage(filePath: String, pageIndex: Int): RenderedPdfPage {
    ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            renderer.openPage(pageIndex).use { page ->
                val scale = minOf(2.0, 2048.0 / maxOf(page.width, page.height))
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).roundToInt().coerceAtLeast(1),
                    (page.height * scale).roundToInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return RenderedPdfPage(bitmap, renderer.pageCount)
            }
        }
    }
}
