package com.plestar.wheresapp.car;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory;
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory;

public class CarApplication extends Application implements Application.ActivityLifecycleCallbacks {

    private static Activity sCurrentActivity;

    public static Activity getCurrentActivity() {
        return sCurrentActivity;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
        
        // 1. Initialize Firebase
        FirebaseApp.initializeApp(this);

        // 2. Initialize App Check for Car (Automotive)
        FirebaseAppCheck firebaseAppCheck = FirebaseAppCheck.getInstance();
        if (BuildConfig.DEBUG) {
            Log.d("CarApplication", "Installing Debug App Check Provider for Car");
            firebaseAppCheck.installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance());
        } else {
            firebaseAppCheck.installAppCheckProviderFactory(
                    PlayIntegrityAppCheckProviderFactory.getInstance());
        }

        // 3. Enable Persistence
        try {
            com.google.firebase.database.FirebaseDatabase.getInstance(com.plestar.wheresapp.common.BuildConfig.FIREBASE_URL).setPersistenceEnabled(true);
        } catch (Exception e) {
            Log.e("CarApplication", "Persistence already enabled or failed: " + e.getMessage());
        }
    }

    @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}
    @Override public void onActivityStarted(@NonNull Activity activity) { sCurrentActivity = activity; }
    @Override public void onActivityResumed(@NonNull Activity activity) { sCurrentActivity = activity; }
    @Override public void onActivityPaused(@NonNull Activity activity) {}
    @Override public void onActivityStopped(@NonNull Activity activity) { if (sCurrentActivity == activity) sCurrentActivity = null; }
    @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
    @Override public void onActivityDestroyed(@NonNull Activity activity) { if (sCurrentActivity == activity) sCurrentActivity = null; }
}
