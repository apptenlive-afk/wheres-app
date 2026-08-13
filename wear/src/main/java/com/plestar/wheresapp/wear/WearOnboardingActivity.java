package com.plestar.wheresapp.wear;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import com.google.firebase.FirebaseException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import com.plestar.wheresapp.common.CountryHelper;
import com.plestar.wheresapp.common.UserHelper;
import com.plestar.wheresapp.wear.databinding.ActivityWearOnboardingBinding;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class WearOnboardingActivity extends AppCompatActivity {

    private ActivityWearOnboardingBinding binding;
    private String mDetectedCode = "";
    private String verificationId;
    private PhoneAuthProvider.ForceResendingToken resendToken;
    private FirebaseAuth mAuth;
    private String pendingName, pendingPhone;
    private boolean isVerifying = false;
    private final android.os.Handler timeoutHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable timeoutRunnable = () -> {
        if (!isFinishing() && binding.btnWearFinish.getText().toString().equals("Sending...")) {
            binding.btnWearFinish.setEnabled(true);
            binding.btnWearFinish.setText("Create Account");
            Toast.makeText(this, "Request timed out. Please check pairing and try again.", Toast.LENGTH_LONG).show();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        if (savedInstanceState != null) {
            verificationId = savedInstanceState.getString("verificationId");
            pendingName = savedInstanceState.getString("pendingName");
            pendingPhone = savedInstanceState.getString("pendingPhone");
        }

        if (getSharedPreferences("app", MODE_PRIVATE).getBoolean("setup_done", false)) {
            startActivity(new Intent(this, WearHomeActivity.class));
            finish();
            return;
        }

        binding = ActivityWearOnboardingBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        mAuth = FirebaseAuth.getInstance();

        Log.d("WearAppCheck", "App Identity: Pkg=" + getPackageName());
        try {
            com.google.firebase.FirebaseOptions options = com.google.firebase.FirebaseApp.getInstance().getOptions();
            Log.d("WearAppCheck", "Project ID: " + options.getProjectId() + ", Sender: " + options.getGcmSenderId());
        } catch (Exception ignored) {}

        com.google.firebase.appcheck.FirebaseAppCheck.getInstance().getAppCheckToken(false)
                .addOnSuccessListener(token -> Log.d("WearAppCheck", "Token active"))
                .addOnFailureListener(e -> Log.e("WearAppCheck", "Token failure: " + e.getMessage()));

        if (verificationId != null) {
            binding.layoutWearInput.setVisibility(View.GONE);
            binding.layoutWearOTP.setVisibility(View.VISIBLE);
        }

        mDetectedCode = CountryHelper.detectCountryCode(this);
        binding.tvCountryLabel.setText("Country code: " + mDetectedCode);

        binding.btnWearFinish.setOnClickListener(v -> {
            pendingName = binding.etWearName.getText().toString().trim();
            String rawPhone = binding.etWearPhone.getText().toString().trim();
            if (pendingName.isEmpty() || rawPhone.isEmpty()) {
                Toast.makeText(this, "Name and Phone are required", Toast.LENGTH_SHORT).show();
                return;
            } 
            pendingPhone = CountryHelper.formatPhoneNumber(rawPhone, mDetectedCode);
            sendVerificationCode(pendingPhone);
        });

        binding.btnWearVerify.setOnClickListener(v -> {
            String code = binding.etWearOTP.getText().toString().trim();
            if (code.length() < 6) {
                Toast.makeText(this, "Enter 6-digit code", Toast.LENGTH_SHORT).show();
                return;
            }
            verifyCode(code);
        });

        binding.etWearOTP.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (s.length() == 6) verifyCode(s.toString());
            }
        });

        binding.btnWearResend.setOnClickListener(v -> resendVerificationCode(pendingPhone, resendToken));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("verificationId", verificationId);
        outState.putString("pendingName", pendingName);
        outState.putString("pendingPhone", pendingPhone);
    }

    private void sendVerificationCode(String phoneNumber) {
        binding.btnWearFinish.setEnabled(false);
        binding.btnWearFinish.setText("Sending...");
        timeoutHandler.removeCallbacks(timeoutRunnable);
        timeoutHandler.postDelayed(timeoutRunnable, 60000);

        PhoneAuthOptions options = PhoneAuthOptions.newBuilder(mAuth)
                .setPhoneNumber(phoneNumber).setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(this).setCallbacks(mCallbacks).build();
        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private void resendVerificationCode(String phoneNumber, PhoneAuthProvider.ForceResendingToken token) {
        PhoneAuthOptions options = PhoneAuthOptions.newBuilder(mAuth)
                .setPhoneNumber(phoneNumber).setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(this).setCallbacks(mCallbacks).setForceResendingToken(token).build();
        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private final PhoneAuthProvider.OnVerificationStateChangedCallbacks mCallbacks = new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
        @Override
        public void onVerificationCompleted(@NonNull PhoneAuthCredential credential) {
            timeoutHandler.removeCallbacks(timeoutRunnable);
            String code = credential.getSmsCode();
            if (code != null) {
                // SMS retrieved. Let TextWatcher handle verification.
                binding.etWearOTP.setText(code);
            } else {
                // Instant.
                signInWithPhoneAuthCredential(credential);
            }
        }

        @Override
        public void onVerificationFailed(@NonNull FirebaseException e) {
            timeoutHandler.removeCallbacks(timeoutRunnable);
            binding.btnWearFinish.setEnabled(true);
            binding.btnWearFinish.setText("Create Account");
            Log.e("WearOTP_Error", "Failed: " + e.getMessage());
            String msg = "Verification failed. Please retry.";
            if (e.getMessage() != null) {
                if (e.getMessage().contains("App Check")) msg = "Security check failed. Check internet.";
                else if (e.getMessage().contains("Integrity API error (-3)")) msg = "Network error. Check phone pairing.";
                else if (e.getMessage().contains("not authorized")) msg = "Security error. Register Debug Token.";
            }
            Toast.makeText(WearOnboardingActivity.this, msg, Toast.LENGTH_LONG).show();
        }

        @Override
        public void onCodeSent(@NonNull String verId, @NonNull PhoneAuthProvider.ForceResendingToken token) {
            timeoutHandler.removeCallbacks(timeoutRunnable);
            verificationId = verId;
            resendToken = token;
            binding.layoutWearInput.setVisibility(View.GONE);
            binding.layoutWearOTP.setVisibility(View.VISIBLE);
            Toast.makeText(WearOnboardingActivity.this, "OTP Sent", Toast.LENGTH_SHORT).show();
        }
    };

    private void verifyCode(String code) {
        if (isVerifying) return;
        isVerifying = true;
        binding.btnWearVerify.setEnabled(false);
        binding.btnWearVerify.setText("Verifying...");
        PhoneAuthCredential credential = PhoneAuthProvider.getCredential(verificationId, code);
        signInWithPhoneAuthCredential(credential);
    }

    private void signInWithPhoneAuthCredential(PhoneAuthCredential credential) {
        binding.btnWearVerify.setEnabled(false);
        binding.btnWearVerify.setText("Verifying...");

        mAuth.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {
                    isVerifying = false;
                    if (task.isSuccessful()) {
                        findAndReuseAccount(pendingName, pendingPhone);
                    } else {
                        binding.btnWearVerify.setEnabled(true);
                        binding.btnWearVerify.setText("Verify OTP");
                        Toast.makeText(WearOnboardingActivity.this, "Invalid code.", Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void findAndReuseAccount(String name, String phone) {
        binding.btnWearVerify.setEnabled(false);
        binding.btnWearVerify.setText("Syncing ID...");
        UserHelper.findAndCleanupAccounts(phone, "wear", new UserHelper.OnAccountFound() {
            @Override
            public void onFound(String existingId, Map<String, Object> data) {
                String deviceId = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
                Map<String, Object> updates = new HashMap<>();
                updates.put("name", name);
                updates.put("lastUpdated", System.currentTimeMillis());
                updates.put("deviceId", deviceId);
                updates.put("loggedOutElsewhere", false);

                UserHelper.saveUserProfile(existingId, updates, new UserHelper.OnComplete() {
                    @Override
                    public void onFinished() {
                        saveLocalAndFinish(existingId, name, deviceId);
                    }
                    @Override public void onFailed(String error) {
                        binding.btnWearVerify.setEnabled(true);
                        binding.btnWearVerify.setText("Verify OTP");
                        Toast.makeText(WearOnboardingActivity.this, "Sync Error: " + error, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override public void onNotFound() { createStandaloneAccount(name, phone); }
            @Override public void onError(String error) {
                binding.btnWearVerify.setEnabled(true);
                binding.btnWearVerify.setText("Verify OTP");
                Toast.makeText(WearOnboardingActivity.this, "Error: " + error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void saveLocalAndFinish(String myId, String name, String deviceId) {
        getSharedPreferences("app", MODE_PRIVATE).edit()
            .putString("uid", myId).putString("user_id", myId).putString("user_name", name)
            .putString("device_id", deviceId).putBoolean("profile_complete", true).putBoolean("setup_done", true).apply();
        Toast.makeText(this, "Account Active!", Toast.LENGTH_SHORT).show();
        Intent intent = new Intent(this, WearHomeActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void createStandaloneAccount(String name, String phone) {
        String deviceId = android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        long min = 1_000_000_000L, max = 9_999_999_999L;
        String myId = "WA_" + (min + (long)(Math.random() * (max - min)));
        HashMap<String, Object> user = new HashMap<>();
        user.put("name", name); user.put("userId", myId); user.put("phone", phone);
        user.put("type", "wear"); user.put("deviceId", deviceId); user.put("trackingEnabled", true);
        user.put("privacy", "friends"); user.put("lastUpdated", System.currentTimeMillis());
        
        if (mAuth.getCurrentUser() != null) {
            user.put("authUid", mAuth.getCurrentUser().getUid());
        }

        UserHelper.saveUserProfile(myId, user, new UserHelper.OnComplete() {
            @Override
            public void onFinished() {
                if (isFinishing()) return;
                saveLocalAndFinish(myId, name, deviceId);
            }
            @Override public void onFailed(String error) {
                binding.btnWearVerify.setEnabled(true);
                binding.btnWearVerify.setText("Verify OTP");
                Toast.makeText(WearOnboardingActivity.this, "Error: " + error, Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override public void onBackPressed() { super.onBackPressed(); finishAffinity(); }
}
