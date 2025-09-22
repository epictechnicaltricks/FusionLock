package system.android.ohhprofusionlock

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap



data class AppInfo(
    val packageName: String,
    val label: String,
    val icon: android.graphics.drawable.Drawable?
)

@Composable
fun OnboardingScreen(
    onNavigateToHome: () -> Unit,
    onNavigateToPinSetup: () -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "App Lock Setup",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = "Grant the following permissions to use App Lock:",
            style = MaterialTheme.typography.bodyLarge
        )

        PermissionCard(
            title = "Usage Access",
            description = "Required to detect which app is currently open",
            isGranted = hasUsageAccess(context),
            onGrantClick = {
                context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        )

        PermissionCard(
            title = "Display Over Other Apps",
            description = "Required to show the lock screen overlay",
            isGranted = Settings.canDrawOverlays(context),
            onGrantClick = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                context.startActivity(intent)
            }
        )

        Spacer(modifier = Modifier.weight(1f))

        if (!Prefs.hasPin(context)) {
            Button(
                onClick = onNavigateToPinSetup,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Set PIN")
            }
        }

        if (Prefs.hasPin(context) &&
            hasUsageAccess(context) &&
            Settings.canDrawOverlays(context)) {
            Button(
                onClick = onNavigateToHome,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Continue to Home")
            }
        }
    }
}

@Composable
fun PermissionCard(
    title: String,
    description: String,
    isGranted: Boolean,
    onGrantClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (isGranted) {
                    Text(
                        text = "✓ Granted",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Button(onClick = onGrantClick) {
                        Text("Grant")
                    }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(
    onNavigateToPermissions: () -> Unit,
    onNavigateToPinSetup: () -> Unit,
    onNavigateToDetoxSession: () -> Unit // Add this parameter
) {
    val context = LocalContext.current
    var apps by remember { mutableStateOf<List<AppInfo>>(emptyList()) }
    var lockedPackages by remember { mutableStateOf(Prefs.getLockedPackages(context)) }
    val isSessionActive = Prefs.isDetoxSessionActive(context)
    val timeRemaining = if (isSessionActive) Prefs.getTimeRemainingMinutes(context) else 0

    LaunchedEffect(Unit) {
        apps = getInstalledApps(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text(
            text = "App Lock",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 16.dp)
        )

        // Detox Session Card (Prominent Position)
        DetoxSessionCard(
            isSessionActive = isSessionActive,
            timeRemaining = timeRemaining,
            onStartSession = onNavigateToDetoxSession,
            onEndSession = {
                Prefs.endDetoxSession(context)
            }
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Control Buttons Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionButton(
                text = "Permissions",
                icon = Icons.Default.AccountCircle,
                onClick = onNavigateToPermissions,
                modifier = Modifier.weight(1f)
            )

            ActionButton(
                text = "PIN Settings",
                icon = Icons.Default.Lock,
                onClick = onNavigateToPinSetup,
                modifier = Modifier.weight(1f)
            )
        }

        // Service Control Buttons Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ActionButton(
                text = "Start Protection",
                icon = Icons.Default.PlayArrow,
                onClick = {
                    if (Prefs.hasPin(context)) {
                        AppLockService.startService(context)
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = Prefs.hasPin(context)
            )

            ActionButton(
                text = "Stop Protection",
                icon = Icons.Default.Close,
                onClick = {
                    AppLockService.stopService(context)
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            )
        }

        // Warning Card
        if (!hasUsageAccess(context) || !Settings.canDrawOverlays(context)) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Text(
                    text = "⚠️ Missing permissions. App Lock will not work properly.",
                    modifier = Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        // Apps List
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(top = 8.dp)
        ) {
            items(apps) { app ->
                AppItem(
                    app = app,
                    isLocked = lockedPackages.contains(app.packageName),
                    onToggleLock = { isLocked ->
                        val newSet = if (isLocked) {
                            lockedPackages + app.packageName
                        } else {
                            lockedPackages - app.packageName
                        }
                        lockedPackages = newSet
                        Prefs.setLockedPackages(context, newSet)
                    }
                )
            }
        }
    }
}

@Composable
fun DetoxSessionCard(
    isSessionActive: Boolean,
    timeRemaining: Int,
    onStartSession: () -> Unit,
    onEndSession: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isSessionActive)
                MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (isSessionActive) "🧘‍♂️" else "🌱",
                    fontSize = 24.sp
                )
                Text(
                    text = if (isSessionActive) "Detox Session Active" else "Social Detox",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (isSessionActive)
                        MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isSessionActive) {
                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Time Remaining",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )

                Text(
                    text = "${timeRemaining} minutes",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onEndSession,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("End Session")
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Start a focused session with time limits and motivational rewards",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = onStartSession,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Start Detox Session",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun ActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors()
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        enabled = enabled,
        colors = colors,
        shape = RoundedCornerShape(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun AppItem(
    app: AppInfo,
    isLocked: Boolean,
    onToggleLock: (Boolean) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            app.icon?.let { icon ->
                Image(
                    bitmap = icon.toBitmap(48, 48).asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Switch(
                checked = isLocked,
                onCheckedChange = onToggleLock
            )
        }
    }
}

@Composable
fun PinSetupScreen(
    onPinSet: () -> Unit
) {
    val context = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirming by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = if (isConfirming) "Confirm PIN" else "Set PIN",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = if (isConfirming) "Enter PIN again to confirm" else "Enter a 4-6 digit PIN",
            style = MaterialTheme.typography.bodyLarge
        )

        // PIN dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val currentPin = if (isConfirming) confirmPin else pin
            repeat(6) { index ->
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .background(
                            if (index < currentPin.length) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            androidx.compose.foundation.shape.CircleShape
                        )
                )
            }
        }

        if (showError) {
            Text(
                text = "PINs don't match",
                color = MaterialTheme.colorScheme.error
            )

            LaunchedEffect(showError) {
                kotlinx.coroutines.delay(2000)
                showError = false
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        PinKeypad(
            onNumberClick = { number ->
                if (isConfirming) {
                    if (confirmPin.length < 6) {
                        confirmPin += number
                    }
                } else {
                    if (pin.length < 6) {
                        pin += number
                    }
                }
            },
            onBackspaceClick = {
                if (isConfirming) {
                    if (confirmPin.isNotEmpty()) {
                        confirmPin = confirmPin.dropLast(1)
                    }
                } else {
                    if (pin.isNotEmpty()) {
                        pin = pin.dropLast(1)
                    }
                }
            },
            onUnlockClick = {
                if (isConfirming) {
                    if (pin == confirmPin && pin.length >= 4) {
                        Prefs.setPin(context, pin)
                        onPinSet()
                    } else {
                        showError = true
                        confirmPin = ""
                    }
                } else {
                    if (pin.length >= 4) {
                        isConfirming = true
                    }
                }
            }
        )
    }
}

private fun hasUsageAccess(context: Context): Boolean {
    return try {
        val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val currentTime = System.currentTimeMillis()
        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_DAILY,
            currentTime - 1000 * 10,
            currentTime
        )
        stats.isNotEmpty()
    } catch (e: Exception) {
        false
    }
}

private fun getInstalledApps(context: Context): List<AppInfo> {
    val packageManager = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).apply {
        addCategory(Intent.CATEGORY_LAUNCHER)
    }

    return packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .mapNotNull { resolveInfo ->
            try {
                val packageName = resolveInfo.activityInfo.packageName
                if (packageName == context.packageName) return@mapNotNull null

                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                val label = packageManager.getApplicationLabel(appInfo).toString()
                val icon = packageManager.getApplicationIcon(appInfo)

                AppInfo(packageName, label, icon)
            } catch (e: Exception) {
                null
            }
        }
        .sortedBy { it.label.lowercase() }
}
