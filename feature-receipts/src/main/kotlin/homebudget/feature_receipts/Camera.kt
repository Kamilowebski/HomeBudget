package homebudget.feature_receipts

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import homebudget.domain.Labels
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ReceiptCamera(t: Labels, cancel: () -> Unit, captured: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val previewView = remember { PreviewView(context) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    LaunchedEffect(Unit) { if (!allowed) permission.launch(Manifest.permission.CAMERA) }
    DisposableEffect(allowed, owner) {
        var disposed = false
        var cameraProvider: ProcessCameraProvider? = null
        if (allowed) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                if (!disposed) {
                    runCatching {
                        val provider = future.get()
                        cameraProvider = provider
                        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                        provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                        ready = true
                    }.onFailure { failed = true }
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose { disposed = true; cameraProvider?.unbindAll() }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        if (allowed && !failed) AndroidView(factory = { previewView }, modifier = Modifier.weight(1f).fillMaxWidth())
        else Text(t("Aparat jest niedostępny. Sprawdź uprawnienie lub wybierz zdjęcie z galerii.", "Camera unavailable. Check permission or choose a gallery photo."))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = cancel) { Text(t("Wróć", "Back")) }
            Button(enabled = ready && !busy && !failed, onClick = {
                busy = true
                previewView.display?.let { capture.targetRotation = it.rotation }
                capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val rotation = image.imageInfo.rotationDegrees
                        val bytes = image.use {
                            val buffer = it.planes.first().buffer
                            if (buffer.remaining() > 24_000_000) null else ByteArray(buffer.remaining()).also { bytes -> buffer.get(bytes) }
                        }
                        scope.launch {
                            val bitmap = withContext(Dispatchers.Default) { runCatching { Images.decode(requireNotNull(bytes), rotation) }.getOrNull() }
                            if (bitmap != null) captured(bitmap) else { busy = false; failed = true }
                        }
                    }
                    override fun onError(exception: ImageCaptureException) { busy = false; failed = true }
                })
            }) { Text(t("Zrób zdjęcie", "Take photo")) }
        }
    }
}
