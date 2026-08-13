package com.plestar.wheresapp.wear;

import android.app.Application;
import android.util.Log;
import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory;
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory;

public class WearApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        
        // 1. Initialize Firebase
        FirebaseApp.initializeApp(this);

        // 2. Initialize App Check for Watch
        FirebaseAppCheck firebaseAppCheck = FirebaseAppCheck.getInstance();
        if (BuildConfig.DEBUG) {
            Log.d("WearAppCheck", "Initializing Debug Provider for Wear Emulator");
            firebaseAppCheck.installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance());
            
            // Trigger a token fetch to force the Debug Token to appear in Logcat
            firebaseAppCheck.getAppCheckToken(false)
                .addOnSuccessListener(token -> Log.d("WearAppCheck", "Initial check success"))
                .addOnFailureListener(e -> Log.e("WearAppCheck", "Initial check failed: " + e.getMessage()));
        } else {
            firebaseAppCheck.installAppCheckProviderFactory(
                    PlayIntegrityAppCheckProviderFactory.getInstance());
        }

        // 3. Enable Persistence
        try {
            com.google.firebase.database.FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).setPersistenceEnabled(true);
        } catch (Exception e) {
            Log.e("WearApplication", "Persistence already enabled or failed: " + e.getMessage());
        }
    }
}
