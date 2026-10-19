package com.touchbase.agent.ui.enrollment.steps

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.touchbase.agent.ui.enrollment.EnrollmentUiState
import java.io.ByteArrayOutputStream

private val SignatureInk = Color(0xFF111827)

/** Walk the context chain down to the hosting Activity (Compose previews return null). */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * M-KOPA consent screen (Touch Base edition):
 * brand banner → bordered scrollable Device Financing Agreement → affirmation
 * checkbox → "Please Sign Here" full-screen signature pad → AGREE & SUBMIT
 * (the wizard's bottom button, enabled once affirmed + signed).
 */
@Composable
fun ConsentStep(
    state: EnrollmentUiState,
    agreementText: String,
    onConsentChecked: (Boolean) -> Unit,
    onSignatureChange: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var showFullAgreement by remember { mutableStateOf(false) }
    var showSignaturePad by remember { mutableStateOf(false) }
    val draft = state.draft

    val signatureBitmap = remember(draft.signatureBase64) {
        draft.signatureBase64?.let {
            runCatching {
                val decoded = Base64.decode(it, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
            }.getOrNull()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand banner — mirrors the M-KOPA consent header.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Touch Base",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(360.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                "CUSTOMER CONSENT",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Bordered agreement box (scrollable) with a "read full screen" affordance.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
        ) {
            Text(
                agreementText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
            IconButton(
                onClick = { showFullAgreement = true },
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(32.dp)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            ) {
                Icon(
                    Icons.Filled.OpenInFull,
                    contentDescription = "Read full agreement",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Affirmation — M-KOPA wording.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onConsentChecked(!draft.consentTerms) },
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = draft.consentTerms,
                onCheckedChange = onConsentChecked
            )
            Text(
                "I affirm that the privacy policy and the terms and conditions were read over and explained to me in a language I understand best and I agree to the terms and conditions contained herein in relation to the Product",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 12.dp)
            )
        }

        // Signature area: grey "Please Sign Here" button → full-screen pad.
        if (signatureBitmap != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
                    .border(2.dp, Color(0xFF16A34A), RoundedCornerShape(8.dp))
            ) {
                Image(
                    bitmap = signatureBitmap.asImageBitmap(),
                    contentDescription = "Customer signature",
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                )
                TextButton(
                    onClick = { showSignaturePad = true },
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Text("Re-sign", color = MaterialTheme.colorScheme.primary)
                }
            }
        } else {
            Button(
                onClick = { showSignaturePad = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                shape = RoundedCornerShape(4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Text("Please Sign Here", fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (showFullAgreement) {
        Dialog(
            onDismissRequest = { showFullAgreement = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { showFullAgreement = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = MaterialTheme.colorScheme.onBackground)
                        }
                        Text(
                            "Device Financing Agreement",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        agreementText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 24.dp)
                    )
                }
            }
        }
    }

    if (showSignaturePad) {
        SignatureSheet(
            onDone = { base64 ->
                onSignatureChange(base64)
                showSignaturePad = false
            },
            onCancel = { showSignaturePad = false }
        )
    }
}

/**
 * Full-screen signature pad (the M-KOPA landscape sheet): one slim action bar
 * across the TOP (close · title · CLEAR · DONE) and the whole rest of the
 * screen is the white signing canvas.
 *
 * Per the client's directive the pad forces LANDSCAPE while it is open —
 * customers signing with a finger need width far more than height. The
 * activity's configChanges declaration (orientation|screenSize) keeps this
 * from recreating the activity, so strokes survive the rotation, and the
 * previous orientation is restored when the sheet closes.
 *
 * Why the window is taken over explicitly: a stock Compose Dialog wraps its
 * content inside the decor insets and, on several devices, never re-measures
 * after the orientation flip — which is exactly what made the pad render small
 * in landscape with the bottom buttons pushed off-screen. Setting the dialog
 * window to MATCH_PARENT x MATCH_PARENT (re-applied on every configuration
 * change) makes the pad genuinely full-screen in landscape.
 */
@Composable
private fun SignatureSheet(
    onDone: (String?) -> Unit,
    onCancel: () -> Unit
) {
    val strokes = remember { mutableStateListOf<Path>() }
    var activeStroke by remember { mutableStateOf<Path?>(null) }
    var padSize by remember { mutableStateOf(IntSize.Zero) }
    val context = LocalContext.current

    // Lock the phone sideways for the duration of the signature capture.
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val previousOrientation = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            activity?.requestedOrientation = previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        // Re-apply full-bleed sizing whenever the rotation settles — keyed on
        // the configuration so the window can never be left at portrait size.
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        val configuration = LocalConfiguration.current
        LaunchedEffect(dialogWindow, configuration) {
            dialogWindow?.let { window ->
                window.clearFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
                )
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                // Top action bar: cancel · title · CLEAR · DONE.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onCancel) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Cancel signing",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        "Customer signature",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { strokes.clear() },
                        enabled = strokes.isNotEmpty() || activeStroke != null
                    ) {
                        Text(
                            "CLEAR",
                            color = if (strokes.isNotEmpty() || activeStroke != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            },
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(
                        onClick = { onDone(exportSignature(strokes, padSize)) },
                        enabled = strokes.isNotEmpty() || activeStroke != null,
                        shape = RoundedCornerShape(360.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("DONE", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // The pad itself: every remaining pixel in landscape.
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White)
                        .onSizeChanged { padSize = it }
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { offset: Offset ->
                                        activeStroke = Path().apply { moveTo(offset.x, offset.y) }
                                    },
                                    onDrag = { change, _ ->
                                        val current = activeStroke ?: return@detectDragGestures
                                        val next = Path().apply { addPath(current) }
                                        next.lineTo(change.position.x, change.position.y)
                                        activeStroke = next
                                        change.consume()
                                    },
                                    onDragEnd = {
                                        activeStroke?.let { strokes.add(it) }
                                        activeStroke = null
                                    },
                                    onDragCancel = { activeStroke = null }
                                )
                            }
                    ) {
                        val style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        strokes.forEach { stroke -> drawPath(stroke, color = SignatureInk, style = style) }
                        activeStroke?.let { drawPath(it, color = SignatureInk, style = style) }
                    }
                    if (strokes.isEmpty() && activeStroke == null) {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "Sign here",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color(0xFF9CA3AF)
                            )
                            Text(
                                "Ask the customer to sign with a finger",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF9CA3AF)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

private fun exportSignature(strokes: List<Path>, size: IntSize): String? {
    if (strokes.isEmpty() || size.width <= 0 || size.height <= 0) return null
    val outWidth = 1000
    val outHeight = (outWidth.toFloat() * size.height / size.width).toInt().coerceIn(160, 900)
    val bitmap = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)

    val scaleX = outWidth.toFloat() / size.width
    val scaleY = outHeight.toFloat() / size.height
    val matrix = android.graphics.Matrix().apply { setScale(scaleX, scaleY) }
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.rgb(17, 24, 39)
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = android.graphics.Paint.Cap.ROUND
        strokeJoin = android.graphics.Paint.Join.ROUND
        isAntiAlias = true
    }
    strokes.forEach { stroke ->
        val androidPath = stroke.asAndroidPath()
        androidPath.transform(matrix)
        canvas.drawPath(androidPath, paint)
    }
    val stream = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
    bitmap.recycle()
    return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
}
