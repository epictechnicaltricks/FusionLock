package system.android.ohhprofusionlock

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.*
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@SuppressLint("StaticFieldLeak")
object OverlayController {
    private const val TAG = "OverlayController"
    private lateinit var context: Context
    private lateinit var windowManager: WindowManager
    private var overlayView: ComposeView? = null
    private var currentPackageName: String? = null
    private var lifecycleOwner: OverlayLifecycleOwner? = null

    fun initialize(context: Context) {
        this.context = context.applicationContext
        this.windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        Log.i(TAG, "OverlayController initialized")
    }

    fun showLock(packageName: String, appLabel: String, appIcon: android.graphics.drawable.Drawable?) {
        Log.d(TAG, "Attempting to show lock for $packageName")

        if (!Settings.canDrawOverlays(context)) {
            Log.e(TAG, "Overlay permission not granted")
            return
        }

        if (overlayView != null && currentPackageName == packageName) {
            Log.d(TAG, "Overlay already showing for this package")
            return
        }

        // Hide existing overlay if showing for different package
        if (overlayView != null) {
            hide()
        }

        currentPackageName = packageName

        CoroutineScope(Dispatchers.Main).launch {
            try {
                // Create lifecycle owner for the overlay
                lifecycleOwner = OverlayLifecycleOwner().also { owner ->
                    owner.performRestore(null)
                    owner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                    owner.handleLifecycleEvent(Lifecycle.Event.ON_START)
                    owner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                }

                overlayView = ComposeView(context).apply {
                    // Set the lifecycle owners for ComposeView
                    setViewTreeLifecycleOwner(lifecycleOwner)
                    setViewTreeSavedStateRegistryOwner(lifecycleOwner)

                    setContent {
                        LockOverlay(
                            appLabel = appLabel,
                            packageName = packageName,
                            onUnlockSuccess = {
                                Log.i(TAG, "Unlock successful for $packageName")
                                Prefs.recordUnlock(context, packageName)
                                hide()
                            },
                            onUnlockFailed = {
                                Log.w(TAG, "Unlock failed for $packageName")
                            }
                        )
                    }
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                    PixelFormat.TRANSLUCENT
                )

                windowManager.addView(overlayView, params)
                Log.i(TAG, "Lock overlay shown for $packageName")

            } catch (e: Exception) {
                Log.e(TAG, "Error showing overlay", e)
                cleanup()
            }
        }
    }

    fun hide() {
        Log.d(TAG, "Hiding overlay")

        CoroutineScope(Dispatchers.Main).launch {
            try {
                // Properly handle lifecycle before removing view
                lifecycleOwner?.let { owner ->
                    owner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                    owner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                    owner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
                }

                overlayView?.let { view ->
                    windowManager.removeViewImmediate(view)
                    Log.i(TAG, "Overlay hidden successfully")
                }

            } catch (e: Exception) {
                Log.w(TAG, "Error removing overlay view", e)
            } finally {
                cleanup()
            }
        }
    }

    private fun cleanup() {
        overlayView = null
        currentPackageName = null
        lifecycleOwner = null
    }

    fun isShowing(): Boolean = overlayView != null

    fun getCurrentPackage(): String? = currentPackageName
}

// Custom LifecycleOwner for overlay
internal class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry = savedStateRegistryController.savedStateRegistry

    fun handleLifecycleEvent(event: Lifecycle.Event) {
        lifecycleRegistry.handleLifecycleEvent(event)
    }

    fun performRestore(savedState: Bundle?) {
        savedStateRegistryController.performRestore(savedState)
    }

    fun performSave(outBundle: Bundle) {
        savedStateRegistryController.performSave(outBundle)
    }
}

@Composable
fun LockOverlay(
    appLabel: String,
    packageName: String,
    onUnlockSuccess: () -> Unit,
    onUnlockFailed: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isSessionActive = Prefs.isDetoxSessionActive(context)
    val timeSaved = Prefs.getTimeSavedMinutes(context, packageName)
    val fineAmount = if (isSessionActive) Prefs.getSessionFineAmount(context) else 0
    val timeRemaining = if (isSessionActive) Prefs.getTimeRemainingMinutes(context) else 0

    var showPinEntry by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }
    var isProcessing by remember { mutableStateOf(false) }

    // Add time saved when overlay is shown
    LaunchedEffect(packageName) {
        if (isSessionActive) {
            Prefs.addTimeSaved(context, packageName, 1) // Add 1 minute saved
        }
        pin = ""
        showError = false
        isProcessing = false
        showPinEntry = false
    }

    // Function to exit to home screen and hide overlay
    fun exitToHomeScreen() {
        // First hide the overlay
        OverlayController.hide()

        // Then go to home screen
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.9f)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            if (!showPinEntry) {
                // Show motivational screen first
                Column(
                    modifier = Modifier
                        .padding(32.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // Motivational icon
                    Text(
                        text = "🎯",
                        fontSize = 64.sp
                    )

                    // App name
                    Text(
                        text = appLabel,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (isSessionActive) {
                        // Session active message
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "🏆 Well Done!",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )

                                Text(
                                    text = "You've saved $timeSaved minutes on this app!",
                                    style = MaterialTheme.typography.bodyLarge,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    text = "Session ends in $timeRemaining minutes",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Text(
                                    text = "Breaking session will cost ₹$fineAmount",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        Text(
                            text = "💪 Stay strong! Your future self will thank you.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        // Regular lock message
                        Text(
                            text = "This app is locked",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Text(
                            text = "🌟 Great choice! You're building better habits.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Button options
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Exit App button (goes to home and dismisses overlay)
                        Button(
                            onClick = {
                                exitToHomeScreen()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "🏠 Exit to Home Screen",
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Unlock button (breaks session if active)
                        Button(
                            onClick = { showPinEntry = true },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isSessionActive) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (isSessionActive) Icons.Default.Warning else Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isSessionActive) "⚠️ Break Session (₹$fineAmount)"
                                else "🔓 Unlock App",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else {
                // Show PIN entry screen
                Column(
                    modifier = Modifier
                        .padding(32.dp)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    Text(
                        text = "🔒",
                        fontSize = 64.sp
                    )

                    Text(
                        text = "Enter PIN",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )

                    if (isSessionActive) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            )
                        ) {
                            Text(
                                text = "⚠️ This will end your detox session early and charge ₹$fineAmount",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }

                    // PIN dots
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(vertical = 8.dp)
                    ) {
                        repeat(6) { index ->
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .background(
                                        if (index < pin.length) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                        androidx.compose.foundation.shape.CircleShape
                                    )
                            )
                        }
                    }

                    // Error message
                    if (showError) {
                        Text(
                            text = "Wrong PIN! Try again",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )

                        LaunchedEffect(showError) {
                            kotlinx.coroutines.delay(3000)
                            showError = false
                        }
                    }

                    // Processing indicator
                    if (isProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }

                    // PIN Keypad
                    PinKeypad(
                        enabled = !isProcessing,
                        onNumberClick = { number ->
                            if (pin.length < 6 && !isProcessing) {
                                pin += number
                            }
                        },
                        onBackspaceClick = {
                            if (pin.isNotEmpty() && !isProcessing) {
                                pin = pin.dropLast(1)
                            }
                        },
                        onUnlockClick = {
                            if (pin.length >= 4 && !isProcessing) {
                                isProcessing = true

                                if (Prefs.verifyPin(context, pin)) {
                                    // End detox session if active
                                    if (isSessionActive) {
                                        Prefs.endDetoxSession(context)
                                    }
                                    onUnlockSuccess()
                                } else {
                                    onUnlockFailed()
                                    showError = true
                                    pin = ""
                                    isProcessing = false
                                }
                            }
                        }
                    )

                    // Button row for PIN screen
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        // Back button
                        TextButton(
                            onClick = { showPinEntry = false },
                            enabled = !isProcessing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("← Back")
                        }

                        // Exit to home button (even from PIN screen)
                        Button(
                            onClick = {
                                exitToHomeScreen()
                            },
                            enabled = !isProcessing,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            )
                        ) {
                            Text("🏠 Exit")
                        }
                    }
                }
            }
        }
    }
}




@Composable
fun PinKeypad(
    enabled: Boolean = true,
    onNumberClick: (String) -> Unit,
    onBackspaceClick: () -> Unit,
    onUnlockClick: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Numbers 1-3
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) { index ->
                PinKeyButton(
                    text = "${index + 1}",
                    enabled = enabled,
                    onClick = { onNumberClick("${index + 1}") }
                )
            }
        }

        // Numbers 4-6
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) { index ->
                PinKeyButton(
                    text = "${index + 4}",
                    enabled = enabled,
                    onClick = { onNumberClick("${index + 4}") }
                )
            }
        }

        // Numbers 7-9
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            repeat(3) { index ->
                PinKeyButton(
                    text = "${index + 7}",
                    enabled = enabled,
                    onClick = { onNumberClick("${index + 7}") }
                )
            }
        }

        // Bottom row: Backspace, 0, Unlock
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PinKeyButton(
                text = "⌫",
                enabled = enabled,
                onClick = onBackspaceClick
            )
            PinKeyButton(
                text = "0",
                enabled = enabled,
                onClick = { onNumberClick("0") }
            )
            PinKeyButton(
                text = "✓",
                enabled = enabled,
                onClick = onUnlockClick,
                isPrimary = true
            )
        }
    }
}

@Composable
fun PinKeyButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    isPrimary: Boolean = false
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(72.dp),
        shape = androidx.compose.foundation.shape.CircleShape,
        colors = if (isPrimary) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        } else {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    ) {
        Text(
            text = text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
