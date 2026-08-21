package com.example.mydesign

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.mydesign.ui.theme.MydesignTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent { MydesignTheme { TracingApp() } }
    }
}

private data class OverlayState(
    val uri: String? = null,
    val x: Float = 0f, val y: Float = 0f,
    val scale: Float = 1f, val rotation: Float = 0f,
    val flipX: Boolean = false, val flipY: Boolean = false,
    val opacity: Float = .5f, val locked: Boolean = false,
    val visible: Boolean = true
)

private const val PREFS = "tracing_state"

private fun Context.loadState(): OverlayState {
    val p = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    return OverlayState(
        p.getString("uri", null), p.getFloat("x", 0f), p.getFloat("y", 0f),
        p.getFloat("scale", 1f), p.getFloat("rotation", 0f),
        p.getBoolean("flipX", false), p.getBoolean("flipY", false),
        p.getFloat("opacity", .5f), p.getBoolean("locked", false),
        p.getBoolean("visible", true)
    )
}

private fun Context.saveState(s: OverlayState) {
    getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putString("uri", s.uri).putFloat("x", s.x).putFloat("y", s.y)
        .putFloat("scale", s.scale).putFloat("rotation", s.rotation)
        .putBoolean("flipX", s.flipX).putBoolean("flipY", s.flipY)
        .putFloat("opacity", s.opacity).putBoolean("locked", s.locked)
        .putBoolean("visible", s.visible).apply()
}

private fun reset(uri: String?) = OverlayState(uri = uri)

@Composable
private fun TracingApp() {
    val context = LocalContext.current
    var state by remember { mutableStateOf(context.loadState()) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cameraAllowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var confirmReset by remember { mutableStateOf(false) }
    var toolbarVisible by rememberSaveable { mutableStateOf(true) }
    fun update(value: OverlayState) { state = value; context.saveState(value) }

    LaunchedEffect(state.uri) {
        bitmap = state.uri?.let(Uri::parse)?.let { uri -> runCatching {
            if (Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri))
            else context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream)
        }.getOrNull() }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraAllowed = it }
    LaunchedEffect(Unit) { if (!cameraAllowed) permission.launch(Manifest.permission.CAMERA) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            update(reset(it.toString()))
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (cameraAllowed) CameraPreview(Modifier.fillMaxSize())
        else PermissionMessage { permission.launch(Manifest.permission.CAMERA) }

        bitmap?.let { image -> if (state.visible) Image(
            bitmap = image.asImageBitmap(), contentDescription = "Image à décalquer", contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().alpha(state.opacity).graphicsLayer {
                translationX = state.x; translationY = state.y
                scaleX = state.scale * if (state.flipX) -1f else 1f
                scaleY = state.scale * if (state.flipY) -1f else 1f
                rotationZ = state.rotation
            }.pointerInput(state.locked) {
                if (!state.locked) detectTransformGestures { centroid, pan, zoom, rotation ->
                    val newScale = (state.scale * zoom).coerceIn(.1f, 10f)
                    val ratio = newScale / state.scale
                    val cx = centroid.x - size.width / 2f
                    val cy = centroid.y - size.height / 2f
                    update(state.copy(x = cx - (cx - state.x) * ratio + pan.x, y = cy - (cy - state.y) * ratio + pan.y, scale = newScale, rotation = state.rotation + rotation))
                }
            }
        ) }

        if (toolbarVisible) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xD9111318)).navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Opacité", color = Color.White)
                Slider(state.opacity, { update(state.copy(opacity = it)) }, Modifier.weight(1f))
                Text("${(state.opacity * 100).toInt()} %", color = Color.White)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool(if (state.visible) Icons.Default.Clear else Icons.Default.Face, if (state.visible) "Masquer l’image" else "Afficher l’image") { update(state.copy(visible = !state.visible)) }
                Tool(if (state.locked) Icons.Default.Lock else Icons.Default.Check, if (state.locked) "Déverrouiller" else "Verrouiller") { update(state.copy(locked = !state.locked)) }
                Tool(Icons.Default.ArrowForward, "Miroir horizontal", !state.locked) { update(state.copy(flipX = !state.flipX)) }
                Tool(Icons.Default.KeyboardArrowUp, "Miroir vertical", !state.locked) { update(state.copy(flipY = !state.flipY)) }
                Tool(Icons.Default.ArrowBack, "Rotation à gauche", !state.locked) { update(state.copy(rotation = state.rotation - 90f)) }
                Tool(Icons.Default.PlayArrow, "Rotation à droite", !state.locked) { update(state.copy(rotation = state.rotation + 90f)) }
                Tool(Icons.Default.Refresh, "Réinitialiser") { confirmReset = true }
                Tool(Icons.Default.Add, "Changer d’image") { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }
                Tool(Icons.Default.KeyboardArrowDown, "Masquer la barre") { toolbarVisible = false }
            }
        }

        if (!toolbarVisible) FloatingActionButton(
            onClick = { toolbarVisible = true },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
            containerColor = Color(0xDD102A55), contentColor = Color.White
        ) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Afficher la barre d’outils") }

        if (bitmap == null) Button(onClick = { picker.launch(arrayOf("image/jpeg", "image/png", "image/webp")) }, modifier = Modifier.align(Alignment.Center)) { Text("Choisir une image") }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false }, title = { Text("Réinitialiser l’image ?") },
        text = { Text("La position, le zoom, la rotation, les miroirs et l’opacité seront réinitialisés.") },
        confirmButton = { TextButton(onClick = { update(reset(state.uri)); confirmReset = false }) { Text("Réinitialiser") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Annuler") } }
    )
}

@Composable
private fun CameraPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(context) {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
        }
    }

    DisposableEffect(lifecycleOwner, controller) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
    }

    AndroidView(factory = { ctx ->
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            this.controller = controller
        }
    }, update = { it.controller = controller }, modifier = modifier)
}

@Composable
private fun PermissionMessage(onRequest: () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("La caméra est nécessaire pour le mode décalquage.", color = Color.White)
        Spacer(Modifier.height(12.dp)); Button(onClick = onRequest) { Text("Autoriser la caméra") }
    }
}

@Composable
private fun Tool(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean = true, action: () -> Unit) {
    IconButton(onClick = action, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description, tint = if (enabled) Color.White else Color.Gray)
    }
}
