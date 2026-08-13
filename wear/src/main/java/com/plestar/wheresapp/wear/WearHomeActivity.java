package com.plestar.wheresapp.wear;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.google.firebase.FirebaseApp;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.plestar.wheresapp.common.BuildConfig;
import com.plestar.wheresapp.wear.databinding.ActivityWearHomeBinding;
import java.util.ArrayList;
import java.util.List;

public class WearHomeActivity extends AppCompatActivity {

    private ActivityWearHomeBinding binding;
    private String myId;
    private static final int PERMISSION_REQUEST_CODE = 123;
    private static final int BACKGROUND_LOCATION_REQUEST_CODE = 124;
    private boolean isBackgroundDialogShowing = false;
    private long lastDialogDismissTime = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        if (!getSharedPreferences("app", MODE_PRIVATE).getBoolean("setup_done", false)) {
            startActivity(new Intent(this, WearOnboardingActivity.class));
            finish();
            return;
        }

        if (!getSharedPreferences("app", MODE_PRIVATE).getBoolean("tutorial_done", false)) {
            startActivity(new Intent(this, WearTutorialActivity.class));
            finish();
            return;
        }

        FirebaseApp.initializeApp(this);
        binding = ActivityWearHomeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        myId = getSharedPreferences("app", MODE_PRIVATE).getString("uid", null);
        if (myId != null) {
            binding.tvMyId.setText("ID: " + myId);
            checkDeviceSession(); // New Security Check
        }

        binding.tvBtnRequests.setOnClickListener(v -> startActivity(new Intent(this, WearRequestsActivity.class)));
        binding.tvBtnPrivacy.setOnClickListener(v -> startActivity(new Intent(this, WearPrivacyActivity.class)));
        
        binding.btnShareId.setOnClickListener(v -> performIdShare());

        binding.tvBtnDeleteAccount.setOnClickListener(v -> showDeleteAccountDialog());

        if (getIntent() != null && "REQUESTS".equals(getIntent().getStringExtra("OPEN_PAGE"))) {
            startActivity(new Intent(this, WearRequestsActivity.class));
        }

        checkShowTutorial();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (checkAndRequestPermissions()) {
            if (checkGpsEnabled()) {
                startTrackingService();
            }
        }
    }

    private boolean checkGpsEnabled() {
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        boolean gpsEnabled = false;
        try {
            gpsEnabled = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception ignored) {}

        if (!gpsEnabled) {
            WearDialogHelper.showWearDialog(this, "GPS Disabled", "Please enable GPS for live tracking.", "Settings", "Cancel", 
                () -> startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)), null);
            return false;
        }
        return true;
    }

    private void checkShowTutorial() {
        SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        if (!prefs.getBoolean("tutorial_home_done", false)) {
            showHomeTutorial();
        }
    }

    private void checkDeviceSession() {
        SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        String localDeviceId = prefs.getString("device_id", "");
        
        DatabaseReference userRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("users").child(myId);
        
        userRef.addValueEventListener(new com.google.firebase.database.ValueEventListener() {
            private boolean isFirstFiring = true;

            @Override
            public void onDataChange(@NonNull com.google.firebase.database.DataSnapshot snapshot) {
                if (isFirstFiring) {
                    isFirstFiring = false;
                    return;
                }

                // Check 1: Explicit logout flag
                Boolean loggedOutElsewhere = snapshot.child("loggedOutElsewhere").getValue(Boolean.class);
                if (Boolean.TRUE.equals(loggedOutElsewhere)) {
                    userRef.removeEventListener(this);
                    handleForcedLogout();
                    return;
                }

                // Check 2: Device ID mismatch
                String remoteDeviceId = snapshot.child("deviceId").getValue(String.class);
                if (remoteDeviceId != null && !remoteDeviceId.isEmpty() && !remoteDeviceId.equals(localDeviceId)) {
                    userRef.removeEventListener(this);
                    handleForcedLogout();
                }
            }
            @Override public void onCancelled(@NonNull com.google.firebase.database.DatabaseError error) {}
        });
    }

    private void handleForcedLogout() {
        if (isFinishing()) return;
        
        WearDialogHelper.showWearDialog(this, "Security Alert",
                "Your account has been logged in on another device. You have been logged out.",
                "OK", null,
                this::performLogoutAction, null);
    }

    private void performLogoutAction() {
        // Clear Local Data
        getSharedPreferences("app", MODE_PRIVATE).edit().clear().apply();
        
        // Stop Tracking
        Intent serviceIntent = new Intent(this, WearLocationService.class);
        stopService(serviceIntent);

        // Redirect to Onboarding
        Intent intent = new Intent(this, WearOnboardingActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void showHomeTutorial() {
        WearDialogHelper.showWearDialog(this, "Home Guide", "1. ID: Your tracking ID.\n2. Requests: See requests.\n3. Privacy: Manage visibility.\n4. Share: Send ID to mobile.", "Got it", null, 
            () -> getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("tutorial_home_done", true).apply(), null);
    }

    private void performIdShare() {
        if (myId == null) {
            Toast.makeText(this, "ID not ready", Toast.LENGTH_SHORT).show();
            return;
        }

        String shareMessage = "Hey! Add me on WheresApp.\nWheresApp ID: " + myId + "\n\nDownload: https://play.google.com/store/apps/details?id=com.plestar.wheresapp";

        Intent sendIntent = new Intent();
        sendIntent.setAction(Intent.ACTION_SEND);
        sendIntent.putExtra(Intent.EXTRA_TEXT, shareMessage);
        sendIntent.setType("text/plain");

        Intent chooserIntent = Intent.createChooser(sendIntent, "Share WheresApp ID");
        chooserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(chooserIntent);
    }

    private void showDeleteAccountDialog() {
        WearDialogHelper.showWearDialog(this, "Delete Account",
                "This will permanently delete your device tracking ID and all associated data. This cannot be undone.",
                "Delete", "Cancel",
                () -> {
                    if (myId == null) return;
                    
                    // Show a toast so the user knows it's working
                    Toast.makeText(this, "Deleting account...", Toast.LENGTH_SHORT).show();

                    com.plestar.wheresapp.common.UserHelper.deleteUserCompletely(myId, new com.plestar.wheresapp.common.UserHelper.OnComplete() {
                        @Override
                        public void onFinished() {
                            getSharedPreferences("app", MODE_PRIVATE).edit().clear().apply();
                            getSharedPreferences("tracking_cache", MODE_PRIVATE).edit().clear().apply();
                            getSharedPreferences("BatteryStates", MODE_PRIVATE).edit().clear().apply();
                            getSharedPreferences("LandmarkStates", MODE_PRIVATE).edit().clear().apply();
                            
                            Toast.makeText(WearHomeActivity.this, "Account Deleted", Toast.LENGTH_LONG).show();
                            finishAffinity();
                        }

                        @Override
                        public void onFailed(String error) {
                            Toast.makeText(WearHomeActivity.this, "Delete failed: " + error, Toast.LENGTH_SHORT).show();
                        }
                    });
                }, null);
    }

    private void startTrackingService() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            Intent serviceIntent = new Intent(this, WearLocationService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        }
    }

    private boolean checkAndRequestPermissions() {
        List<String> permissionsNeeded = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsNeeded.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsNeeded.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        if (!permissionsNeeded.isEmpty()) {
            ActivityCompat.requestPermissions(this, permissionsNeeded.toArray(new String[0]), PERMISSION_REQUEST_CODE);
            return false;
        } else {
            checkBackgroundLocation();
            return true;
        }
    }

    private void checkBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                if (isBackgroundDialogShowing || (System.currentTimeMillis() - lastDialogDismissTime < 2000)) return;
                
                isBackgroundDialogShowing = true;
                WearDialogHelper.showWearDialog(this, "Background Location", "WheresApp needs 'Allow all the time' location access to track in background. Please select this in the next screen.", "Grant", "Cancel",
                    () -> {
                        isBackgroundDialogShowing = false;
                        lastDialogDismissTime = System.currentTimeMillis();
                        ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, BACKGROUND_LOCATION_REQUEST_CODE);
                    }, 
                    () -> {
                        isBackgroundDialogShowing = false;
                        lastDialogDismissTime = System.currentTimeMillis();
                    });
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int res : grantResults) {
                if (res != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (allGranted) {
                if (checkGpsEnabled()) {
                    startTrackingService();
                }
                checkBackgroundLocation();
            } else {
                Toast.makeText(this, "Permissions are required for core features.", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == BACKGROUND_LOCATION_REQUEST_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startTrackingService();
            }
        }
    }
}
