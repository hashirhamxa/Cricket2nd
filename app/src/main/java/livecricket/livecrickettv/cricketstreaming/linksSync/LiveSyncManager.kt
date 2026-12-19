package livecricket.livecrickettv.cricketstreaming.linksSync

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

object LiveSyncManager {

    private const val TAG = "LiveSyncManager"
    private const val PREFS_NAME = "live_sync_prefs"
    private const val KEY_CONFIG_STALE = "key_is_config_stale"

    @Volatile
    var isPlayerActive: Boolean = false

    @Volatile
    var isSplashActive: Boolean = false

    @Volatile
    var isAppForeground: Boolean = false

    @Volatile
    private var isConfigStaleInMemory: Boolean = false

    /**
     * Records a sticky note that the server configuration is stale and needs refresh.
     * Persisted to SharedPreferences so it survives if the OS kills the process in background.
     */
    fun markConfigStale(context: Context) {
        isConfigStaleInMemory = true
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_CONFIG_STALE, true).apply()
            Log.d(TAG, "markConfigStale: Config marked stale in memory & SharedPreferences")
        } catch (e: Exception) {
            Log.e(TAG, "markConfigStale: Failed to persist to SharedPreferences", e)
        }
    }

    /**
     * Checks if a pending refresh was recorded while in background or on player screen.
     * If true, resets the state and returns true to trigger a fetch.
     */
    fun consumeConfigStale(context: Context): Boolean {
        var isStale = isConfigStaleInMemory
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getBoolean(KEY_CONFIG_STALE, false)) {
                isStale = true
                prefs.edit().putBoolean(KEY_CONFIG_STALE, false).apply()
            }
        } catch (e: Exception) {
            Log.e(TAG, "consumeConfigStale: Error reading SharedPreferences", e)
        }
        isConfigStaleInMemory = false
        if (isStale) {
            Log.d(TAG, "consumeConfigStale: Stale flag consumed -> Triggering refresh")
        }
        return isStale
    }

    /**
     * Clears any pending stale flag (e.g. after a successful fetch on splash).
     */
    fun clearStale(context: Context) {
        isConfigStaleInMemory = false
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_CONFIG_STALE, false).apply()
        } catch (e: Exception) {
            Log.e(TAG, "clearStale: Error clearing SharedPreferences", e)
        }
    }
}
