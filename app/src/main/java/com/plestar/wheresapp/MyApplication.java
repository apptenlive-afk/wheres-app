package com.plestar.wheresapp;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;
import com.google.android.gms.ads.AdError;
import com.google.android.gms.maps.MapsInitializer;
import com.google.android.gms.maps.OnMapsSdkInitializedCallback;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.appopen.AppOpenAd;
import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory;

public class MyApplication extends Application implements Application.ActivityLifecycleCallbacks, DefaultLifecycleObserver {

    private AppOpenAdManager appOpenAdManager;
    private Activity currentActivity;
    private long lastAdShowTime = 0;
    private static final long AD_COOLDOWN_MS = 10 * 60 * 1000;
    private boolean isColdStart = true;

    @Override
    public void onCreate() {
        super.onCreate();
        
        // 1. INITIALIZE FIREBASE FIRST
        FirebaseApp.initializeApp(this);

        // 2. INITIALIZE APP CHECK IMMEDIATELY AFTER FIREBASE APP
        FirebaseAppCheck firebaseAppCheck = FirebaseAppCheck.getInstance();
        if (BuildConfig.DEBUG) {
            Log.d("MyApplication", "Installing Debug App Check Provider");
            firebaseAppCheck.installAppCheckProviderFactory(
                    com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory.getInstance());
        } else {
            firebaseAppCheck.installAppCheckProviderFactory(
                    com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory.getInstance());
        }
        
        // 3. ENABLE DISK PERSISTENCE
        try {
            com.google.firebase.database.FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).setPersistenceEnabled(true);
        } catch (Exception e) {
            Log.e("MyApplication", "Persistence already enabled or failed: " + e.getMessage());
        }

        // 3. INITIALIZE ADS
        MobileAds.initialize(this, initializationStatus -> {
            Log.d("Ads", "MobileAds Initialized");
        });
        this.registerActivityLifecycleCallbacks(this);
        ProcessLifecycleOwner.get().getLifecycle().addObserver(this);
        appOpenAdManager = new AppOpenAdManager();
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        if (currentActivity == null) {
            Log.d("MyApplication", "No activity, skipping Ads.");
            return;
        }

        // Don't show App Open Ad during onboarding or verification
        if (currentActivity instanceof OnboardingActivity) {
            Log.d("MyApplication", "Onboarding in progress, skipping App Open Ad.");
            return;
        }

        if (currentActivity instanceof HomeActivity) {
            HomeActivity home = (HomeActivity) currentActivity;
            SharedPreferences prefs = home.getSharedPreferences("app", 0);
            if (!prefs.getBoolean("profile_complete", false)) return;
        }

        // --- Ad Frequency Check ---
        long now = System.currentTimeMillis();
        
        if (isColdStart) {
            Log.d("MyApplication", "Fresh launch detected, prioritizing Ad.");
            isColdStart = false; // Reset so multitasking uses cooldown
            appOpenAdManager.showAdIfAvailable(currentActivity, true);
        } else if (now - lastAdShowTime >= AD_COOLDOWN_MS) {
            Log.d("MyApplication", "Cooldown expired, showing Ad.");
            appOpenAdManager.showAdIfAvailable(currentActivity, false);
        } else {
            Log.d("MyApplication", "Multitasking within cooldown, skipping Ad.");
        }
    }

    /** Inner class to manage loading and showing the App Open Ad */
    private class AppOpenAdManager {
        private static final String AD_UNIT_ID = BuildConfig.AD_UNIT_ID;
        private AppOpenAd appOpenAd = null;
        private boolean isLoadingAd = false;
        private boolean isShowingAd = false;
        private boolean shouldShowWhenLoaded = false;
        private long requestTime = 0;

        public void loadAd() {
            if (isLoadingAd || isAdAvailable()) return;

            isLoadingAd = true;
            AdRequest request = new AdRequest.Builder().build();
            AppOpenAd.load(MyApplication.this, AD_UNIT_ID, request,
                    new AppOpenAd.AppOpenAdLoadCallback() {
                        @Override
                        public void onAdLoaded(@NonNull AppOpenAd ad) {
                            appOpenAd = ad;
                            isLoadingAd = false;
                            Log.d("AppOpenAd", "Ad Loaded");
                            
                            // Auto-show if this was requested during cold start and it's fast enough
                            if (shouldShowWhenLoaded && currentActivity != null) {
                                if (System.currentTimeMillis() - requestTime < 5000) {
                                    showAdIfAvailable(currentActivity, false);
                                }
                                shouldShowWhenLoaded = false;
                            }
                        }

                        @Override
                        public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                            isLoadingAd = false;
                            shouldShowWhenLoaded = false;
                            Log.e("AppOpenAd", "Ad Failed: " + loadAdError.getMessage());
                        }
                    });
        }

        private boolean isAdAvailable() {
            return appOpenAd != null;
        }

        public void showAdIfAvailable(@NonNull Activity activity, boolean waitIfLoading) {
            if (isShowingAd) return;
            
            if (!isAdAvailable()) {
                Log.d("AppOpenAd", "Ad not available, loading...");
                if (waitIfLoading) {
                    shouldShowWhenLoaded = true;
                    requestTime = System.currentTimeMillis();
                }
                loadAd();
                return;
            }

            appOpenAd.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override
                public void onAdDismissedFullScreenContent() {
                    appOpenAd = null;
                    isShowingAd = false;
                    loadAd(); // Load next ad
                }

                @Override
                public void onAdFailedToShowFullScreenContent(@NonNull AdError adError) {
                    appOpenAd = null;
                    isShowingAd = false;
                    loadAd();
                }

                @Override
                public void onAdShowedFullScreenContent() {
                    isShowingAd = true;
                    lastAdShowTime = System.currentTimeMillis(); // Update timestamp ONLY when ad actually shows
                }
            });
            appOpenAd.show(activity);
        }
    }

    // Activity Lifecycle Methods
    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {

    }
    @Override public void onActivityStarted(@NonNull Activity activity) { currentActivity = activity; }
    @Override public void onActivityResumed(@NonNull Activity activity) { currentActivity = activity; }
    @Override public void onActivityPaused(@NonNull Activity activity) {}
    @Override public void onActivityStopped(@NonNull Activity activity) {}
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
    @Override public void onActivityDestroyed(@NonNull Activity activity) { currentActivity = null; }
}
