package livecricket.livecrickettv.cricketstreaming.utilities

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.google.android.gms.ads.MobileAds
import dagger.hilt.android.HiltAndroidApp
import livecricket.livecrickettv.cricketstreaming.activities.SplashActivity
import livecricket.livecrickettv.cricketstreaming.ads.AppOpenManager
import livecricket.livecrickettv.cricketstreaming.linksSync.LiveSyncManager
import livecricket.livecrickettv.cricketstreaming.network.AppRepository
import livecricket.livecrickettv.cricketstreaming.newplayer.NewPlayerActivity
import javax.inject.Inject

@HiltAndroidApp
class CricketApp : Application() {

    @Inject
    lateinit var repository: AppRepository

    var appOpenManager: AppOpenManager? = null
        private set
    //Test Unity Id
    //    private final String unityGameID = "14851";
    private val unityGameID = "5607296"
    private val testMode = false
    private var activityReferences = 0
    private var isActivityChangingConfigurations = false

    override fun onCreate() {
        super.onCreate()
        MobileAds.initialize(this) { }
        appOpenManager = AppOpenManager(this, repository)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}

            override fun onActivityStarted(activity: Activity) {
                if (activityReferences == 0 && !isActivityChangingConfigurations) {
                    // App has come to the foreground
                    LiveSyncManager.isAppForeground = true
                    onAppForegrounded(activity)
                }
                activityReferences++
            }

            override fun onActivityResumed(activity: Activity) {
                LiveSyncManager.isAppForeground = true
                LiveSyncManager.isSplashActive = (activity is SplashActivity)
                LiveSyncManager.isPlayerActive = (activity is NewPlayerActivity)
            }
            override fun onActivityPaused(activity: Activity) {
                if (activity is SplashActivity) {
                    LiveSyncManager.isSplashActive = false
                }
                if (activity is NewPlayerActivity) {
                    LiveSyncManager.isPlayerActive = false
                }
            }

            override fun onActivityStopped(activity: Activity) {
                activityReferences--
                isActivityChangingConfigurations = activity.isChangingConfigurations
                if (activityReferences == 0 && !isActivityChangingConfigurations) {
                    // App has gone to the background
                    LiveSyncManager.isAppForeground = false
                    LiveSyncManager.isSplashActive = false
                    LiveSyncManager.isPlayerActive = false
                    onAppBackgrounded()
                }
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun onAppForegrounded(activity: Activity) {
        // Called when app comes to the foreground
        AppOpenManager.checkSniffer(activity)
    }

    private fun onAppBackgrounded() {
        // Called when app goes to the background
    }
}