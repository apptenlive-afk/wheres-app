package com.plestar.wheresapp;

import android.Manifest;
import android.app.ActivityManager;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.gms.wearable.PutDataMapRequest;
import com.google.android.gms.wearable.Wearable;
import com.google.android.gms.tasks.Task;
import com.plestar.wheresapp.common.UserHelper;
import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.UpdateAvailability;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.plestar.wheresapp.databinding.ActivityHomeBinding;

import java.util.ArrayList;
import java.util.HashMap;

public class HomeActivity extends AppCompatActivity {
    private ActivityHomeBinding binding;
    private boolean isUiLoaded = false;
    private View globalProgressOverlay;
    private String myId;
    private static final String PREF_TRACKING_CACHE = "tracking_enabled_cache";
    private BillingManager billingManager;
    private boolean isPremiumUser = false;
    private final ActivityResultLauncher<String[]> permissionLauncher = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                Boolean fineLocationGranted = result.getOrDefault(Manifest.permission.ACCESS_FINE_LOCATION, false);
                Boolean backgroundLocationGranted = result.getOrDefault(Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                        false);

                if (fineLocationGranted || backgroundLocationGranted) {
                    checkPermissions();
                } else {
                    Toast.makeText(this,
                            "Permissions are required for the app to function properly.",
                            Toast.LENGTH_LONG).show();
                }
            });
    private int currentUnreadCount = 0;
    private final HashMap<String, Long> lastTimeNotified = new HashMap<>();
    private String myName = "";
    private static final int IMMEDIATE_UPDATE_REQUEST_CODE = 12300000;
    private AppUpdateManager appUpdateManager;
    private com.google.android.gms.location.FusedLocationProviderClient fusedLocationClient;
    private TutorialHelper tutorialHelper;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SharedPreferences prefs = getSharedPreferences("app", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("profile_complete", false)) {
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }

        EdgeToEdge.enable(this,
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), // Status bar
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) // Navigation bar
        );
        appUpdateManager = AppUpdateManagerFactory.create(HomeActivity.this);
        binding = ActivityHomeBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        fusedLocationClient = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(this);
        // WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
        // .setAppearanceLightStatusBars(true);
        ViewCompat.setOnApplyWindowInsetsListener(binding.appBarLayout, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            // Apply top padding to the AppBarLayout so the Toolbar sits below the status
            // bar
            v.setPadding(0, systemBars.top, 0, 0);
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNavigationView, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            // Apply bottom margin/padding so it sits above the gesture bar
            v.setPadding(0, 0, 0, systemBars.bottom);
            return insets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            binding.appBarLayout.setPadding(0, systemBars.top, 0, 0);
            int bottomInset = Math.max(systemBars.bottom, ime.bottom);
            binding.bottomNavigationView.setPadding(0, 0, 0, bottomInset);
            return WindowInsetsCompat.CONSUMED;
        });
        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayShowTitleEnabled(false);
        }

        // Programmatically set the active indicator color to #F0F0F0
        binding.bottomNavigationView.setItemActiveIndicatorColor(
                android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#F0F0F0")));
        // Set transparent background for ripple effect to keep it clean
        binding.bottomNavigationView
                .setItemRippleColor(android.content.res.ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));

        binding.bottomNavigationView.setVisibility(View.GONE);
        globalProgressOverlay = binding.globalProgressOverlay;
        handleUserIdentity();
        syncUidToWear();
        if (getIntent() != null && getIntent().hasExtra("OPEN_FRAGMENT")) {
            handleNotificationClick(getIntent());
        }

        if (getSharedPreferences("app", MODE_PRIVATE).getBoolean("profile_complete", false)) {
            checkLocationSettings();
        }

        setupBackNavigation();
    }

    private void setupBackNavigation() {
        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
                    getSupportFragmentManager().popBackStack();
                    if (getSupportActionBar() != null) {
                        getSupportActionBar().setTitle("WheresApp");
                    }
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    private void checkLocationSettings() {
        com.google.android.gms.location.LocationRequest locationRequest = new com.google.android.gms.location.LocationRequest.Builder(
                com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, 10000)
                .setMinUpdateIntervalMillis(5000)
                .build();

        com.google.android.gms.location.LocationSettingsRequest.Builder builder = new com.google.android.gms.location.LocationSettingsRequest.Builder()
                .addLocationRequest(locationRequest);

        com.google.android.gms.location.SettingsClient client = com.google.android.gms.location.LocationServices
                .getSettingsClient(this);
        com.google.android.gms.tasks.Task<com.google.android.gms.location.LocationSettingsResponse> task = client
                .checkLocationSettings(builder.build());

        task.addOnFailureListener(this, e -> {
            if (e instanceof com.google.android.gms.common.api.ResolvableApiException) {
                try {
                    com.google.android.gms.common.api.ResolvableApiException resolvable = (com.google.android.gms.common.api.ResolvableApiException) e;
                    resolvable.startResolutionForResult(HomeActivity.this, 1001);
                } catch (android.content.IntentSender.SendIntentException sendEx) {
                    // Ignore the error.
                }
            }
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        clearAllNotifications();
    }

    private void clearAllNotifications() {
        NotificationManager notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager != null) {
            // This removes all notifications specifically sent by your app
            notificationManager.cancelAll();
        }
    }

    private void syncUidToWear() {
        if (myId == null) {
            myId = getSharedPreferences("app", MODE_PRIVATE).getString("user_id", null);
        }
        if (myId != null) {
            PutDataMapRequest putDataMapReq = PutDataMapRequest.create("/user_id");
            putDataMapReq.getDataMap().putString("uid", myId);
            putDataMapReq.getDataMap().putLong("timestamp", System.currentTimeMillis());
            com.google.android.gms.wearable.PutDataRequest putDataReq = putDataMapReq.asPutDataRequest();
            putDataReq.setUrgent();
            Wearable.getDataClient(this).putDataItem(putDataReq);
        }
    }

    public void setGlobalLoading(boolean isLoading) {
        if (isFinishing())
            return;
        runOnUiThread(() -> {
            if (globalProgressOverlay != null) {
                globalProgressOverlay.setVisibility(isLoading ? View.VISIBLE : View.GONE);

                if (isLoading) {
                    // SAFETY: Auto-hide after 10 seconds to prevent "Stuck Loading" bugs
                    globalProgressOverlay.postDelayed(() -> {
                        if (globalProgressOverlay != null && globalProgressOverlay.getVisibility() == View.VISIBLE) {
                            globalProgressOverlay.setVisibility(View.GONE);
                        }
                    }, 10000);
                }
            }
        });
    }

    private void handleUserIdentity() {
        SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        myId = prefs.getString("user_id", null);
        boolean isProfileComplete = prefs.getBoolean("profile_complete", false);

        if (myId != null && isProfileComplete) {
            // Instant proceed - Use cached data
            proceedWithApp();
            ensureFirebaseAuthSilent();
            return;
        }
        setGlobalLoading(true);
        FirebaseAuth mAuth = FirebaseAuth.getInstance();
        if (myId == null) {
            if (mAuth.getCurrentUser() != null) {
                mAuth.getCurrentUser().getIdToken(true)
                        .addOnSuccessListener(result -> processIdentityFlow(prefs))
                        .addOnFailureListener(e -> {
                            // Cached auth failed — sign in fresh
                            mAuth.signInAnonymously()
                                    .addOnSuccessListener(r -> processIdentityFlow(prefs))
                                    .addOnFailureListener(err -> {
                                        setGlobalLoading(false);
                                        Toast.makeText(this, "Connection Error. Please check internet.",
                                                Toast.LENGTH_LONG).show();
                                    });
                        });
            } else {
                mAuth.signInAnonymously().addOnSuccessListener(authResult -> {
                    processIdentityFlow(prefs);
                }).addOnFailureListener(e -> {
                    setGlobalLoading(false);
                    Toast.makeText(this, "Connection Error. Please restart app.", Toast.LENGTH_SHORT).show();
                });
                /*
                 * if (myId != null && isProfileComplete) {
                 * proceedWithApp();
                 * } else {
                 * processIdentityFlow(prefs);
                 * }
                 */
            }
        } else {
            if (mAuth.getCurrentUser() == null) {
                mAuth.signInAnonymously()
                        .addOnSuccessListener(r -> processIdentityFlow(prefs))
                        .addOnFailureListener(e -> {
                            setGlobalLoading(false);
                            Toast.makeText(this, "Connection Error.", Toast.LENGTH_LONG).show();
                        });
            } else {
                processIdentityFlow(prefs);
            }
        }
    }

    private void ensureFirebaseAuthSilent() {
        FirebaseAuth mAuth = FirebaseAuth.getInstance();
        if (mAuth.getCurrentUser() == null) {
            // Token was cleared (rare). Re-auth silently, don't block anything.
            mAuth.signInAnonymously()
                    .addOnFailureListener(e -> Log.w("HomeActivity", "Silent auth failed: " + e.getMessage()));
        }
    }

    private void processIdentityFlow(SharedPreferences prefs) {
        if (myId == null) {
            generateUniqueId();
        } else {
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                    .getReference("users").child(myId).child("name").get()
                    .addOnCompleteListener(task -> {
                        if (task.isSuccessful() && task.getResult().exists()) {
                            prefs.edit().putBoolean("profile_complete", true).apply();
                            proceedWithApp();
                        } else {
                            showInitialSetupPopup(myId);
                        }
                    });
        }
    }

    private void proceedWithApp() {
        runOnUiThread(() -> {
            setGlobalLoading(false);
            checkPermissions(); // This will eventually call setupApp()
            listenForNotifications();
        });
    }

    private void listenForNotifications() {
        AppDatabase db = AppDatabase.getInstance(this);

        db.notificationDao().getUnreadNotificationsCount()
                .observe(this, count -> {
                    if (count != null) {
                        currentUnreadCount = count;
                        updateNotificationsBadge(currentUnreadCount);
                    }
                });

        db.notificationDao().getUnreadZonesCount()
                .observe(this, count -> {
                    if (count != null) {
                        updateAlertsBadge(count);
                    }
                });

        db.notificationDao().getUnreadActivityCount()
                .observe(this, count -> {
                    if (count != null) {
                        updateActivityBadge(count);
                    }
                });
    }

    private void updateActivityBadge(int count) {
        com.google.android.material.badge.BadgeDrawable badge = binding.bottomNavigationView
                .getOrCreateBadge(R.id.navigation_history);
        if (count > 0) {
            String displayCount = (count > 10) ? "10+" : String.valueOf(count);
            badge.setVisible(true);
            badge.setText(displayCount);
            badge.setBackgroundColor(ContextCompat.getColor(this, R.color.primary_green));
            badge.setBadgeTextColor(Color.WHITE);
            badge.setMaxCharacterCount(3);
        } else {
            badge.setVisible(false);
            badge.clearNumber();
        }
    }

    private void updateNotificationsBadge(int count) {
        com.google.android.material.badge.BadgeDrawable badge = binding.bottomNavigationView
                .getOrCreateBadge(R.id.navigation_notifications);
        if (count > 0) {
            String displayCount = (count > 10) ? "10+" : String.valueOf(count);
            badge.setVisible(true);
            badge.setText(displayCount);
            badge.setBackgroundColor(ContextCompat.getColor(this, R.color.primary_green));
            badge.setBadgeTextColor(Color.WHITE);
            badge.setMaxCharacterCount(3);
        } else {
            badge.setVisible(false);
            badge.clearNumber();
        }
    }

    private void generateUniqueId() {
        long min = 1_000_000_000L, max = 9_999_999_999L;
        myId = "WA_" + (min + (long) (Math.random() * (max - min)));
        getSharedPreferences("app", MODE_PRIVATE)
                .edit()
                .putString("user_id", myId)
                .apply();
        registerNewUserInFirebase(myId);
        // 2. Check Firebase to ensure this ID isn't already taken
        /*
         * FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
         * .getReference("users").child(candidateId)
         * .addListenerForSingleValueEvent(new
         * com.google.firebase.database.ValueEventListener() {
         * 
         * @Override
         * public void onDataChange(com.google.firebase.database.DataSnapshot snapshot)
         * {
         * if (snapshot.exists()) {
         * // ID exists! Collision detected. Run again to get a new one.
         * generateUniqueId();
         * } else {
         * // ID is unique! Save it.
         * myId = candidateId;
         * getSharedPreferences("app", MODE_PRIVATE)
         * .edit().putString("user_id", myId).apply();
         * 
         * registerNewUserInFirebase(myId);
         * }
         * }
         * 
         * @Override
         * public void onCancelled(com.google.firebase.database.DatabaseError error) {
         * // Handle database error if necessary
         * }
         * });
         */
    }

    private void registerNewUserInFirebase(String id) {
        runOnUiThread(() -> {
            showInitialSetupPopup(id);
        });
    }

    private void showInitialSetupPopup(String id) {
        setGlobalLoading(false);
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog);
        View view = getLayoutInflater().inflate(R.layout.dialog_initial_setup, null);
        builder.setView(view);
        builder.setCancelable(false);
        androidx.appcompat.app.AlertDialog dialog = builder.create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        EditText etName = view.findViewById(R.id.etSetupName);
        EditText etPhone = view.findViewById(R.id.etSetupPhone);
        Button btnSave = view.findViewById(R.id.btnSaveSetup);
        ProgressBar dialogProgress = view.findViewById(R.id.dialogProgressBar);
        etPhone.setVisibility(View.GONE);
        btnSave.setOnClickListener(v -> {
            String name = etName.getText().toString().trim();

            if (name.isEmpty()) {
                Toast.makeText(this, "Please enter name", Toast.LENGTH_SHORT).show();
                return;
            }
            dialogProgress.setVisibility(View.VISIBLE);
            btnSave.setVisibility(View.GONE);
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (dialog.isShowing() && dialogProgress.getVisibility() == View.VISIBLE) {
                    dialogProgress.setVisibility(View.GONE);
                    btnSave.setVisibility(View.VISIBLE);
                    Toast.makeText(this, "Connection slow. Please try again.", Toast.LENGTH_LONG).show();
                }
            }, 10000);

            HashMap<String, Object> initialUpdate = new HashMap<>();
            initialUpdate.put("name", name);
            initialUpdate.put("userId", id);
            initialUpdate.put("trackingEnabled", true);
            initialUpdate.put("privacy", "friends");
            initialUpdate.put("lastUpdated", System.currentTimeMillis());

            UserHelper.saveUserProfile(myId, initialUpdate, new UserHelper.OnComplete() {
                @Override
                public void onFinished() {
                    getSharedPreferences("app", MODE_PRIVATE)
                            .edit()
                            .putBoolean("profile_complete", true)
                            .apply();
                    syncUidToWear();
                    dialog.dismiss();
                    proceedWithApp();
                }

                @Override
                public void onFailed(String error) {
                    dialogProgress.setVisibility(View.GONE);
                    btnSave.setVisibility(View.VISIBLE);
                    Toast.makeText(HomeActivity.this, "Save failed: " + error, Toast.LENGTH_LONG).show();
                }
            });
        });

        dialog.show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.top_app_bar_menu, menu);

        // Style the Settings Header
        MenuItem settingsHeader = menu.findItem(R.id.action_settings_header);
        if (settingsHeader != null) {
            SpannableString s = new SpannableString("Settings");
            s.setSpan(new ForegroundColorSpan(Color.BLACK), 0, s.length(), 0);
            s.setSpan(new StyleSpan(Typeface.BOLD), 0, s.length(), 0);
            settingsHeader.setTitle(s);
        }

        MenuItem divider = menu.findItem(R.id.action_divider);
        if (divider != null) {
            SpannableString s = new SpannableString("────────────────");
            s.setSpan(new ForegroundColorSpan(Color.parseColor("#CCCCCC")), 0, s.length(), 0);
            divider.setTitle(s);
        }

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_settings_header || id == R.id.action_divider) {
            return true;
        }
        if (id == R.id.action_share) {
            shareUserId();
            return true;
        }
        if (id == R.id.action_profile) {
            clearBottomNavSelection();
            replaceFragment(new ProfileFragment(), true);
            return true;
        }
        if (id == R.id.action_app_permissions) {
            clearBottomNavSelection();
            replaceFragment(new AppPermissionsFragment(), true);
            return true;
        }
        if (id == R.id.action_membership) {
            clearBottomNavSelection();
            replaceFragment(new PremiumFragment(), true);
            return true;
        }
        if (id == R.id.action_connections) {
            clearBottomNavSelection();
            replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.DELETE), true);
            return true;
        }
        if (id == R.id.action_alerts) {
            clearBottomNavSelection();
            replaceFragment(new AlertsFragment(), true);
            return true;
        }
        if (id == R.id.action_privacy) {
            clearBottomNavSelection();
            replaceFragment(new PrivacyFragment(), true);
            return true;
        }
        /*
         * if (id == R.id.action_history_visibility) {
         * clearBottomNavSelection();
         * replaceFragment(new HistoryPrivacyFragment());
         * return true;
         * }
         */
        if (id == R.id.action_logout) {
            LogoutHelper.showLogoutDialog(this);
            return true;
        } else if (id == R.id.action_search) {
            Fragment currentFragment = getSupportFragmentManager().findFragmentById(R.id.fragment_container);

            if (!(currentFragment instanceof MapFragment)) {
                MapFragment mapFragment = new MapFragment();

                Bundle args = new Bundle();
                args.putBoolean("show_search_on_start", true);
                mapFragment.setArguments(args);
                binding.bottomNavigationView.setOnItemSelectedListener(null);

                binding.bottomNavigationView.setSelectedItemId(R.id.navigation_contacts);
                binding.bottomNavigationView.setOnItemSelectedListener(item1 -> {
                    handleNavigation(item1.getItemId());
                    return true;
                });
                replaceFragment(mapFragment);
                // binding.bottomNavigationView.setSelectedItemId(R.id.navigation_contacts);
                return true;
            }

            View searchCard = findViewById(R.id.searchCard);
            View spinnerCard = findViewById(R.id.spinnerCard);
            androidx.appcompat.widget.SearchView searchView = findViewById(R.id.searchUser);

            if (searchCard != null && spinnerCard != null) {
                if (searchCard.getVisibility() == View.VISIBLE) {
                    searchCard.setVisibility(View.GONE);
                    spinnerCard.setVisibility(View.VISIBLE);
                    if (searchView != null)
                        searchView.clearFocus();
                } else {
                    searchCard.setVisibility(View.VISIBLE);
                    spinnerCard.setVisibility(View.GONE);
                    searchView.requestFocus();
                    searchView.setIconified(false);
                }
            }
            return true;
        } /*
           * else if (id == R.id.action_privacy) {
           * clearBottomNavSelection();
           * replaceFragment(new PrivacyFragment());
           * return true;
           * }else if (id == R.id.action_contact_options) {
           * clearBottomNavSelection();
           * replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.DELETE));
           * return true;
           * }else if (id == R.id.action_set_alert) {
           * clearBottomNavSelection();
           * replaceFragment(new AlertSettingFragment());
           * //replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.ALERT));
           * return true;
           * }else if (id == R.id.action_profile) {
           * clearBottomNavSelection();
           * replaceFragment(new ProfileFragment());
           * return true;
           * }
           */

        return super.onOptionsItemSelected(item);
    }

    public void clearBottomNavSelection() {
        binding.bottomNavigationView.getMenu().setGroupCheckable(0, true, false);
        for (int i = 0; i < binding.bottomNavigationView.getMenu().size(); i++) {
            binding.bottomNavigationView.getMenu().getItem(i).setChecked(false);
        }
        binding.bottomNavigationView.getMenu().setGroupCheckable(0, true, true);
    }

    private void checkPermissions() {
        // 1. Foreground Location
        if (ContextCompat.checkSelfPermission(this,
                Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            new MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                    .setTitle("Location Access Required")
                    .setMessage(
                            "WheresApp collects location data to enable real-time live tracking and safety alerts even when the app is closed or not in use.\n\nThis allows your contacts to see your position and ensures you receive notifications.")
                    .setPositiveButton("Accept & Continue", (dialog, which) -> {
                        // NOW request the actual system permission
                        requestActualPermission();
                    })
                    .setNegativeButton("Deny", (dialog, which) -> {
                        showDenyExplanation();
                    })
                    .setCancelable(false)
                    .show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (ContextCompat.checkSelfPermission(this,
                    Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                showBackgroundLocationRationale();
                return;
            }
        }
        // 3. Overlay Permission (Android 6+)
        /*
         * if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
         * !Settings.canDrawOverlays(this)) {
         * Toast.makeText(this, "Please enable 'Display over other apps'",
         * Toast.LENGTH_LONG).show();
         * Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
         * Uri.parse("package:" + getPackageName()));
         * startActivityForResult(intent, 101);
         * return;
         * }
         */
        /*
         * if (ContextCompat.checkSelfPermission(this,
         * Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
         * permissionLauncher.launch(new String[]{Manifest.permission.READ_CONTACTS});
         * return;
         * }
         * // 4. Call Screening Role (Android 10+)
         * if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
         * RoleManager roleManager = (RoleManager)
         * getSystemService(Context.ROLE_SERVICE);
         * if (roleManager.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
         * !roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)) {
         * Intent intent =
         * roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING);
         * startActivityForResult(intent, 100);
         * return;
         * }
         * }
         */
        createAlertChannel();
        setupApp();
        // checkBatteryOptimizations();
        checkHomeTutorial();
    }

    /*
     * private void checkBatteryOptimizations() {
     * if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
     * PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
     * boolean isIgnoring = pm != null &&
     * pm.isIgnoringBatteryOptimizations(getPackageName());
     * 
     * boolean isRestricted = false;
     * if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
     * ActivityManager am = (ActivityManager)
     * getSystemService(Context.ACTIVITY_SERVICE);
     * isRestricted = am != null && am.isBackgroundRestricted();
     * }
     * 
     * // Also check for "Remove permissions if app is unused" (API 30+)
     * boolean isAutoRevokeEnabled = true; // Assume enabled if we can't check
     * if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
     * isAutoRevokeEnabled = !getPackageManager().isAutoRevokeWhitelisted();
     * } else {
     * isAutoRevokeEnabled = false; // Not applicable or can't easily check
     * }
     * 
     * if (!isIgnoring || isRestricted || isAutoRevokeEnabled) {
     * com.google.android.material.dialog.MaterialAlertDialogBuilder builder = new
     * com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
     * .setTitle("Reliable Tracking")
     * .setBackground(ContextCompat.getDrawable(this, R.drawable.search_bg))
     * .setCancelable(false)
     * .setNegativeButton("Maybe Later", (d, which) -> d.dismiss())
     * .setOnDismissListener(d -> checkHomeTutorial());
     * 
     * StringBuilder msg = new
     * StringBuilder("To ensure WheresApp stays active in the background and provides real-time safety alerts, please complete the following:"
     * );
     * 
     * if (!isIgnoring) {
     * msg.
     * append("\n\n• Disable battery optimization so the app isn't killed in the background."
     * );
     * builder.setPositiveButton("Set Battery", (d, which) -> {
     * try {
     * Intent intent = new
     * Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
     * intent.setData(Uri.parse("package:" + getPackageName()));
     * startActivity(intent);
     * } catch (Exception e) {
     * try {
     * Intent intent = new
     * Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
     * startActivity(intent);
     * } catch (Exception ex) {
     * Toast.makeText(this, "Please disable battery optimization in settings.",
     * Toast.LENGTH_LONG).show();
     * }
     * }
     * });
     * }
     * 
     * if (isRestricted || isAutoRevokeEnabled) {
     * msg.append("\n\n• Go to App Info and ");
     * if (isRestricted) {
     * msg.append("disable 'Background Restrictions'");
     * if (isAutoRevokeEnabled) msg.append(" and ");
     * }
     * if (isAutoRevokeEnabled) {
     * msg.append("turn OFF 'Remove permissions if app is unused'");
     * }
     * msg.append(".");
     * 
     * builder.setNeutralButton("App Info", (d, which) -> {
     * Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
     * intent.setData(Uri.parse("package:" + getPackageName()));
     * startActivity(intent);
     * });
     * }
     * 
     * builder.setMessage(msg.toString());
     * AlertDialog dialog = builder.show();
     * 
     * if (!isIgnoring) {
     * dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ContextCompat.
     * getColor(this, R.color.primary_green));
     * }
     * if (isRestricted || isAutoRevokeEnabled) {
     * dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(ContextCompat.
     * getColor(this, R.color.primary_green));
     * }
     * dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(ContextCompat.
     * getColor(this, R.color.primary_green));
     * } else {
     * // If no dialog, check tutorial immediately
     * checkHomeTutorial();
     * }
     * } else {
     * checkHomeTutorial();
     * }
     * }
     */
    private void showDenyExplanation() {
        new MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                .setTitle("Feature Limited")
                .setMessage(
                        "Without location permission, WheresApp cannot alert your friends of your safety or show your live route. Would you like to grant permission to enable these features?")
                .setPositiveButton("Re-Try", (dialog, which) -> {
                    checkPermissions();
                })
                .setNegativeButton("I'm Sure", (dialog, which) -> {
                    Toast.makeText(this, "Tracking features will be disabled.", Toast.LENGTH_LONG).show();
                    setupApp();
                })
                .setCancelable(false)
                .show();
    }

    private void requestActualPermission() {
        permissionLauncher.launch(new String[] { Manifest.permission.ACCESS_FINE_LOCATION });
    }

    private void createAlertChannel() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    "ALERT_CHANNEL",
                    "Contact Alerts",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Notifications for time, location, and distance alerts");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private void showBackgroundLocationRationale() {
        new MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                .setTitle("Enable 'Allow all the time'")
                .setMessage(
                        "To track your location while the app is in the background, please select 'Allow all the time' on the next screen.\n\nThis is required for safety alerts to work when your phone is locked.")
                .setPositiveButton("Grant", (d, w) -> {
                    permissionLauncher.launch(new String[] { Manifest.permission.ACCESS_BACKGROUND_LOCATION });
                })
                .setNegativeButton("No thanks", (d, w) -> {
                    Toast.makeText(this, "Background tracking will not work.", Toast.LENGTH_LONG).show();
                    setupApp();
                })
                .setCancelable(false)
                .show();
    }

    private void setupApp() {
        // checkForUpdateAgain();
        if (isUiLoaded || isFinishing())
            return;
        if (myId == null) {
            myId = getSharedPreferences("app", MODE_PRIVATE).getString("user_id", null);
        }
        if (myId == null)
            return;

        checkDeviceSession(); // New Security Check

        initBilling();
        setGlobalLoading(true);
        binding.bottomNavigationView.setVisibility(View.VISIBLE);
        checkTrackingAndStartService();
        loadMainUI();
        isUiLoaded = true;
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (!isFinishing()) {
                checkForUpdateAgain();
            }
        }, 5000);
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
                    return; // Skip the first check to avoid race conditions with local cache
                }

                // Check 1: Explicit logout flag (e.g. from duplicate cleanup)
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

            @Override
            public void onCancelled(@NonNull com.google.firebase.database.DatabaseError error) {
            }
        });
    }

    private void handleForcedLogout() {
        if (isFinishing())
            return;

        new MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                .setTitle("Security Alert")
                .setMessage(
                        "Your account has been logged in on another device. For your safety, you have been logged out from this device.")
                .setPositiveButton("OK", (dialog, which) -> {
                    performLogoutAction();
                })
                .setCancelable(false)
                .show();
    }

    private void performLogoutAction() {
        // Clear Local Data
        getSharedPreferences("app", MODE_PRIVATE).edit().clear().apply();
        getSharedPreferences("local_contacts", MODE_PRIVATE).edit().clear().apply();

        // Clear Notification Database
        new Thread(() -> {
            AppDatabase.getInstance(this).notificationDao().clearAllNotifications();
        }).start();

        // Stop Tracking
        Intent serviceIntent = new Intent(this, LocationService.class);
        stopService(serviceIntent);

        // Redirect to Onboarding
        Intent intent = new Intent(this, OnboardingActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void checkTrackingAndStartService() {
        if (myId == null || myId.isEmpty())
            return;
        boolean cachedIsEnabled = getSharedPreferences("app", MODE_PRIVATE)
                .getBoolean("tracking_enabled_cache", true);

        if (cachedIsEnabled) {
            startLocationService();
        }
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("users")
                .child(myId)
                .child("trackingEnabled")
                .get()
                .addOnSuccessListener(snapshot -> {
                    boolean isEnabled = true;
                    if (snapshot.exists() && snapshot.getValue() != null) {
                        Object val = snapshot.getValue();
                        if (val instanceof Boolean) {
                            isEnabled = (Boolean) val;
                        }
                    }

                    getSharedPreferences("app", MODE_PRIVATE)
                            .edit()
                            .putBoolean("tracking_enabled_cache", isEnabled)
                            .apply();

                    if (!isEnabled && cachedIsEnabled) {
                        Intent stopIntent = new Intent(this, LocationService.class);
                        stopIntent.setAction("STOP_SERVICE");
                        startService(stopIntent);
                    } else if (isEnabled && !cachedIsEnabled) {
                        startLocationService();
                    }
                });
    }

    private void loadMainUI() {
        String searchPhone = getIntent().getStringExtra("searchPhone");
        String routePhone = getIntent().getStringExtra("routePhone");
        if (searchPhone != null) {
            SearchHelper.pendingSearchPhone = searchPhone;
            replaceFragment(new MapFragment());
        } else if (routePhone != null) {
            SearchHelper.pendingRoutePhone = routePhone;
            replaceFragment(new MapFragment());
        } else {
            replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.NORMAL));
        }
        binding.bottomNavigationView.setSelectedItemId(R.id.navigation_contacts);
        binding.bottomNavigationView.setOnItemSelectedListener(item -> {
            handleNavigation(item.getItemId());
            return true;
        });

        binding.bottomNavigationView.setOnItemReselectedListener(item -> {
            handleNavigation(item.getItemId());
        });
    }

    private void checkHomeTutorial() {
        tutorialHelper = new TutorialHelper(this);
        if (tutorialHelper.isTutorialDone("home_topbar_v2_done"))
            return;

        // Give some time for the fragment and toolbar menu items to inflate
        binding.toolbar.postDelayed(() -> {
            if (isFinishing() || isDestroyed())
                return;
            showShareStep();
        }, 1500);
    }

    private void showShareStep() {
        View shareView = findViewById(R.id.action_share);
        if (shareView == null)
            return;

        tutorialHelper.showStep(shareView, "Quick Share & Invite",
                "Tap here to instantly share your location or invite your family members to the WheresApp community.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override
                    public void onNextStep() {
                        showSearchStep();
                    }

                    @Override
                    public void onTutorialFinished() {
                    }

                    @Override
                    public void onSkip() {
                        tutorialHelper.markTutorialDone("home_topbar_v2_done");
                    }
                });
    }

    private void updateAlertsBadge(int count) {
        com.google.android.material.badge.BadgeDrawable badge = binding.bottomNavigationView
                .getOrCreateBadge(R.id.navigation_alerts);
        if (count > 0) {
            String displayCount = (count > 10) ? "10+" : String.valueOf(count);
            badge.setVisible(true);
            badge.setText(displayCount);
            badge.setBackgroundColor(ContextCompat.getColor(this, R.color.primary_green));
            badge.setBadgeTextColor(Color.WHITE);
            badge.setMaxCharacterCount(3);
        } else {
            badge.setVisible(false);
            badge.clearNumber();
        }
    }

    private void clearNotificationBadge() {
        new Thread(() -> {
            AppDatabase.getInstance(this).notificationDao().markAllAsRead();
        }).start();
    }

    private void showSearchStep() {
        View searchView = findViewById(R.id.action_search);
        if (searchView == null) {
            showSettingsStep();
            return;
        }

        tutorialHelper.showStep(searchView, "Global Connection Search",
                "Quickly find any of your connections or search for new family members using their unique ID or phone number.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override
                    public void onNextStep() {
                        showSettingsStep();
                    }

                    @Override
                    public void onTutorialFinished() {
                        showSettingsStep();
                    }

                    @Override
                    public void onSkip() {
                        tutorialHelper.markTutorialDone("home_topbar_v2_done");
                    }
                });
    }

    private void showSettingsStep() {
        // No specific view for overflow in tutorial, skip this step
        tutorialHelper.markTutorialDone("home_topbar_v2_done");
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (fragment instanceof ContactsFragment) {
            ((ContactsFragment) fragment).checkContactsTutorial();
        }
    }

    private void handleNavigation(int id) {
        setGlobalLoading(false);
        if (id == R.id.navigation_contacts) {
            replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.NORMAL), false);
        } else if (id == R.id.navigation_notifications) {
            // Mark system notifications and status alerts as read when visiting the
            // Notifications tab
            new Thread(() -> {
                AppDatabase.getInstance(this).notificationDao().markAllNotificationsTabItemsAsRead();
            }).start();
            replaceFragment(new NotificationsFragment(), false);
        } else if (id == R.id.navigation_alerts) {
            replaceFragment(new AlertManagerFragment(), false);
        } else if (id == R.id.navigation_history) {
            replaceFragment(new ContactAlertsFragment(), false);
        }
    }

    private void startLocationService() {
        Intent intent = new Intent(this, LocationService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent);
            } else {
                startService(intent);
            }
        } catch (Exception e) {
            Log.e("HomeActivity", "Failed to start location service: " + e.getMessage());
        }
    }

    public void updateBottomNavSelection(int itemId) {
        if (binding != null && binding.bottomNavigationView != null) {
            binding.bottomNavigationView.setSelectedItemId(itemId);
        }
    }

    public void replaceFragment(Fragment fragment) {
        replaceFragment(fragment, false);
    }

    public void replaceFragment(Fragment fragment, boolean addToBackStack) {
        Fragment currentFragment = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (currentFragment instanceof AlertsFragment) {
            // Check nested AlertSettingFragment if it exists
            Fragment nested = currentFragment.getChildFragmentManager().findFragmentByTag("f0");
            if (nested instanceof AlertSettingFragment) {
                ((AlertSettingFragment) nested).checkUnsavedChanges(() -> {
                    performFragmentReplacement(fragment, addToBackStack);
                });
                return;
            }
        }

        if (currentFragment instanceof AlertSettingFragment) {
            ((AlertSettingFragment) currentFragment).checkUnsavedChanges(() -> {
                performFragmentReplacement(fragment, addToBackStack);
            });
        } else if (currentFragment instanceof ProfileFragment) {
            ((ProfileFragment) currentFragment).checkUnsavedChanges(() -> {
                performFragmentReplacement(fragment, addToBackStack);
            });
        } else {
            performFragmentReplacement(fragment, addToBackStack);
        }
    }

    public void replaceFragmentWithAlertConfig(String targetId, String targetName, double lat, double lng,
            String placeName) {
        AlertsFragment fragment = AlertsFragment.newInstance(targetId, targetName);
        Bundle args = fragment.getArguments();
        if (args == null)
            args = new Bundle();
        args.putDouble("pending_lat", lat);
        args.putDouble("pending_lng", lng);
        args.putString("pending_place", placeName);
        fragment.setArguments(args);

        clearBottomNavSelection();
        replaceFragment(fragment, true);
    }

    private void performFragmentReplacement(Fragment fragment, boolean addToBackStack) {
        setGlobalLoading(false); // Reset loading state on manual fragment switch
        androidx.fragment.app.FragmentTransaction transaction = getSupportFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, fragment);

        if (addToBackStack) {
            transaction.addToBackStack(null);
        }

        transaction.commit();

        // Update Bottom Nav selection and icons based on fragment type
        if (fragment instanceof MapFragment) {
            binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts)
                    .setIcon(R.drawable.outline_globe_location_pin_24);
            binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts).setChecked(true);
        } else if (fragment instanceof ContactsFragment) {
            binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts)
                    .setIcon(R.drawable.baseline_account_circle_24);
            binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts).setChecked(true);
        } else {
            // Reset Real-Time tab to contacts icon when on other tabs
            binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts)
                    .setIcon(R.drawable.baseline_account_circle_24);

            if (fragment instanceof UserHistoryFragment) {
                // binding.bottomNavigationView.getMenu().findItem(R.id.navigation_history).setChecked(true);
            } else if (fragment instanceof AlertManagerFragment) {
                binding.bottomNavigationView.getMenu().findItem(R.id.navigation_alerts).setChecked(true);
            } else if (fragment instanceof ContactAlertsFragment) {
                binding.bottomNavigationView.getMenu().findItem(R.id.navigation_history).setChecked(true);
            }
        }
    }

    private void handleNotificationClick(Intent intent) {
        if (intent != null && intent.hasExtra("OPEN_FRAGMENT")) {
            setGlobalLoading(true);
            String fragmentToOpen = intent.getStringExtra("OPEN_FRAGMENT");
            String targetId = intent.getStringExtra("TARGET_ID");
            if ("FRIEND_REQUESTS".equals(fragmentToOpen)) {
                binding.bottomNavigationView.setVisibility(View.VISIBLE);
                binding.bottomNavigationView.setSelectedItemId(R.id.navigation_notifications);
                replaceFragment(new NotificationsFragment());
            } else if ("CONTACTS_FRAGMENT".equals(fragmentToOpen)) {
                binding.bottomNavigationView.setVisibility(View.VISIBLE);
                replaceFragment(ContactsFragment.newInstance(ContactsFragment.Mode.NORMAL));
            } else if ("ALERTS".equals(fragmentToOpen)) {
                notifyFriendTheyAreBeingTracked(targetId);
                binding.bottomNavigationView.setVisibility(View.VISIBLE);

                String alertType = intent.getStringExtra("ALERT_TYPE");
                if ("GEOFENCING_ALERT".equals(alertType)) {
                    replaceFragment(new AlertManagerFragment());
                    binding.bottomNavigationView.setSelectedItemId(R.id.navigation_alerts);
                } else {
                    replaceFragment(new NotificationsFragment());
                    binding.bottomNavigationView.setSelectedItemId(R.id.navigation_notifications);
                }
            }
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                setGlobalLoading(false);
            }, 1000);
        }
    }

    private void notifyFriendTheyAreBeingTracked(String targetId) {
        long now = System.currentTimeMillis();
        String logKey = targetId + "_privacy_log";
        long lastLogTime = lastTimeNotified.getOrDefault(logKey, 0L);
        if (now - lastLogTime > 600000) {
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                    .getReference("users")
                    .child(myId)
                    .child("name")
                    .addListenerForSingleValueEvent(new com.google.firebase.database.ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull com.google.firebase.database.DataSnapshot snapshot) {
                            String nameToSave;
                            if (snapshot.exists() && snapshot.getValue() != null) {
                                nameToSave = snapshot.getValue(String.class);
                                myName = nameToSave; // Update global variable too
                            } else {
                                nameToSave = "User " + myId;
                            }
                            DatabaseReference logRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                                    .getReference("tracking_logs")
                                    .child(targetId)
                                    .child(myId);

                            HashMap<String, Object> logData = new HashMap<>();
                            logData.put("fromName", nameToSave);
                            logData.put("timestamp", now);

                            logRef.setValue(logData);
                            lastTimeNotified.put(logKey, now);
                        }

                        @Override
                        public void onCancelled(@NonNull com.google.firebase.database.DatabaseError error) {
                            saveLogWithFallback(targetId, now, logKey);
                        }
                    });
        }
    }

    private void saveLogWithFallback(String targetId, long now, String logKey) {
        DatabaseReference logRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("tracking_logs")
                .child(targetId)
                .child(myId);

        HashMap<String, Object> logData = new HashMap<>();
        logData.put("fromName", "User " + myId);
        logData.put("timestamp", now);
        logRef.setValue(logData);
        lastTimeNotified.put(logKey, now);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == IMMEDIATE_UPDATE_REQUEST_CODE) {
            if (resultCode != RESULT_OK) {
                // If the update is cancelled or fails, restart the update flow again
                Toast.makeText(HomeActivity.this, "Update failed, app cannot continue without updating",
                        Toast.LENGTH_SHORT).show();
                Log.d("UpdateCheck", "Update flow was not successful.");
                checkForUpdateAgain();
            } else {
                Log.d("UpdateCheck", "Update flow completed successfully.");
            }
        }
        // super.onActivityResult(requestCode, resultCode, data);
        if (!isUiLoaded) {
            checkPermissions();
        }
    }

    @Override
    public void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            if (intent.hasExtra("OPEN_FRAGMENT")) {
                handleNotificationClick(intent);
            }
            if (intent.hasExtra("searchPhone")) {
                SearchHelper.pendingSearchPhone = intent.getStringExtra("searchPhone");
                clearBottomNavSelection();
                replaceFragment(new MapFragment());
            }
        }
    }

    public void showUsersOnMap(ArrayList<String> userIds, String categoryName) {
        MapFragment mapFragment = new MapFragment();

        Bundle bundle = new Bundle();
        bundle.putStringArrayList("TARGET_IDS", userIds);
        bundle.putString("CATEGORY_NAME", categoryName);
        mapFragment.setArguments(bundle);

        // Update Bottom Nav to Map View icon for Real-Time tab
        binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts)
                .setIcon(R.drawable.outline_globe_location_pin_24);
        binding.bottomNavigationView.getMenu().findItem(R.id.navigation_contacts).setChecked(true);

        getSupportFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, mapFragment)
                .addToBackStack(null)
                .commit();
    }

    public void showSnapshotOnMap(double lat, double lng, String name, String phone, String picUrl, String placeName,
            String fullAddress, long reachedTime, long leftTime) {
        MapFragment mapFragment = new MapFragment();
        Bundle args = new Bundle();
        args.putBoolean("SNAPSHOT_MODE", true);
        args.putDouble("P_LAT", lat);
        args.putDouble("P_LNG", lng);
        args.putString("P_NAME", name);
        args.putString("P_PHONE", phone);
        args.putString("P_PIC", picUrl);
        args.putString("P_PLACE", placeName);
        args.putString("P_FULL_ADDR", fullAddress);
        args.putLong("P_REACHED", reachedTime);
        args.putLong("P_LEFT", leftTime);
        mapFragment.setArguments(args);

        getSupportFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, mapFragment)
                .addToBackStack(null)
                .commit();
    }

    private void navigateToFragment(Fragment fragment, String title) {
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .addToBackStack(null)
                .commit();

        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(title);
        }
    }

    private void shareUserId() {
        if (myId == null || myId.isEmpty())
            return;
        performAppShare();
        /*
         * String[] options = {"Share Your Location", "Share App"};
         * new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
         * .setTitle("Select Share Option")
         * .setBackground(androidx.core.content.ContextCompat.getDrawable(this,
         * R.drawable.search_bg))
         * .setItems(options, (dialog, which) -> {
         * if (which == 0) {
         * shareCurrentLocation();
         * } else {
         * performAppShare();
         * }
         * })
         * .show();
         */
    }

    private void shareCurrentLocation() {
        if (androidx.core.app.ActivityCompat.checkSelfPermission(this,
                android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Location permission not granted", Toast.LENGTH_SHORT).show();
            return;
        }

        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(myId).get()
                .addOnSuccessListener(snapshot -> {
                    String userName = snapshot.child("name").getValue(String.class);
                    String userPhone = snapshot.child("phone").getValue(String.class);
                    if (userName == null || userName.isEmpty())
                        userName = "User";
                    String finalId = (userPhone == null || userPhone.isEmpty()) ? myId : userPhone;
                    String finalName = userName;

                    fusedLocationClient.getLastLocation().addOnSuccessListener(location -> {
                        if (location != null) {
                            String locationUrl = "https://www.google.com/maps/search/?api=1&query="
                                    + location.getLatitude() + "," + location.getLongitude();
                            String msg = "Hey! This is " + finalName + " (ID: " + finalId + ").\n\n" +
                                    "My current location is: " + locationUrl + "\n\n" +
                                    "Shared via WheresApp";

                            Intent shareIntent = new Intent(Intent.ACTION_SEND);
                            shareIntent.setType("text/plain");
                            shareIntent.putExtra(Intent.EXTRA_TEXT, msg);
                            startActivity(Intent.createChooser(shareIntent, "Share Location via"));
                        } else {
                            Toast.makeText(this, "Unable to get current location. Please ensure GPS is ON.",
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                });
    }

    private void performAppShare() {
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users").child(myId).get()
                .addOnSuccessListener(snapshot -> {
                    String userName = snapshot.child("name").getValue(String.class);
                    String userPhone = snapshot.child("phone").getValue(String.class);

                    if (userName == null || userName.isEmpty())
                        userName = "User";

                    String shareMessage = "Hey! Add me on WheresApp.\n\n" +
                            "Name: " + userName + "\n" +
                            "WheresApp ID: " + (userPhone == null || userPhone.isEmpty() ? myId : userPhone) + "\n\n" +
                            "Download the app here to stay connected:\n" +
                            "https://play.google.com/store/apps/details?id=com.plestar.wheresapp";

                    Intent shareIntent = new Intent(Intent.ACTION_SEND);
                    shareIntent.setType("text/plain");
                    shareIntent.putExtra(Intent.EXTRA_SUBJECT, "My WheresApp ID");
                    shareIntent.putExtra(Intent.EXTRA_TEXT, shareMessage);
                    startActivity(Intent.createChooser(shareIntent, "Share WheresApp ID via"));
                });
    }

    /*
     * @Override
     * public void onBackPressed() {
     * if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
     * getSupportFragmentManager().popBackStack();
     * getSupportActionBar().setTitle("WheresApp");
     * } else {
     * super.onBackPressed();
     * }
     * }
     */
    private void checkForUpdateAgain() {
        if (appUpdateManager == null)
            return;

        // Retry the update process to ensure that the update is mandatory
        Task<AppUpdateInfo> appUpdateInfoTask = appUpdateManager.getAppUpdateInfo();
        appUpdateInfoTask.addOnSuccessListener(appUpdateInfo -> {
            if (appUpdateInfo.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
                Log.d("UpdateCheck", "Update is available.");

                if (appUpdateInfo.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) {
                    // Request the update again.
                    Log.d("UpdateCheck", "Immediate update is allowed.");
                    try {
                        appUpdateManager.startUpdateFlowForResult(
                                appUpdateInfo,
                                AppUpdateType.IMMEDIATE,
                                HomeActivity.this,
                                IMMEDIATE_UPDATE_REQUEST_CODE);
                    } catch (IntentSender.SendIntentException e) {
                        e.printStackTrace();
                        Toast.makeText(this, "Failed to start update process", Toast.LENGTH_SHORT).show();
                        Log.e("UpdateCheck", "Error starting update flow: " + e.getMessage());
                    } catch (ActivityNotFoundException e) {
                        e.printStackTrace();
                        Log.e("UpdateCheck", "Update process could not be started");
                        Toast.makeText(this, "Update process could not be started", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    Log.d("UpdateCheck", "Immediate update is not allowed.");
                }
            } else {
                Log.d("UpdateCheck", "No update is available.");
            }
        }).addOnFailureListener(e -> {
            // Toast.makeText(this, "Failed to check for updates",
            // Toast.LENGTH_SHORT).show();
            Log.e("UpdateCheck", "Failed to check for updates: " + e.getMessage());
        });
    }

    public BillingManager getBillingManager() {
        return billingManager;
    }

    public boolean isPremiumUser() {
        return isPremiumUser;
    }

    private void initBilling() {
        if (myId == null)
            return;

        billingManager = new BillingManager(this, myId);
        billingManager.startConnection(new BillingManager.BillingCallback() {
            @Override
            public void onPremiumStatusChecked(boolean isPremium) {
                isPremiumUser = isPremium;
                // Optional: Notify currently visible fragment if needed
            }

            @Override
            public void onPurchaseFinished(boolean success) {
                if (success) {
                    isPremiumUser = true;
                    binding.bottomNavigationView.setSelectedItemId(R.id.navigation_contacts);
                    Toast.makeText(HomeActivity.this, "🎉 Premium Activated!", Toast.LENGTH_LONG).show();
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        if (!isFinishing()) {
                            recreate();
                        }
                    }, 10);
                } else {
                    Toast.makeText(HomeActivity.this, "Purchase cancelled or failed.", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }
}