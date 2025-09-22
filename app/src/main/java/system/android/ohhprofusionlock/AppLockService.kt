package system.android.ohhprofusionlock

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*

class AppLockService : Service() {
    companion object {
        private const val TAG = "AppLockService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "app_lock_service_channel"
        private const val CHANNEL_NAME = "App Lock Protection"

        @Volatile
        private var isServiceRunning = false

        fun startService(context: Context) {
            if (isServiceRunning) {
                Log.d(TAG, "Service already running")
                return
            }

            val intent = Intent(context, AppLockService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            Log.i(TAG, "Service start requested")
        }

        fun stopService(context: Context) {
            val intent = Intent(context, AppLockService::class.java)
            context.stopService(intent)
            Log.i(TAG, "Service stop requested")
        }

        fun isRunning(): Boolean = isServiceRunning
    }

    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var monitorJob: Job? = null
    private var currentForegroundApp: String? = null
    private var lastCheckTime = 0L

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "AppLockService created")
        isServiceRunning = true

        createNotificationChannel()
        startForegroundService()

        // Initialize OverlayController
        OverlayController.initialize(this)

        startMonitoring()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.i(TAG, "AppLockService onStartCommand")

        // Ensure monitoring is running
        if (monitorJob?.isActive != true) {
            startMonitoring()
        }

        // Return START_STICKY to restart if killed by system
        return START_STICKY
    }

    override fun onDestroy() {
        Log.i(TAG, "AppLockService destroyed")
        isServiceRunning = false
        stopMonitoring()
        serviceScope.cancel()

        // Hide any active overlay
        OverlayController.hide()

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps App Lock service running to protect your apps"
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }

            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
            Log.d(TAG, "Notification channel created")
        }
    }

    private fun startForegroundService() {
        val pendingIntent = Intent(this, MainActivity::class.java).let { notificationIntent ->
            PendingIntent.getActivity(
                this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("App Lock Active")
            .setContentText("Your selected apps are protected")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForeground(NOTIFICATION_ID, notification)
        Log.i(TAG, "Foreground service started")
    }

    private fun startMonitoring() {
        if (monitorJob?.isActive == true) {
            Log.d(TAG, "Monitoring already active")
            return
        }

        Log.i(TAG, "Starting app monitoring")
        monitorJob = serviceScope.launch {
            while (isActive) {
                try {
                    checkForegroundApp()
                    delay(300) // Check every 300ms for better responsiveness
                } catch (e: CancellationException) {
                    Log.d(TAG, "Monitoring cancelled")
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error in monitoring loop", e)
                    delay(1000) // Wait before retry on error
                }
            }
        }
    }

    private fun stopMonitoring() {
        Log.i(TAG, "Stopping app monitoring")
        monitorJob?.cancel()
        monitorJob = null
    }

    private suspend fun checkForegroundApp() {
        val currentTime = System.currentTimeMillis()

        // Skip check if too soon (debounce)
        if (currentTime - lastCheckTime < 250) {
            return
        }
        lastCheckTime = currentTime

        val packageName = getCurrentForegroundApp()

        if (packageName != currentForegroundApp) {
            Log.v(TAG, "Foreground app changed: $currentForegroundApp -> $packageName")
            currentForegroundApp = packageName

            if (packageName != null && packageName != this.packageName) {
                val lockedPackages = Prefs.getLockedPackages(this)
                val isLocked = lockedPackages.contains(packageName)
                val isTemporarilyUnlocked = Prefs.isTemporarilyUnlocked(this, packageName)

                Log.v(TAG, "Package: $packageName, Locked: $isLocked, TempUnlocked: $isTemporarilyUnlocked")

                if (isLocked && !isTemporarilyUnlocked) {
                    Log.i(TAG, "Showing lock overlay for: $packageName")
                    val appInfo = getAppInfo(packageName)

                    withContext(Dispatchers.Main) {
                        OverlayController.showLock(packageName, appInfo.first, appInfo.second)
                    }
                } else if (!isLocked || isTemporarilyUnlocked) {
                    // Hide overlay if app is not locked or temporarily unlocked
                    withContext(Dispatchers.Main) {
                        if (OverlayController.getCurrentPackage() == packageName) {
                            OverlayController.hide()
                        }
                    }
                }
            } else {
                // Hide overlay when returning to launcher or own app
                withContext(Dispatchers.Main) {
                    OverlayController.hide()
                }
            }
        }
    }

    private fun getCurrentForegroundApp(): String? {
        try {
            val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                ?: return null

            val currentTime = System.currentTimeMillis()
            val startTime = currentTime - 1000 * 60 // Last minute

            val events = usageStatsManager.queryEvents(startTime, currentTime)
            var lastEvent: UsageEvents.Event? = null

            while (events.hasNextEvent()) {
                val event = UsageEvents.Event()
                events.getNextEvent(event)

                if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                    lastEvent = event
                }
            }

            return lastEvent?.packageName

        } catch (e: SecurityException) {
            Log.e(TAG, "Usage access permission not granted", e)
            return null
        } catch (e: Exception) {
            Log.e(TAG, "Error getting foreground app", e)
            return null
        }
    }

    private fun getAppInfo(packageName: String): Pair<String, android.graphics.drawable.Drawable?> {
        return try {
            val pm = packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            val label = pm.getApplicationLabel(appInfo).toString()
            val icon = pm.getApplicationIcon(appInfo)
            Pair(label, icon)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "App not found: $packageName", e)
            Pair(packageName, null)
        } catch (e: Exception) {
            Log.e(TAG, "Error getting app info for: $packageName", e)
            Pair(packageName, null)
        }
    }
}
