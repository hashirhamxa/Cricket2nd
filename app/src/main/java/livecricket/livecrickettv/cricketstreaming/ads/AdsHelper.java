package livecricket.livecrickettv.cricketstreaming.ads;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdLoader;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.initialization.InitializationStatus;
import com.google.android.gms.ads.initialization.OnInitializationCompleteListener;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.nativead.NativeAd;
import com.google.android.gms.ads.nativead.NativeAdView;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentForm;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;
import com.unity3d.ads.IUnityAdsInitializationListener;
import com.unity3d.ads.IUnityAdsLoadListener;
import com.unity3d.ads.IUnityAdsShowListener;
import com.unity3d.ads.UnityAds;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import livecricket.livecrickettv.cricketstreaming.BuildConfig;
import livecricket.livecrickettv.cricketstreaming.R;
import livecricket.livecrickettv.cricketstreaming.database.AdEntity;
import livecricket.livecrickettv.cricketstreaming.database.AppDatabase;
import livecricket.livecrickettv.cricketstreaming.database.AppEntity;


public class AdsHelper {
    private static final String TAG = "AdsHandler";
    private static final long AD_EXPIRATION_MS = 4 * 3600 * 1000L; // 4 hours

    private static AdsHelper instance;
    private final Context appContext;
    private final AdTimeManager adTimeManager;
    private final AdsSPGetSet adsSPGetSet;

    // Interstitial State
    private final ExecutorService dbExecutor = Executors.newSingleThreadExecutor();
    private volatile AppEntity appEntity = null;
    private volatile List<AdEntity> adEntityList = null;

    // AdMob Interstitial State
    private InterstitialAd interstitialAd = null;
    private volatile boolean isInterstitialLoading = false;
    private long interstitialLoadTime = 0;

    // AdMob Rewarded State
    private RewardedAd rewardedAd = null;
    private volatile boolean isRewardedLoading = false;
    private long rewardedLoadTime = 0;
    private volatile boolean isRewardedAdShownInSession = false;

    // Unity Interstitial State
    private volatile boolean unityInterstitialLoaded = false;
    private volatile boolean isUnityInterstitialLoading = false;
    private long unityInterstitialLoadTime = 0;

    // Unity Rewarded State
    private volatile boolean unityRewardedLoaded = false;
    private volatile boolean isUnityRewardedLoading = false;
    private long unityRewardedLoadTime = 0;

    private volatile boolean isUnityInitialized = false;
    private volatile boolean isUnityInitializing = false;

    private static final long RETRY_DELAY_MS = 3000L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean interRetried = false;
    private boolean rewardedRetried = false;
    private boolean unityInitRetried = false;
    private String lastInterPlatform = null;
    private String lastRewardedPlatform = null;

    public static boolean interAdShowing = false;

    // Private constructor
    private AdsHelper(Context context) {
        this.appContext = context.getApplicationContext();
        this.adTimeManager = new AdTimeManager(context);
        this.adsSPGetSet = new AdsSPGetSet();
        refreshCache();
    }

    // Singleton getInstance method
    public static synchronized AdsHelper getInstance(Context context) {
        if (instance == null) {
            instance = new AdsHelper(context.getApplicationContext());
        }
        return instance;
    }

    public void setAdInterval(Integer seconds) {
        if (adTimeManager != null && seconds != null) {
            adTimeManager.setAdIntervalInSeconds(seconds);
        }
    }

    public interface OnConsentGatheredListener {
        void onConsentGathered();
    }

    public void gatherConsent(Activity activity, OnConsentGatheredListener listener) {
        if (BuildConfig.DEBUG) {
            if (listener != null) {
                listener.onConsentGathered();
            }
            return;
        }

        ConsentRequestParameters params = new ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent(false)
                .build();

        ConsentInformation consentInformation = UserMessagingPlatform.getConsentInformation(activity);
        consentInformation.requestConsentInfoUpdate(
                activity,
                params,
                () -> {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(
                            activity,
                            formError -> {
                                if (consentInformation.canRequestAds()) {
                                    initializeAdMob(activity, "");
                                }
                                if (listener != null) {
                                    listener.onConsentGathered();
                                }
                            }
                    );
                },
                requestConsentError -> {
                    if (consentInformation.canRequestAds()) {
                        initializeAdMob(activity, "");
                    }
                    if (listener != null) {
                        listener.onConsentGathered();
                    }
                }
        );
    }

    public void showPrivacyOptionsForm(Activity activity, ConsentForm.OnConsentFormDismissedListener listener) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity, listener);
    }

    public boolean isPrivacyOptionsRequired(Context context) {
        ConsentInformation consentInformation = UserMessagingPlatform.getConsentInformation(context);
        return consentInformation.getPrivacyOptionsRequirementStatus() == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED;
    }

    public void initializeAdMob(Activity activity, String appId) {
        if (BuildConfig.DEBUG) {
            return;
        }
        MobileAds.initialize(activity, new OnInitializationCompleteListener() {
            @Override
            public void onInitializationComplete(@NonNull InitializationStatus initializationStatus) {
                Log.d(TAG, "AdMob initialized with App ID: " + appId);
            }
        });
    }

    // =========================================================================
    // CONFIG & PLATFORM HELPERS
    // =========================================================================

    public void refreshCache() {
        refreshCache(null);
    }

    public void refreshCache(Runnable onComplete) {
        dbExecutor.execute(() -> {
            try {
                AppEntity app = AppDatabase.Companion.getDatabase(appContext).appDao().getAppSync();
                List<AdEntity> ads = AppDatabase.Companion.getDatabase(appContext).appDao().getAllAdsSync();
                if (app != null) {
                    appEntity = app;
                }
                if (ads != null) {
                    adEntityList = ads;
                }
            } catch (Exception e) {
                Log.e(TAG, "Error refreshing ads cache from database", e);
            } finally {
                if (onComplete != null) {
                    new Handler(Looper.getMainLooper()).post(onComplete);
                }
            }
        });
    }

    public void updateCache(AppEntity app, List<AdEntity> ads) {
        if (app != null) {
            this.appEntity = app;
        }
        if (ads != null) {
            this.adEntityList = ads;
        }
        mainHandler.post(() -> {
            applyPlatformConfig();
            preloadAdsByPlatform();
        });
    }

    private String getInterstitialPlatform() {
        AppEntity app = appEntity;
        if (app != null && app.getInterstitialPlatform() != null) {
            String p = app.getInterstitialPlatform().trim().toLowerCase();
            if (p.equals("unity") || p.equals("admob") || p.equals("google")) {
                return p.equals("unity") ? "unity" : "admob";
            }
        }
        if (app == null) {
            refreshCache();
        }
        return "admob";
    }

    private String getRewardedPlatform() {
        AppEntity app = appEntity;
        if (app != null && app.getRewardedPlatform() != null) {
            String p = app.getRewardedPlatform().trim().toLowerCase();
            if (p.equals("unity") || p.equals("admob") || p.equals("google")) {
                return p.equals("unity") ? "unity" : "admob";
            }
        }
        if (app == null) {
            refreshCache();
        }
        return "admob";
    }

    private List<AdEntity> getAdEntityList() {
        List<AdEntity> ads = adEntityList;
        if (ads == null) {
            refreshCache();
            return Collections.emptyList();
        }
        return ads;
    }

    private String getAdUnitId(String platform, String placement) {
        for (AdEntity ad : getAdEntityList()) {
            String p = ad.getPlatform();
            boolean match = "unity".equals(platform)
                    ? "unity".equalsIgnoreCase(p)
                    : ("google".equalsIgnoreCase(p) || "admob".equalsIgnoreCase(p));
            String id = ad.getAdUnitId();
            if (match && placement.equalsIgnoreCase(ad.getAdPlacement()) && id != null && !id.trim().isEmpty()) {
                return id;
            }
        }
        return null;
    }

    private void applyPlatformConfig() {
        String inter = getInterstitialPlatform();
        String rew = getRewardedPlatform();

        if (lastInterPlatform != null && !lastInterPlatform.equals(inter)) {
            Log.d(TAG, "Interstitial platform changed " + lastInterPlatform + " -> " + inter);
            interstitialAd = null;
            unityInterstitialLoaded = false;
            interRetried = false;
        }
        if (lastRewardedPlatform != null && !lastRewardedPlatform.equals(rew)) {
            Log.d(TAG, "Rewarded platform changed " + lastRewardedPlatform + " -> " + rew);
            rewardedAd = null;
            unityRewardedLoaded = false;
            rewardedRetried = false;
        }
        lastInterPlatform = inter;
        lastRewardedPlatform = rew;
    }

    public void ensureUnityInitialized(Context context) {
        if (isUnityInitialized || isUnityInitializing) return;
        isUnityInitializing = true;
        try {
            String unityGameId = getAdUnitId("unity", "appId");
            if (unityGameId == null) unityGameId = "800544005";
            final String finalGameId = unityGameId;
            boolean testMode = BuildConfig.DEBUG;
            Context initContext = context != null ? context.getApplicationContext() : appContext;
            UnityAds.initialize(initContext, finalGameId, testMode, new IUnityAdsInitializationListener() {
                @Override
                public void onInitializationComplete() {
                    isUnityInitializing = false;
                    isUnityInitialized = true;
                    unityInitRetried = false;
                    Log.d(TAG, "Unity Ads initialized successfully with Game ID: " + finalGameId);
                    preloadAdsByPlatform();
                }

                @Override
                public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                    isUnityInitializing = false;
                    Log.e(TAG, "Unity Ads initialization failed: " + error + " - " + message);
                    if (!unityInitRetried) {
                        unityInitRetried = true;
                        mainHandler.postDelayed(AdsHelper.this::preloadAdsByPlatform, RETRY_DELAY_MS);
                    }
                }
            });
        } catch (Exception e) {
            isUnityInitializing = false;
            Log.e(TAG, "Failed to initialize Unity Ads", e);
        }
    }

    // =========================================================================
    // INTERSTITIAL ADS
    // =========================================================================

    public boolean isInterstitialAvailable() {
        if (interstitialAd == null) return false;
        long timeSinceLoad = System.currentTimeMillis() - interstitialLoadTime;
        if (timeSinceLoad >= AD_EXPIRATION_MS) {
            Log.d(TAG, "Cached AdMob Interstitial expired (>4h). Discarding.");
            interstitialAd = null;
            return false;
        }
        return true;
    }

    public boolean isUnityInterstitialAvailable() {
        if (!isUnityInitialized || !unityInterstitialLoaded) return false;
        long timeSinceLoad = System.currentTimeMillis() - unityInterstitialLoadTime;
        if (timeSinceLoad >= AD_EXPIRATION_MS) {
            Log.d(TAG, "Cached Unity Interstitial expired (>4h). Discarding.");
            unityInterstitialLoaded = false;
            return false;
        }
        return true;
    }

    public void preloadAdADMOB_X_Inter(Context context, String adUnitId) {
        if (BuildConfig.DEBUG) {
            return;
        }
        if (adUnitId == null || adUnitId.trim().isEmpty()) {
            return;
        }

        if (isInterstitialLoading) {
            Log.d(TAG, "AdMob Interstitial is already loading. Skipping duplicate request.");
            return;
        }
        if (isInterstitialAvailable()) {
            Log.d(TAG, "Valid AdMob Interstitial already cached. Skipping request.");
            return;
        }

        isInterstitialLoading = true;
        Log.d(TAG, "Preloading AdMob Interstitial with Unit ID: " + adUnitId);
        AdRequest adRequest = new AdRequest.Builder().build();

        InterstitialAd.load(appContext, adUnitId, adRequest, new InterstitialAdLoadCallback() {
            @Override
            public void onAdLoaded(@NonNull InterstitialAd ad) {
                isInterstitialLoading = false;
                interstitialAd = ad;
                interstitialLoadTime = System.currentTimeMillis();
                interRetried = false;
                Log.d(TAG, "AdMob Interstitial Ad Loaded successfully for Unit ID '" + adUnitId + "' at " + interstitialLoadTime);
            }

            @Override
            public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                isInterstitialLoading = false;
                interstitialAd = null;
                Log.e(TAG, "AdMob Interstitial Ad failed to load for Unit ID '" + adUnitId + "': " + loadAdError.getMessage());
                scheduleInterstitialRetry();
            }
        });
    }

    public void preloadUnityInterstitial(Context context) {
        if (BuildConfig.DEBUG) return;
        if (isUnityInterstitialLoading || isUnityInterstitialAvailable()) return;
        if (!isUnityInitialized) {
            ensureUnityInitialized(context);
            return; // preloadAdsByPlatform() is re-run when init completes
        }

        String placementId = getAdUnitId("unity", "interstitial");
        if (placementId == null) placementId = "Interstitial_Android";

        final String finalPlacementId = placementId;
        Log.d(TAG, "Preloading Unity Interstitial with Placement ID / Key: " + finalPlacementId);
        isUnityInterstitialLoading = true;
        UnityAds.load(finalPlacementId, new IUnityAdsLoadListener() {
            @Override
            public void onUnityAdsAdLoaded(String placementId) {
                isUnityInterstitialLoading = false;
                unityInterstitialLoaded = true;
                unityInterstitialLoadTime = System.currentTimeMillis();
                interRetried = false;
                Log.d(TAG, "Unity Interstitial loaded successfully for Placement ID: " + placementId);
            }

            @Override
            public void onUnityAdsFailedToLoad(String placementId, UnityAds.UnityAdsLoadError error, String message) {
                isUnityInterstitialLoading = false;
                unityInterstitialLoaded = false;
                Log.e(TAG, "Unity Interstitial failed to load for Placement ID / Key '" + placementId + "': " + error + " - " + message);
                scheduleInterstitialRetry();
            }
        });
    }

    public void preloadAdsByPlatform() {
        refreshCache(() -> {
            applyPlatformConfig();
            interRetried = false;
            rewardedRetried = false;
            preloadInterstitial();
            if (!isRewardedAdShownInSession) preloadRewarded();
        });
    }

    private void preloadInterstitial() {
        if ("unity".equals(getInterstitialPlatform())) {
            preloadUnityInterstitial(appContext);
        } else {
            preloadAdADMOB_X_Inter(appContext, getAdUnitId("admob", "interstitial"));
        }
    }

    private void preloadRewarded() {
        if (isRewardedAdShownInSession) return;
        if ("unity".equals(getRewardedPlatform())) {
            preloadUnityRewarded(appContext);
        } else {
            preloadRewardedAd(appContext, getAdUnitId("admob", "rewarded"));
        }
    }

    private void scheduleInterstitialRetry() {
        if (interRetried) return;
        interRetried = true;
        mainHandler.postDelayed(this::preloadInterstitial, RETRY_DELAY_MS);
    }

    private void scheduleRewardedRetry() {
        if (rewardedRetried || isRewardedAdShownInSession) return;
        rewardedRetried = true;
        mainHandler.postDelayed(this::preloadRewarded, RETRY_DELAY_MS);
    }

    public void showInterstitialAdWithTimer(Activity activity) {
        showRewardedOrInterstitialAd(activity, null);
    }

    public void showInterstitialAdWithTimer(Activity activity, Runnable onAdClosed) {
        showRewardedOrInterstitialAd(activity, onAdClosed);
    }

    public void showAd_Mob_X_Inter_With_Time(Activity activity) {
        showRewardedOrInterstitialAd(activity, null);
    }

    public void showAd_Mob_X_Inter_With_Time(Activity activity, Runnable onAdClosed) {
        showRewardedOrInterstitialAd(activity, onAdClosed);
    }

    public void showRewardedOrInterstitialAd(Activity activity) {
        showRewardedOrInterstitialAd(activity, null);
    }

    /**
     * Priority Ad Method:
     * Shows 1 Rewarded Ad per session if available.
     * If Rewarded Ad is unavailable, already shown this session, or fails to show,
     * falls back to Interstitial Ad on the configured platform.
     */
    public void showRewardedOrInterstitialAd(Activity activity, Runnable onAdClosed) {
        Runnable safeCallback = new Runnable() {
            private boolean called = false;
            @Override
            public void run() {
                if (!called) {
                    called = true;
                    if (onAdClosed != null) {
                        new Handler(Looper.getMainLooper()).post(onAdClosed);
                    }
                }
            }
        };

        if (BuildConfig.DEBUG) {
            safeCallback.run();
            return;
        }

        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            Log.w(TAG, "Host activity is finishing/destroyed. Cancelling ad display.");
            safeCallback.run();
            return;
        }

        boolean isFirstAd = adsSPGetSet.getAddFirstTimeSP(activity);
        boolean canShowByTimer = adTimeManager.canShowAd();

        if (!isFirstAd && !canShowByTimer) {
            safeCallback.run();
            return;
        }

        if (!isRewardedAdShownInSession) {
            boolean unity = "unity".equals(getRewardedPlatform());
            if (unity ? isUnityRewardedAvailable() : isRewardedAvailable()) {
                if (unity) showUnityRewarded(activity, safeCallback);
                else showAdMobRewarded(activity, safeCallback);
                return;
            }
        }
        showInterstitial(activity, safeCallback);
    }

    private void showInterstitial(Activity activity, Runnable cb) {
        boolean unity = "unity".equals(getInterstitialPlatform());
        if (unity ? isUnityInterstitialAvailable() : isInterstitialAvailable()) {
            if (unity) showUnityInterstitial(activity, cb);
            else showAdMobInterstitial(activity, cb);
        } else {
            cb.run();
            preloadAdsByPlatform();
        }
    }

    private void showAdMobInterstitial(Activity activity, Runnable safeCallback) {
        if (!isInterstitialAvailable()) {
            Log.d(TAG, "AdMob Interstitial not ready.");
            safeCallback.run();
            preloadAdsByPlatform();
            return;
        }

        InterstitialAd adToShow = interstitialAd;
        interstitialAd = null;

        adToShow.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override
            public void onAdDismissedFullScreenContent() {
                Log.d(TAG, "AdMob Interstitial dismissed.");
                interAdShowing = false;
                adTimeManager.setLastAdShownTime(System.currentTimeMillis());
                adsSPGetSet.setAddFirstTimeSP(activity, false);
                safeCallback.run();
                preloadAdsByPlatform();
            }

            @Override
            public void onAdFailedToShowFullScreenContent(@NonNull com.google.android.gms.ads.AdError adError) {
                Log.e(TAG, "AdMob Interstitial failed to show: " + adError.getMessage());
                interAdShowing = false;
                safeCallback.run();
                preloadAdsByPlatform();
            }

            @Override
            public void onAdShowedFullScreenContent() {
                interAdShowing = true;
            }
        });

        adToShow.show(activity);
    }

    private void showUnityInterstitial(Activity activity, Runnable safeCallback) {
        if (!isUnityInitialized || !isUnityInterstitialAvailable()) {
            Log.d(TAG, "Unity Interstitial not ready.");
            safeCallback.run();
            preloadAdsByPlatform();
            return;
        }

        unityInterstitialLoaded = false;
        try {
            activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } catch (Exception ignored) {}

        String placementId = getAdUnitId("unity", "interstitial");
        if (placementId == null) placementId = "Interstitial_Android";

        UnityAds.show(activity, placementId, new IUnityAdsShowListener() {
            @Override
            public void onUnityAdsShowComplete(String placementId, UnityAds.UnityAdsShowCompletionState state) {
                Log.d(TAG, "Unity Interstitial shown and completed.");
                interAdShowing = false;
                adTimeManager.setLastAdShownTime(System.currentTimeMillis());
                adsSPGetSet.setAddFirstTimeSP(activity, false);
                safeCallback.run();
                preloadAdsByPlatform();
            }

            @Override
            public void onUnityAdsShowFailure(String placementId, UnityAds.UnityAdsShowError error, String message) {
                Log.e(TAG, "Unity Interstitial failed to show: " + error + " - " + message);
                interAdShowing = false;
                safeCallback.run();
                preloadAdsByPlatform();
            }

            @Override
            public void onUnityAdsShowStart(String placementId) {
                interAdShowing = true;
            }

            @Override
            public void onUnityAdsShowClick(String placementId) {}
        });
    }

    // =========================================================================
    // REWARDED ADS
    // =========================================================================

    public boolean isRewardedAvailable() {
        if (rewardedAd == null) return false;
        long timeSinceLoad = System.currentTimeMillis() - rewardedLoadTime;
        if (timeSinceLoad >= AD_EXPIRATION_MS) {
            Log.d(TAG, "Cached AdMob Rewarded expired (>4h). Discarding.");
            rewardedAd = null;
            return false;
        }
        return true;
    }

    public boolean isUnityRewardedAvailable() {
        if (!isUnityInitialized || !unityRewardedLoaded) return false;
        long timeSinceLoad = System.currentTimeMillis() - unityRewardedLoadTime;
        if (timeSinceLoad >= AD_EXPIRATION_MS) {
            Log.d(TAG, "Cached Unity Rewarded expired (>4h). Discarding.");
            unityRewardedLoaded = false;
            return false;
        }
        return true;
    }

    public void preloadRewardedAd(Context context, String adUnitId) {
        if (BuildConfig.DEBUG) {
            return;
        }
        if (isRewardedAdShownInSession) {
            Log.d(TAG, "Rewarded ad already shown in this session. Skipping preload.");
            return;
        }
        if (adUnitId == null || adUnitId.trim().isEmpty()) {
            return;
        }

        if (isRewardedLoading) {
            Log.d(TAG, "AdMob Rewarded is already loading. Skipping duplicate request.");
            return;
        }
        if (isRewardedAvailable()) {
            Log.d(TAG, "Valid AdMob Rewarded already present in memory. Skipping request.");
            return;
        }

        isRewardedLoading = true;
        Log.d(TAG, "Preloading AdMob Rewarded with Unit ID: " + adUnitId);
        AdRequest adRequest = new AdRequest.Builder().build();

        RewardedAd.load(appContext, adUnitId, adRequest, new RewardedAdLoadCallback() {
            @Override
            public void onAdLoaded(@NonNull RewardedAd ad) {
                isRewardedLoading = false;
                rewardedAd = ad;
                rewardedLoadTime = System.currentTimeMillis();
                rewardedRetried = false;
                Log.d(TAG, "AdMob Rewarded Ad Loaded successfully for Unit ID '" + adUnitId + "' at " + rewardedLoadTime);
            }

            @Override
            public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                isRewardedLoading = false;
                rewardedAd = null;
                Log.e(TAG, "AdMob Rewarded Ad failed to load for Unit ID '" + adUnitId + "': " + loadAdError.getMessage());
                scheduleRewardedRetry();
            }
        });
    }

    public void preloadUnityRewarded(Context context) {
        if (BuildConfig.DEBUG) return;
        if (isRewardedAdShownInSession) return;
        if (isUnityRewardedLoading || isUnityRewardedAvailable()) return;
        if (!isUnityInitialized) {
            ensureUnityInitialized(context);
            return; // preloadAdsByPlatform() is re-run when init completes
        }

        String placementId = getAdUnitId("unity", "rewarded");
        if (placementId != null) {
            Log.d(TAG, "Unity Reward Placement ID from db: " + placementId);
        } else {
            placementId = "Rewarded_Android";
        }

        final String finalPlacementId = placementId;
        Log.d(TAG, "Preloading Unity Rewarded with Placement ID / Key: " + finalPlacementId);
        isUnityRewardedLoading = true;
        UnityAds.load(finalPlacementId, new IUnityAdsLoadListener() {
            @Override
            public void onUnityAdsAdLoaded(String placementId) {
                isUnityRewardedLoading = false;
                unityRewardedLoaded = true;
                unityRewardedLoadTime = System.currentTimeMillis();
                rewardedRetried = false;
                Log.d(TAG, "Unity Rewarded loaded successfully for Placement ID: " + placementId);
            }

            @Override
            public void onUnityAdsFailedToLoad(String placementId, UnityAds.UnityAdsLoadError error, String message) {
                isUnityRewardedLoading = false;
                unityRewardedLoaded = false;
                Log.e(TAG, "Unity Rewarded failed to load for Placement ID / Key '" + placementId + "': " + error + " - " + message);
                scheduleRewardedRetry();
            }
        });
    }

    private void showAdMobRewarded(Activity activity, Runnable safeCallback) {
        if (!isRewardedAvailable()) {
            Log.d(TAG, "AdMob Rewarded not ready.");
            showInterstitial(activity, safeCallback);
            return;
        }

        RewardedAd adToShow = rewardedAd;
        rewardedAd = null;

        adToShow.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override
            public void onAdDismissedFullScreenContent() {
                Log.d(TAG, "AdMob Rewarded dismissed.");
                interAdShowing = false;
                adsSPGetSet.setRewardAdShownSP(activity, true);
                adTimeManager.setLastAdShownTime(System.currentTimeMillis());
                adsSPGetSet.setAddFirstTimeSP(activity, false);
                safeCallback.run();
                preloadAdsByPlatform();
            }

            @Override
            public void onAdFailedToShowFullScreenContent(@NonNull com.google.android.gms.ads.AdError adError) {
                Log.e(TAG, "AdMob Rewarded failed to show: " + adError.getMessage());
                interAdShowing = false;
                showInterstitial(activity, safeCallback);
            }

            @Override
            public void onAdShowedFullScreenContent() {
                interAdShowing = true;
                isRewardedAdShownInSession = true;
            }
        });

        adToShow.show(activity, rewardItem -> {
            Log.d(TAG, "User completed AdMob rewarded ad.");
        });
    }

    private void showUnityRewarded(Activity activity, Runnable safeCallback) {
        if (!isUnityInitialized || !isUnityRewardedAvailable()) {
            Log.d(TAG, "Unity Rewarded not ready.");
            showInterstitial(activity, safeCallback);
            return;
        }

        unityRewardedLoaded = false;

        String placementId = getAdUnitId("unity", "rewarded");
        if (placementId == null) placementId = "Rewarded_Android";

        UnityAds.show(activity, placementId, new IUnityAdsShowListener() {
            @Override
            public void onUnityAdsShowComplete(String placementId, UnityAds.UnityAdsShowCompletionState state) {
                Log.d(TAG, "Unity Rewarded completed with state: " + state);
                interAdShowing = false;
                if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED) {
                    adsSPGetSet.setRewardAdShownSP(activity, true);
                }
                adTimeManager.setLastAdShownTime(System.currentTimeMillis());
                adsSPGetSet.setAddFirstTimeSP(activity, false);
                safeCallback.run();
                preloadAdsByPlatform();
            }

            @Override
            public void onUnityAdsShowFailure(String placementId, UnityAds.UnityAdsShowError error, String message) {
                Log.e(TAG, "Unity Rewarded failed to show: " + error + " - " + message);
                interAdShowing = false;
                showInterstitial(activity, safeCallback);
            }

            @Override
            public void onUnityAdsShowStart(String placementId) {
                interAdShowing = true;
                isRewardedAdShownInSession = true;
            }

            @Override
            public void onUnityAdsShowClick(String placementId) {}
        });
    }

    public void showRewardedAd(Activity activity) {
        showRewardedAd(activity, null, null);
    }

    public void showRewardedAd(Activity activity, Runnable onRewarded, Runnable onDismissed) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            if (onDismissed != null) onDismissed.run();
            return;
        }

        if ("unity".equals(getRewardedPlatform())) {
            if (isUnityInitialized && isUnityRewardedAvailable()) {
                unityRewardedLoaded = false;
                String placementId = getAdUnitId("unity", "rewarded");
                if (placementId == null) placementId = "Rewarded_Android";

                UnityAds.show(activity, placementId, new IUnityAdsShowListener() {
                    @Override public void onUnityAdsShowStart(String id) {
                        isRewardedAdShownInSession = true;
                    }
                    @Override public void onUnityAdsShowComplete(String id, UnityAds.UnityAdsShowCompletionState state) {
                        adTimeManager.setLastAdShownTime(System.currentTimeMillis());
                        if (state == UnityAds.UnityAdsShowCompletionState.COMPLETED && onRewarded != null) onRewarded.run();
                        if (onDismissed != null) onDismissed.run();
                        preloadAdsByPlatform();
                    }
                    @Override public void onUnityAdsShowFailure(String id, UnityAds.UnityAdsShowError error, String message) {
                        if (onDismissed != null) onDismissed.run();
                        preloadAdsByPlatform();
                    }
                    @Override public void onUnityAdsShowClick(String id) {}
                });
            } else {
                Log.d(TAG, "No rewarded ads available for explicit showRewardedAd.");
                if (onDismissed != null) onDismissed.run();
            }
        } else {
            if (isRewardedAvailable()) {
                RewardedAd adToShow = rewardedAd;
                rewardedAd = null;

                adToShow.setFullScreenContentCallback(new FullScreenContentCallback() {
                    @Override
                    public void onAdDismissedFullScreenContent() {
                        adTimeManager.setLastAdShownTime(System.currentTimeMillis());
                        if (onDismissed != null) onDismissed.run();
                    }

                    @Override
                    public void onAdFailedToShowFullScreenContent(@NonNull com.google.android.gms.ads.AdError adError) {
                        if (onDismissed != null) onDismissed.run();
                    }

                    @Override
                    public void onAdShowedFullScreenContent() {
                        isRewardedAdShownInSession = true;
                    }
                });
                adToShow.show(activity, rewardItem -> {
                    if (onRewarded != null) onRewarded.run();
                });
            } else {
                Log.d(TAG, "No rewarded ads available for explicit showRewardedAd.");
                if (onDismissed != null) onDismissed.run();
            }
        }
    }

    // =========================================================================
    // BANNER & NATIVE ADS
    // =========================================================================

    public void loadAdaptiveADMOB_X_Banner(Activity activity, RelativeLayout adContainerView, String bannerId) {
        if (BuildConfig.DEBUG || activity == null || adContainerView == null || bannerId == null || bannerId.isEmpty()) {
            return;
        }

        AdView adView = new AdView(activity);
        adView.setAdUnitId(bannerId);
        adContainerView.removeAllViews();
        adContainerView.addView(adView);

        AdSize adSize = getBannerAdSize(activity);
        adView.setAdSize(adSize);
        adView.loadAd(new AdRequest.Builder().build());
    }

    private AdSize getBannerAdSize(Activity activity) {
        DisplayMetrics displayMetrics = new DisplayMetrics();
        activity.getWindowManager().getDefaultDisplay().getMetrics(displayMetrics);
        int adWidth = (int) (displayMetrics.widthPixels / displayMetrics.density);
        return AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, adWidth);
    }

    public void loadNativeBannerAd(Context context, NativeAdView adView, String nativeId) {
        if (BuildConfig.DEBUG || context == null || adView == null || nativeId == null || nativeId.isEmpty()) {
            return;
        }

        AdLoader adLoader = new AdLoader.Builder(context, nativeId)
                .forNativeAd(nativeAd -> populateNativeAdView(nativeAd, adView))
                .withAdListener(new AdListener() {
                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError adError) {
                        adView.setVisibility(View.GONE);
                    }
                }).build();
        adLoader.loadAd(new AdRequest.Builder().build());
    }

    private void populateNativeAdView(NativeAd nativeAd, NativeAdView adView) {
        if (adView == null || nativeAd == null) return;

        TextView headlineView = adView.findViewById(R.id.ad_headline);
        if (headlineView != null) {
            if (nativeAd.getHeadline() != null) {
                headlineView.setText(nativeAd.getHeadline());
                adView.setHeadlineView(headlineView);
            } else {
                headlineView.setVisibility(View.GONE);
            }
        }

        ImageView iconView = adView.findViewById(R.id.ad_app_icon);
        if (iconView != null) {
            if (nativeAd.getIcon() != null) {
                iconView.setImageDrawable(nativeAd.getIcon().getDrawable());
                iconView.setVisibility(View.VISIBLE);
                adView.setIconView(iconView);
            } else {
                iconView.setVisibility(View.GONE);
            }
        }

        View callToActionView = adView.findViewById(R.id.ad_call_to_action);
        if (callToActionView != null) {
            if (nativeAd.getCallToAction() != null) {
                if (callToActionView instanceof TextView) {
                    ((TextView) callToActionView).setText(nativeAd.getCallToAction());
                }
                callToActionView.setVisibility(View.VISIBLE);
                adView.setCallToActionView(callToActionView);
            } else {
                callToActionView.setVisibility(View.GONE);
            }
        }

        adView.setNativeAd(nativeAd);
        adView.setVisibility(View.VISIBLE);
    }
}
