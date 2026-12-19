package livecricket.livecrickettv.cricketstreaming.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import livecricket.livecrickettv.cricketstreaming.ads.AdsHelper
import livecricket.livecrickettv.cricketstreaming.ads.AppOpenManager
import livecricket.livecrickettv.cricketstreaming.database.AdEntity
import livecricket.livecrickettv.cricketstreaming.network.AppRepository
import livecricket.livecrickettv.cricketstreaming.R
import livecricket.livecrickettv.cricketstreaming.ads.AdsSPGetSet
import livecricket.livecrickettv.cricketstreaming.utilities.CricketApp
import livecricket.livecrickettv.cricketstreaming.utilities.DialogManager
import livecricket.livecrickettv.cricketstreaming.utilities.SplashPreloader
import livecricket.livecrickettv.cricketstreaming.utilities.Utils
import javax.inject.Inject
import kotlin.coroutines.resume

@SuppressLint("CustomSplashScreen")
@AndroidEntryPoint
class SplashActivity : AppCompatActivity() {

    @Inject
    lateinit var repository: AppRepository
    private var isFlowStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handleNotificationIntent(intent)) {
            return
        }
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.navigationBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        setContentView(R.layout.activity_splash)

        loadSplashBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val extras = intent.extras ?: return false

        val action = extras.getString("action") ?: extras.getString("click_action")
        val rawUrl = extras.getString("app_url")
            ?: extras.getString("url")
            ?: extras.getString("link")
            ?: extras.getString("new_app_url")
            ?: extras.getString("new_app_outside_url")
            ?: extras.getString("newAppUrl")
            ?: extras.getString("store_url")

        val isNewAppAction = action.equals("NEW_APP", ignoreCase = true) ||
                action.equals("APP_PROMO", ignoreCase = true) ||
                action.equals("new_app_promo", ignoreCase = true) ||
                action.equals("new_app", ignoreCase = true)

        if (isNewAppAction || !rawUrl.isNullOrEmpty()) {
            val targetUrl = if (!rawUrl.isNullOrEmpty()) {
                val trimmed = rawUrl.trim()
                when {
                    trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("market://") -> trimmed
                    trimmed.startsWith("play.google.com") -> "https://$trimmed"
                    trimmed.contains(".") -> "https://$trimmed"
                    else -> "https://play.google.com/store/apps/details?id=$trimmed"
                }
            } else {
                "https://play.google.com/store/apps/details?id=$packageName"
            }

            Log.d("LauncherActivity", "Notification click detected -> Redirecting to: $targetUrl")
            try {
                val browserIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(targetUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(browserIntent)
                finish()
                return true
            } catch (e: Exception) {
                Log.e("LauncherActivity", "Failed to launch intent for URL: $targetUrl", e)
            }
        }
        return false
    }


    override fun onResume() {
        super.onResume()
        if (!isFlowStarted) {
            if (!AppOpenManager.checkSniffer(this)) {
                isFlowStarted = true
                lifecycleScope.launch {
                    handleSplashFlow()
                }
            }
        }
    }

    private fun loadSplashBackground() {
        val imgBackground = findViewById<ImageView>(R.id.img_background)
        val preloader = SplashPreloader(this)
        val cachedFile = preloader.getCachedSplashFile()

        if (cachedFile != null) {
            try {
                val bitmap = BitmapFactory.decodeFile(cachedFile.absolutePath)
                if (bitmap != null) {
                    imgBackground.setImageBitmap(bitmap)
                } else {
                    imgBackground.setImageResource(R.drawable.splash_background)
                }
            } catch (e: Exception) {
                imgBackground.setImageResource(R.drawable.splash_background)
            }
        } else {
            imgBackground.setImageResource(R.drawable.splash_background)
        }
    }

    private suspend fun handleSplashFlow() {
        if (!Utils.isInternetAvailable(this)) {
            showNoInternetDialog()
            return
        }

        if (AppOpenManager.checkSniffer(this)) {
            isFlowStarted = false
            return
        }
        fetchConfigAndProceed()
    }

    private suspend fun fetchConfigAndProceed() {
        val loaded = fetchFromMainApi() || fetchFromBackupApi()
        if (!loaded) Log.w("LauncherActivity", "All API calls failed, using DB data")
        proceedWithAppData()
    }
    private suspend fun fetchFromMainApi(): Boolean {
        repeat(2) { index ->
            val attempt = index + 1
            val success = repository.fetchAndSaveConfig(force = true) { ok, error ->
                if (!ok) Log.e("LauncherActivity", "Main API attempt $attempt failed: $error")
            }
            if (success) return true
        }
        return false
    }

    private suspend fun fetchFromBackupApi(): Boolean {
        withContext(Dispatchers.Main) {
            Toast.makeText(this@SplashActivity, "Your internet connection might be slow", Toast.LENGTH_LONG).show()
        }
        return repository.fetchAndSaveConfigFromBackup()
    }
    private suspend fun proceedWithAppData() {
        val app = repository.getApp()
        if (app == null) {
            navigateToMain()
            return
        }

        app.adsTimeCountDown?.let {
            AdsHelper.getInstance(this).setAdInterval(it)
        }
        AdsSPGetSet().setAddFirstTimeSP(this, true)
        val streaming = repository.getStreamingData(app.id).firstOrNull()?.streaming
        val dialogShown = DialogManager.checkAndShowDialog(this, app, streaming, true)
        if (dialogShown) return

        val allAds = repository.getAllAds()
        val adsHandler = AdsHelper.getInstance(this)
        adsHandler.updateCache(app, allAds)

        val appOpenAd = allAds.find { it.adPlacement.equals("AppOpen", ignoreCase = true) }
        val appOpenId = if (appOpenAd?.isActive == true) appOpenAd.adUnitId else null
        (application as CricketApp).appOpenManager?.setAppOpenAdId(appOpenId)

        preloadAds(allAds)
        loadAndShowAppOpenAd(allAds)
    }


    private fun preloadAds(ads: List<AdEntity>) {
        AdsHelper.getInstance(this).preloadAdsByPlatform()
    }

    private suspend fun loadAndShowAppOpenAd(ads: List<AdEntity>) {
        val appOpenAd = ads.find { it.adPlacement.equals("AppOpen", ignoreCase = true) }
        val appOpenId = if (appOpenAd?.isActive == true) appOpenAd.adUnitId else null
        val appOpenManager = (application as CricketApp).appOpenManager

        if (!appOpenId.isNullOrBlank() && appOpenManager != null) {
            suspendCancellableCoroutine { continuation ->
                var isDone = false
                var isShowing = false

                val timeoutHandler = android.os.Handler(android.os.Looper.getMainLooper())
                val timeoutRunnable = Runnable {
                    if (!isDone && !isShowing) {
                        isDone = true
                        if (continuation.isActive) continuation.resume(Unit)
                    }
                }

                // Start 4-second timeout
                timeoutHandler.postDelayed(timeoutRunnable, 4000)

                appOpenManager.fetchAndShowAd(
                    appOpenId,
                    object : AppOpenManager.OnAppOpenAdListener {
                        override fun onAdResult() {
                            timeoutHandler.removeCallbacks(timeoutRunnable)
                            if (!isDone) {
                                isDone = true
                                if (continuation.isActive) continuation.resume(Unit)
                            }
                        }

                        override fun onAdShowed() {
                            isShowing = true
                            // Ad is visible, cancel the timeout and wait for onAdResult (dismissed)
                            timeoutHandler.removeCallbacks(timeoutRunnable)
                        }
                    })

                continuation.invokeOnCancellation {
                    timeoutHandler.removeCallbacks(timeoutRunnable)
                }
            }
        }
        navigateToMain()
    }

    private fun showNoInternetDialog() {
        Utils.showCustomDialog(
            this,
            "No Internet Available!",
            "Please check your internet connection and try again",
            "OK",
            "Cancel",
            false,
            false,
            null,
            { finishAffinity() },
            { }
        )
    }

    private fun showErrorDialog() {
        Utils.showCustomDialog(
            this,
            "Something went wrong!",
            "An error occurred while fetching data from the server. Please try again later.",
            "OK",
            "",
            false,
            false,
            null,
            { finishAffinity() },
            null
        )
    }

    private fun navigateToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
