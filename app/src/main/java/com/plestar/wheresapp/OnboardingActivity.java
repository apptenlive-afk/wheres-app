package com.plestar.wheresapp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.FirebaseException;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.plestar.wheresapp.common.CountryHelper;
import com.plestar.wheresapp.common.UserHelper;
import com.plestar.wheresapp.databinding.ActivityOnboardingBinding;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class OnboardingActivity extends AppCompatActivity {

    private ActivityOnboardingBinding binding;
    private SharedPreferences prefs;
    private String userId;
    private String verificationId;
    private PhoneAuthProvider.ForceResendingToken resendToken;
    private FirebaseAuth mAuth;

    private boolean isPhoneVerified = false;
    private boolean isVerifying = false;

    private final ActivityResultLauncher<String[]> locationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                Boolean fineLocationGranted = result.getOrDefault(Manifest.permission.ACCESS_FINE_LOCATION, false);
                
                if (fineLocationGranted != null && fineLocationGranted) {
                    binding.layoutStepName.setVisibility(View.GONE);
                    binding.layoutStepPhone.setVisibility(View.GONE);
                    binding.layoutStepPermission.setVisibility(View.VISIBLE);
                    
                    com.bumptech.glide.Glide.with(this)
                            .load(R.drawable.permission_guide)
                            .override(1000, 1000)
                            .into(binding.imgPermissionGuide);
                } else {
                    Toast.makeText(this, "Location access is required for tracking.", Toast.LENGTH_LONG).show();
                }
            });

    private final ActivityResultLauncher<String> backgroundPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                finishOnboarding();
            });

    private final ActivityResultLauncher<String[]> phonePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean granted = result.getOrDefault(Manifest.permission.READ_PHONE_NUMBERS, false) ||
                        result.getOrDefault(Manifest.permission.READ_PHONE_STATE, false);

                if (granted) {
                    getPhoneFromSIM();
                } else {
                    showPhonePermissionMandatoryRationale();
                }
            });

    private void showPhonePermissionMandatoryRationale() {
        if (isFinishing()) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                .setTitle("Permission Mandatory")
                .setMessage("To ensure the safety and authenticity of our community, WheresApp requires phone number verification via your SIM card.\n\nManual entry is disabled until a verification attempt is made by the system. Please grant the permission to continue.")
                .setPositiveButton("Try Again", (dialog, which) -> {
                    phonePermissionLauncher.launch(new String[]{
                            Manifest.permission.READ_PHONE_NUMBERS,
                            Manifest.permission.READ_PHONE_STATE
                    });
                })
                .setCancelable(false)
                .show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        androidx.activity.EdgeToEdge.enable(this,
                androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        );
        super.onCreate(savedInstanceState);
        binding = ActivityOnboardingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
            androidx.core.graphics.Insets systemBars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return androidx.core.view.WindowInsetsCompat.CONSUMED;
        });

        prefs = getSharedPreferences("app", Context.MODE_PRIVATE);
        userId = prefs.getString("user_id", "");
        mAuth = FirebaseAuth.getInstance();

        com.google.firebase.appcheck.FirebaseAppCheck.getInstance().getAppCheckToken(false)
                .addOnSuccessListener(token -> Log.d("AppCheck", "Token retrieved successfully"))
                .addOnFailureListener(e -> Log.e("AppCheck", "Token fetch failed: " + e.getMessage()));

        if (userId.isEmpty()) {
            generateUniqueId();
        }

        View.OnClickListener showCountryPickerListener = v -> {
            if (!isPhoneVerified) {
                showCountryPickerDialog();
            }
        };

        binding.etCountryCode.setFocusable(false);
        binding.etCountryCode.setClickable(true);
        binding.etCountryCode.setOnClickListener(showCountryPickerListener);
        binding.tilCountryCode.setOnClickListener(showCountryPickerListener);

        binding.etPhone.setFocusable(true);
        binding.etPhone.setFocusableInTouchMode(true);
        binding.etPhone.setEnabled(true);
        binding.etPhone.setOnClickListener(null);

        // Detect and pre-fill country code based on location/SIM/locale
        String defaultCountryCode = CountryHelper.detectCountryCode(this);
        binding.etCountryCode.setText(defaultCountryCode);
        updatePhoneDigitLimit(defaultCountryCode);

        binding.btnNextPhone.setOnClickListener(v -> {
            if (isPhoneVerified) {
                checkExistingAccountAndProceed();
                return;
            }

            String phone = binding.etPhone.getText() != null ? binding.etPhone.getText().toString().trim() : "";
            if (phone.isEmpty()) {
                Toast.makeText(this, "Please enter your phone number", Toast.LENGTH_SHORT).show();
                return;
            }

            String fullPhone = getFullPhoneNumber();
            sendVerificationCode(fullPhone);
        });

        binding.btnVerifyOTP.setOnClickListener(v -> {
            String code = binding.etOTP.getText().toString().trim();
            if (code.length() < 6) {
                Toast.makeText(this, "Enter 6-digit code", Toast.LENGTH_SHORT).show();
                return;
            }
            verifyCode(code);
        });

        binding.btnResendOTP.setOnClickListener(v -> {
            String phone = getFullPhoneNumber();
            resendVerificationCode(phone, resendToken);
        });

        binding.etOTP.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (s.length() == 6) verifyCode(s.toString());
            }
        });

        binding.tvOTPSubtitle.setOnClickListener(v -> {
            binding.layoutStepOTP.setVisibility(View.GONE);
            binding.layoutStepPhone.setVisibility(View.VISIBLE);
        });

        binding.btnContinueName.setOnClickListener(v -> handleIdentitySubmit());

        binding.btnGrantPermission.setOnClickListener(v -> requestBackgroundLocation());
        binding.btnGrantPermission.setText("I Understand, Let's Go");
        
        com.bumptech.glide.Glide.with(this)
                .load(R.drawable.permission_guide)
                .preload();
    }

    private void updatePhoneDigitLimit(String countryCode) {
        if (binding == null) return;
        int maxDigits = CountryHelper.getPhoneDigitLengthForCountry(countryCode);
        binding.etPhone.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(maxDigits) });
        if (binding.etPhone.getText() != null) {
            String current = binding.etPhone.getText().toString();
            if (current.length() > maxDigits) {
                binding.etPhone.setText(current.substring(0, maxDigits));
            }
        }
    }

    private String getFullPhoneNumber() {
        if (binding == null) return "";
        String code = binding.etCountryCode.getText() != null ? binding.etCountryCode.getText().toString().trim() : "";
        String phone = binding.etPhone.getText() != null ? binding.etPhone.getText().toString().trim() : "";
        if (code.isEmpty()) {
            code = CountryHelper.detectCountryCode(this);
            binding.etCountryCode.setText(code);
            updatePhoneDigitLimit(code);
        }
        if (!code.startsWith("+")) {
            code = "+" + code;
            binding.etCountryCode.setText(code);
        }
        phone = phone.replaceFirst("^0+", "");
        return code + phone;
    }

    private void showCountryPickerDialog() {
        if (isFinishing()) return;

        View dialogView = getLayoutInflater().inflate(R.layout.dialog_country_picker, null);
        com.google.android.material.textfield.TextInputEditText etSearch = dialogView.findViewById(R.id.etSearchCountry);
        androidx.recyclerview.widget.RecyclerView rvCountries = dialogView.findViewById(R.id.rvCountries);
        android.widget.TextView tvEmpty = dialogView.findViewById(R.id.tvEmptyState);

        List<CountryHelper.CountryItem> countries = CountryHelper.getAllCountries();

        com.google.android.material.dialog.MaterialAlertDialogBuilder builder =
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                        .setView(dialogView);

        androidx.appcompat.app.AlertDialog dialog = builder.create();

        CountryAdapter adapter = new CountryAdapter(countries, selectedCountry -> {
            binding.etCountryCode.setText(selectedCountry.getCode());
            updatePhoneDigitLimit(selectedCountry.getCode());
            binding.etPhone.requestFocus();
            dialog.dismiss();
        });

        rvCountries.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(this));
        rvCountries.setAdapter(adapter);

        etSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                adapter.filter(s.toString());
                if (adapter.getItemCount() == 0) {
                    tvEmpty.setVisibility(View.VISIBLE);
                    rvCountries.setVisibility(View.GONE);
                } else {
                    tvEmpty.setVisibility(View.GONE);
                    rvCountries.setVisibility(View.VISIBLE);
                }
            }
        });

        dialog.show();
    }

    private void generateUniqueId() {
        long min = 1_000_000_000L, max = 9_999_999_999L;
        userId = "WA_" + (min + (long)(Math.random() * (max - min)));
        prefs.edit().putString("user_id", userId).apply();
    }

    private void getPhoneFromSIM() {
        try {
            SubscriptionManager sm = (SubscriptionManager) getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED &&
                    ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
                return;
            }

            List<SubscriptionInfo> subs = sm.getActiveSubscriptionInfoList();
            String phoneNumber = null;

            if (subs != null && !subs.isEmpty()) {
                for (SubscriptionInfo info : subs) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        phoneNumber = sm.getPhoneNumber(info.getSubscriptionId());
                    } else {
                        phoneNumber = info.getNumber();
                        if (phoneNumber == null || phoneNumber.isEmpty()) {
                            TelephonyManager tm = ((TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE))
                                    .createForSubscriptionId(info.getSubscriptionId());
                            phoneNumber = tm.getLine1Number();
                        }
                    }
                    if (phoneNumber != null && !phoneNumber.isEmpty()) break;
                }
            }

            if (phoneNumber == null || phoneNumber.isEmpty()) {
                TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
                phoneNumber = tm.getLine1Number();
            }

            if (phoneNumber != null && !phoneNumber.isEmpty()) {
                phoneNumber = phoneNumber.replace(" ", "").replace("-", "");
                if (!phoneNumber.startsWith("+")) phoneNumber = "+" + phoneNumber;
                
                String[] split = CountryHelper.splitPhoneNumber(phoneNumber, this);
                binding.etCountryCode.setText(split[0]);
                binding.etPhone.setText(split[1]);
                updatePhoneDigitLimit(split[0]);
                isPhoneVerified = true;

                binding.etCountryCode.setKeyListener(null);
                binding.etCountryCode.setFocusable(false);
                binding.etCountryCode.setFocusableInTouchMode(false);
                binding.etCountryCode.setClickable(false);
                binding.etCountryCode.setTextColor(ContextCompat.getColor(this, R.color.text_main));

                binding.etPhone.setKeyListener(null); 
                binding.etPhone.setFocusable(false);
                binding.etPhone.setFocusableInTouchMode(false);
                binding.etPhone.setClickable(false);
                binding.etPhone.setTextColor(ContextCompat.getColor(this, R.color.text_main));
                Toast.makeText(this, "SIM Identity Verified", Toast.LENGTH_SHORT).show();
            } else {
                showHardwareErrorDialog();
            }
        } catch (Exception e) {
            showHardwareErrorDialog();
        }
    }

    private void showHardwareErrorDialog() {
        if (isFinishing()) return;
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                .setTitle("Hardware Limitation")
                .setMessage("Your SIM card does not store its phone number on the chip. Please enter your phone number manually.")
                .setPositiveButton("OK", (d, w) -> enableManualPhoneEntry())
                .setCancelable(false)
                .show();
    }

    private void enableManualPhoneEntry() {
        if (binding == null) return;
        binding.etCountryCode.setFocusable(true);
        binding.etCountryCode.setFocusableInTouchMode(true);
        binding.etCountryCode.setEnabled(true);

        binding.etPhone.setFocusable(true);
        binding.etPhone.setFocusableInTouchMode(true);
        binding.etPhone.setEnabled(true);
        binding.etPhone.setOnClickListener(null); 
        binding.etPhone.requestFocus();
        Toast.makeText(this, "Manual entry enabled.", Toast.LENGTH_SHORT).show();
    }

    private void sendVerificationCode(String phoneNumber) {
        binding.progressBarPhone.setVisibility(View.VISIBLE);
        binding.btnNextPhone.setEnabled(false);

        PhoneAuthOptions options = PhoneAuthOptions.newBuilder(mAuth)
                .setPhoneNumber(phoneNumber)
                .setTimeout(60L, java.util.concurrent.TimeUnit.SECONDS)
                .setActivity(this)
                .setCallbacks(mCallbacks)
                .build();
        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private void resendVerificationCode(String phoneNumber, PhoneAuthProvider.ForceResendingToken token) {
        if (token == null) return;
        PhoneAuthOptions options = PhoneAuthOptions.newBuilder(mAuth)
                .setPhoneNumber(phoneNumber)
                .setTimeout(60L, java.util.concurrent.TimeUnit.SECONDS)
                .setActivity(this)
                .setCallbacks(mCallbacks)
                .setForceResendingToken(token)
                .build();
        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private final PhoneAuthProvider.OnVerificationStateChangedCallbacks mCallbacks = new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
        @Override
        public void onVerificationCompleted(@NonNull PhoneAuthCredential credential) {
            String code = credential.getSmsCode();
            if (code != null) {
                binding.etOTP.setText(code);
            } else {
                signInWithPhoneAuthCredential(credential);
            }
        }

        @Override
        public void onVerificationFailed(@NonNull FirebaseException e) {
            binding.progressBarPhone.setVisibility(View.GONE);
            binding.btnNextPhone.setEnabled(true);
            Log.e("OTP_Error", "Verification failed. Type: " + e.getClass().getSimpleName() + ", Message: " + e.getMessage());
            String friendlyMessage = "Verification failed. Please try again.";
            if (e.getMessage() != null) {
                if (e.getMessage().contains("App Check")) friendlyMessage = "Safety check failed. Ensure Play Integrity is active.";
                else if (e.getMessage().contains("quota")) friendlyMessage = "SMS quota exceeded for today.";
                else if (e.getMessage().contains("blocked")) friendlyMessage = "Number temporarily blocked.";
            }
            Toast.makeText(OnboardingActivity.this, friendlyMessage, Toast.LENGTH_LONG).show();
        }

        @Override
        public void onCodeSent(@NonNull String verId, @NonNull PhoneAuthProvider.ForceResendingToken token) {
            binding.progressBarPhone.setVisibility(View.GONE);
            binding.btnNextPhone.setEnabled(true);
            verificationId = verId;
            resendToken = token;
            String phone = getFullPhoneNumber();
            binding.tvOTPSubtitle.setText("Sent to " + phone + ". Wrong number? Tap here to change.");
            binding.layoutStepPhone.setVisibility(View.GONE);
            binding.layoutStepOTP.setVisibility(View.VISIBLE);
            Toast.makeText(OnboardingActivity.this, "OTP Sent", Toast.LENGTH_SHORT).show();
        }
    };

    private void verifyCode(String code) {
        if (isPhoneVerified || isVerifying) return;
        isVerifying = true;
        binding.progressBarOTP.setVisibility(View.VISIBLE);
        binding.btnVerifyOTP.setEnabled(false);
        PhoneAuthCredential credential = PhoneAuthProvider.getCredential(verificationId, code);
        signInWithPhoneAuthCredential(credential);
    }

    private void signInWithPhoneAuthCredential(PhoneAuthCredential credential) {
        if (isPhoneVerified) return;
        binding.progressBarOTP.setVisibility(View.VISIBLE);
        binding.btnVerifyOTP.setEnabled(false);

        mAuth.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {
                    isVerifying = false;
                    if (task.isSuccessful()) {
                        if (isPhoneVerified) return;
                        isPhoneVerified = true;
                        binding.progressBarOTP.setVisibility(View.GONE);
                        binding.layoutStepOTP.setVisibility(View.GONE);
                        checkExistingAccountAndProceed();
                    } else {
                        binding.progressBarOTP.setVisibility(View.GONE);
                        binding.btnVerifyOTP.setEnabled(true);
                        Toast.makeText(OnboardingActivity.this, "Invalid code. Please try again.", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void checkExistingAccountAndProceed() {
        String phone = getFullPhoneNumber();
        setLoading(true, "Checking account...");

        UserHelper.findAndCleanupAccounts(phone, "mobile", new UserHelper.OnAccountFound() {
            @Override
            public void onFound(String existingId, Map<String, Object> data) {
                setLoading(false, null);
                String existingName = null;
                if (data != null && data.containsKey("name")) {
                    Object nameObj = data.get("name");
                    if (nameObj != null) existingName = nameObj.toString().trim();
                }

                if (existingName != null && !existingName.isEmpty()) {
                    userId = existingId;
                    prefs.edit().putString("user_id", userId).apply();
                    performFirebaseUpdate(existingName, phone);
                } else {
                    showNameStep();
                }
            }

            @Override
            public void onNotFound() {
                setLoading(false, null);
                showNameStep();
            }

            @Override
            public void onError(String error) {
                setLoading(false, null);
                showNameStep();
            }
        });
    }

    private void showNameStep() {
        if (binding == null) return;
        binding.layoutStepOTP.setVisibility(View.GONE);
        binding.layoutStepPhone.setVisibility(View.GONE);
        binding.layoutStepName.setVisibility(View.VISIBLE);
    }

    private void handleIdentitySubmit() {
        String name = binding.etName.getText().toString().trim();
        String phone = getFullPhoneNumber();
        if (name.isEmpty() || binding.etPhone.getText().toString().trim().isEmpty()) {
            Toast.makeText(this, "Please enter your name and phone number", Toast.LENGTH_SHORT).show();
            return;
        }
        saveProfileToFirebase(name, phone);
    }

    private void setLoading(boolean isLoading, String statusMessage) {
        if (binding == null) return;
        binding.progressBar.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        binding.progressBarPhone.setVisibility(isLoading ? View.VISIBLE : View.GONE);
        binding.btnContinueName.setEnabled(!isLoading);
        binding.btnNextPhone.setEnabled(!isLoading);
        binding.etName.setEnabled(!isLoading);
        if (isLoading && statusMessage != null) Toast.makeText(this, statusMessage, Toast.LENGTH_SHORT).show();
        if (!isPhoneVerified) {
            binding.etCountryCode.setEnabled(!isLoading);
            binding.etPhone.setEnabled(!isLoading);
        }
    }

    private void saveProfileToFirebase(String name, String phone) {
        if (mAuth.getCurrentUser() == null) {
            mAuth.signInAnonymously().addOnSuccessListener(authResult -> performFirebaseUpdate(name, phone))
                    .addOnFailureListener(e -> {
                        setLoading(false, null);
                        Toast.makeText(this, "Authentication failed. Please check internet.", Toast.LENGTH_LONG).show();
                    });
        } else {
            performFirebaseUpdate(name, phone);
        }
    }

    private void performFirebaseUpdate(String name, String phone) {
        setLoading(true, "Synchronizing account...");
        UserHelper.findAndCleanupAccounts(phone, "mobile", new UserHelper.OnAccountFound() {
            @Override
            public void onFound(String existingId, Map<String, Object> data) {
                userId = existingId;
                prefs.edit().putString("user_id", userId).apply();
                String deviceId = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
                Map<String, Object> updates = new HashMap<>();
                updates.put("name", name); 
                updates.put("lastUpdated", System.currentTimeMillis());
                updates.put("deviceId", deviceId);
                updates.put("loggedOutElsewhere", false);

                UserHelper.saveUserProfile(userId, updates, new UserHelper.OnComplete() {
                    @Override
                    public void onFinished() {
                        setLoading(false, null);
                        prefs.edit().putString("user_name", name).putString("user_phone", phone).putString("device_id", deviceId).apply(); 
                        requestForegroundLocation();
                    }
                    @Override public void onFailed(String error) {
                        setLoading(false, null);
                        Toast.makeText(OnboardingActivity.this, "Sync Error: " + error, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override public void onNotFound() { createNewAccount(name, phone); }
            @Override public void onError(String error) {
                setLoading(false, null);
                Toast.makeText(OnboardingActivity.this, "Network Error. Please try again.", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void createNewAccount(String name, String phone) {
        if (userId == null || userId.isEmpty()) generateUniqueId();
        String deviceId = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        Map<String, Object> updates = new HashMap<>();
        updates.put("name", name);
        updates.put("phone", phone);
        updates.put("userId", userId);
        updates.put("type", "mobile");
        updates.put("deviceId", deviceId);
        updates.put("privacy", "friends");
        updates.put("trackingEnabled", true);
        updates.put("lastUpdated", System.currentTimeMillis());
        
        if (mAuth.getCurrentUser() != null) {
            updates.put("authUid", mAuth.getCurrentUser().getUid());
        }

        UserHelper.saveUserProfile(userId, updates, new UserHelper.OnComplete() {
            @Override
            public void onFinished() {
                setLoading(false, null);
                prefs.edit().putString("user_name", name).putString("user_phone", phone).putString("device_id", deviceId).apply();
                requestForegroundLocation();
            }
            @Override public void onFailed(String error) {
                setLoading(false, null);
                Toast.makeText(OnboardingActivity.this, "Database Error: " + error, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void requestForegroundLocation() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this, R.style.CustomMaterialAlertDialog)
                .setTitle("Location Permission")
                .setMessage("WheresApp needs your location for real-time tracking and safety alerts.")
                .setPositiveButton("Allow Access", (dialog, which) -> {
                    locationPermissionLauncher.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION});
                })
                .setCancelable(false).show();
    }

    private void requestBackgroundLocation() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) backgroundPermissionLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        else finishOnboarding();
    }

    private void finishOnboarding() {
        prefs.edit().putBoolean("profile_complete", true).apply();
        startActivity(new Intent(this, HomeActivity.class));
        finish();
    }

    @Override protected void onDestroy() { super.onDestroy(); binding = null; }
}
