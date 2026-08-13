package com.plestar.wheresapp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;

public class LogoutHelper {

    public static void showLogoutDialog(Activity activity) {
        new MaterialAlertDialogBuilder(activity, R.style.CustomMaterialAlertDialog)
                .setTitle("Logout")
                .setMessage("Are you sure you want to log out? All your local configurations and offline settings will be cleared.")
                .setPositiveButton("Logout", (dialog, which) -> {
                    performLogout(activity);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static void performLogout(Activity activity) {
        // Stop background tracking service entirely
        Intent stopIntent = new Intent(activity, LocationService.class);
        stopIntent.setAction("STOP_SERVICE");
        activity.startService(stopIntent);

        // Clear Firebase Auth session
        FirebaseAuth.getInstance().signOut();

        // Wipe all SharedPreferences local storage
        activity.getSharedPreferences("app", Context.MODE_PRIVATE).edit().clear().apply();
        activity.getSharedPreferences("local_contacts", Context.MODE_PRIVATE).edit().clear().apply();
        activity.getSharedPreferences("BatteryStates", Context.MODE_PRIVATE).edit().clear().apply();
        activity.getSharedPreferences("LandmarkStates", Context.MODE_PRIVATE).edit().clear().apply();
        activity.getSharedPreferences("tracking_cache", Context.MODE_PRIVATE).edit().clear().apply();

        Toast.makeText(activity, "Logged out successfully", Toast.LENGTH_SHORT).show();

        // Redirect back to Onboarding Flow cleanly
        Intent intent = new Intent(activity, OnboardingActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(intent);
        activity.finish();
    }
}
