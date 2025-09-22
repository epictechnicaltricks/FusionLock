package system.android.ohhprofusionlock

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import androidx.core.content.edit

object Prefs {
    private const val PREFS_NAME = "app_lock_prefs"
    private const val KEY_LOCKED_PACKAGES = "locked_packages"
    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_UNLOCK_TIMEOUT = "unlock_timeout_seconds"
    private const val KEY_LAST_UNLOCK_MAP = "last_unlock_map"


    // Session management keys
    private const val KEY_SESSION_START_TIME = "session_start_time"
    private const val KEY_SESSION_DURATION_MINUTES = "session_duration_minutes"
    private const val KEY_SESSION_FINE_AMOUNT = "session_fine_amount"
    private const val KEY_IS_SESSION_ACTIVE = "is_session_active"
    private const val KEY_TIME_SAVED_MAP = "time_saved_map"


    // Session management methods
    fun startDetoxSession(context: Context, durationMinutes: Int, fineAmount: Int) {
        getPrefs(context).edit {
            putLong(KEY_SESSION_START_TIME, System.currentTimeMillis())
            putInt(KEY_SESSION_DURATION_MINUTES, durationMinutes)
            putInt(KEY_SESSION_FINE_AMOUNT, fineAmount)
            putBoolean(KEY_IS_SESSION_ACTIVE, true)
        }
    }

    fun endDetoxSession(context: Context) {
        getPrefs(context).edit {
            putBoolean(KEY_IS_SESSION_ACTIVE, false)
            remove(KEY_SESSION_START_TIME)
            remove(KEY_SESSION_DURATION_MINUTES)
            remove(KEY_SESSION_FINE_AMOUNT)
        }
    }

    fun isDetoxSessionActive(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_IS_SESSION_ACTIVE, false)
    }

    fun getSessionStartTime(context: Context): Long {
        return getPrefs(context).getLong(KEY_SESSION_START_TIME, 0L)
    }

    fun getSessionDurationMinutes(context: Context): Int {
        return getPrefs(context).getInt(KEY_SESSION_DURATION_MINUTES, 0)
    }

    fun getSessionFineAmount(context: Context): Int {
        return getPrefs(context).getInt(KEY_SESSION_FINE_AMOUNT, 0)
    }

    fun getTimeRemainingMinutes(context: Context): Int {
        if (!isDetoxSessionActive(context)) return 0

        val startTime = getSessionStartTime(context)
        val durationMinutes = getSessionDurationMinutes(context)
        val elapsedMinutes = (System.currentTimeMillis() - startTime) / (1000 * 60)
        val remainingMinutes = durationMinutes - elapsedMinutes.toInt()

        return maxOf(0, remainingMinutes)
    }

    fun getTimeSavedMinutes(context: Context, packageName: String): Int {
        val prefs = getPrefs(context)
        val mapJson = prefs.getString(KEY_TIME_SAVED_MAP, "{}")
        val map = try {
            JSONObject(mapJson)
        } catch (e: Exception) {
            JSONObject()
        }

        return map.optInt(packageName, 0)
    }

    fun addTimeSaved(context: Context, packageName: String, minutesSaved: Int) {
        val prefs = getPrefs(context)
        val mapJson = prefs.getString(KEY_TIME_SAVED_MAP, "{}")
        val map = try {
            JSONObject(mapJson)
        } catch (e: Exception) {
            JSONObject()
        }

        val currentSaved = map.optInt(packageName, 0)
        map.put(packageName, currentSaved + minutesSaved)
        prefs.edit().putString(KEY_TIME_SAVED_MAP, map.toString()).apply()
    }

    fun isSessionExpired(context: Context): Boolean {
        return isDetoxSessionActive(context) && getTimeRemainingMinutes(context) <= 0
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }



    fun getLockedPackages(context: Context): Set<String> {
        return getPrefs(context).getStringSet(KEY_LOCKED_PACKAGES, emptySet()) ?: emptySet()
    }





    fun setLockedPackages(context: Context, packages: Set<String>) {
        getPrefs(context).edit { putStringSet(KEY_LOCKED_PACKAGES, packages) }
    }






    fun hasPin(context: Context): Boolean {
        val prefs = getPrefs(context)
        return prefs.contains(KEY_PIN_SALT) && prefs.contains(KEY_PIN_HASH)
    }





    fun setPin(context: Context, pin: String) {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val hash = hashPin(pin, salt)

        getPrefs(context).edit {
            putString(KEY_PIN_SALT, saltB64).putString(KEY_PIN_HASH, hash)
        }
    }




    fun verifyPin(context: Context, pin: String): Boolean {
        val prefs = getPrefs(context)
        val saltB64 = prefs.getString(KEY_PIN_SALT, null) ?: return false
        val storedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false

        val salt = Base64.getDecoder().decode(saltB64)
        val inputHash = hashPin(pin, salt)

        return inputHash == storedHash
    }



    private fun hashPin(pin: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray())
        return Base64.getEncoder().encodeToString(digest.digest())
    }




    fun getUnlockTimeout(context: Context): Int {
        return getPrefs(context).getInt(KEY_UNLOCK_TIMEOUT, 60)
    }




    fun setUnlockTimeout(context: Context, seconds: Int) {
        getPrefs(context).edit { putInt(KEY_UNLOCK_TIMEOUT, seconds) }
    }




    fun recordUnlock(context: Context, packageName: String) {
        val prefs = getPrefs(context)
        val mapJson = prefs.getString(KEY_LAST_UNLOCK_MAP, "{}")
        val map = try {
            JSONObject(mapJson)
        } catch (e: Exception) {
            e.printStackTrace()
            JSONObject()
        }

        map.put(packageName, System.currentTimeMillis())
        prefs.edit().putString(KEY_LAST_UNLOCK_MAP, map.toString()).apply()
    }

    fun isTemporarilyUnlocked(context: Context, packageName: String): Boolean {
        val prefs = getPrefs(context)
        val mapJson = prefs.getString(KEY_LAST_UNLOCK_MAP, "{}")
        val map = try {
            JSONObject(mapJson)
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        }

        if (!map.has(packageName)) return false

        val unlockTime = map.getLong(packageName)
        val timeout = getUnlockTimeout(context) * 1000L
        return System.currentTimeMillis() - unlockTime <= timeout
    }
}
