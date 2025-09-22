package system.android.ohhprofusionlock

import android.annotation.SuppressLint
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.*

@SuppressLint("StaticFieldLeak")
object ForegroundMonitor {
    private const val TAG = "ForegroundMonitor"
    private lateinit var context: Context
    private var monitorJob: Job? = null
    private var currentForegroundApp: String? = null

    // Use Application scope instead of Main scope to survive background
    private val backgroundScope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    fun initialize(context: Context) {
        this.context = context.applicationContext
        Log.i(TAG, "ForegroundMonitor initialized with context: ${context.packageName}")
    }

    fun start() {
        Log.i(TAG, "Starting ForegroundMonitor")
        stop()

        // Use backgroundScope instead of Main to continue running in background
        monitorJob = backgroundScope.launch {
            Log.d(TAG, "Monitor coroutine started on ${Thread.currentThread().name}")
            while (isActive) {
                try {
                    checkForegroundApp()
                    delay(500)
                } catch (e: Exception) {
                    Log.e(TAG, "Error in monitor loop", e)
                    delay(1000) // Wait a bit before retrying on error
                }
            }
            Log.d(TAG, "Monitor coroutine ended")
        }
    }

    fun stop() {
        Log.i(TAG, "Stopping ForegroundMonitor")
        monitorJob?.cancel()
        monitorJob = null
    }

    // Add cleanup method for when app is truly destroyed
    fun cleanup() {
        Log.i(TAG, "Cleaning up ForegroundMonitor")
        stop()
        backgroundScope.cancel()
    }

    private suspend fun checkForegroundApp() {
        val packageName = getCurrentForegroundApp()

        Log.v(TAG, "Checking foreground app: current=$currentForegroundApp, detected=$packageName")

        if (packageName != currentForegroundApp) {
            Log.i(TAG, "Foreground app changed: $currentForegroundApp -> $packageName")
            currentForegroundApp = packageName

            if (packageName != null) {
                val isOwnPackage = packageName == context.packageName
                val isLocked = Prefs.getLockedPackages(context).contains(packageName)
                val isTemporarilyUnlocked = Prefs.isTemporarilyUnlocked(context, packageName)

                Log.d(TAG, "Package analysis:")
                Log.d(TAG, "  - Package: $packageName")
                Log.d(TAG, "  - Is own package: $isOwnPackage")
                Log.d(TAG, "  - Is locked: $isLocked")
                Log.d(TAG, "  - Is temporarily unlocked: $isTemporarilyUnlocked")

                if (!isOwnPackage && isLocked && !isTemporarilyUnlocked) {
                    Log.w(TAG, "Showing lock overlay for package: $packageName")
                    val appInfo = getAppInfo(packageName)
                    Log.d(TAG, "App info retrieved: label='${appInfo.first}', hasIcon=${appInfo.second != null}")

                    // Switch to Main thread for UI operations
                    withContext(Dispatchers.Main) {
                        OverlayController.showLock(packageName, appInfo.first, appInfo.second)
                    }
                } else {
                    Log.d(TAG, "No lock needed, hiding overlay")
                    // Switch to Main thread for UI operations
                    withContext(Dispatchers.Main) {
                        OverlayController.hide()
                    }
                }
            } else {
                Log.d(TAG, "No foreground app detected, hiding overlay")
                // Switch to Main thread for UI operations
                withContext(Dispatchers.Main) {
                    OverlayController.hide()
                }
            }
        }
    }

    private fun getCurrentForegroundApp(): String? {
        Log.v(TAG, "Getting current foreground app")

        try {
            val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (usageStatsManager == null) {
                Log.e(TAG, "UsageStatsManager is null")
                return null
            }

            val currentTime = System.currentTimeMillis()
            val startTime = currentTime - 1000 * 60 // Last minute

            Log.v(TAG, "Querying usage events from $startTime to $currentTime")

            val events = usageStatsManager.queryEvents(startTime, currentTime)

            var lastEvent: UsageEvents.Event? = null
            var eventCount = 0

            while (events.hasNextEvent()) {
                val event = UsageEvents.Event()
                events.getNextEvent(event)
                eventCount++

                Log.v(TAG, "Event: type=${event.eventType}, package=${event.packageName}, time=${event.timeStamp}")

                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    lastEvent = event
                    Log.v(TAG, "Found MOVE_TO_FOREGROUND event for ${event.packageName}")
                }
            }

            Log.d(TAG, "Processed $eventCount usage events")

            val result = lastEvent?.packageName
            Log.d(TAG, "Current foreground app determined: $result")
            return result

        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException - Usage access permission not granted", e)
            return null
        } catch (e: Exception) {
            Log.e(TAG, "Exception getting foreground app", e)
            return null
        }
    }

    private fun getAppInfo(packageName: String): Pair<String, android.graphics.drawable.Drawable?> {
        Log.v(TAG, "Getting app info for package: $packageName")

        return try {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val label = pm.getApplicationLabel(appInfo).toString()
            val icon = pm.getApplicationIcon(appInfo)

            Log.d(TAG, "App info found: label='$label', packageName='$packageName'")
            Pair(label, icon)

        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "App info not found for package: $packageName", e)
            Pair(packageName, null)
        } catch (e: Exception) {
            Log.e(TAG, "Exception getting app info for package: $packageName", e)
            Pair(packageName, null)
        }
    }
}
