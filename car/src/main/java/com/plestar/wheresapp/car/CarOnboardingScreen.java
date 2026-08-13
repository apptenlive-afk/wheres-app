package com.plestar.wheresapp.car;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.InputCallback;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.model.signin.InputSignInMethod;
import androidx.car.app.model.signin.SignInTemplate;
import com.google.firebase.FirebaseException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.PhoneAuthCredential;
import com.google.firebase.auth.PhoneAuthOptions;
import com.google.firebase.auth.PhoneAuthProvider;
import com.google.firebase.database.FirebaseDatabase;
import com.plestar.wheresapp.common.BuildConfig;
import com.plestar.wheresapp.common.CountryHelper;
import com.plestar.wheresapp.common.UserHelper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class CarOnboardingScreen extends Screen {
    private String mName = "";
    private String mPhone = "";
    private boolean mIsLoading = false;
    private boolean mIsVerifying = false;
    private String mError = null;

    private String mVerificationId;
    private PhoneAuthProvider.ForceResendingToken mResendToken;

    public CarOnboardingScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    private final PhoneAuthProvider.OnVerificationStateChangedCallbacks mCallbacks = new PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
        @Override
        public void onVerificationCompleted(@NonNull PhoneAuthCredential credential) {
            String code = credential.getSmsCode();
            if (code != null) {
                // In Car App, we sign in directly if code is retrieved
                signInWithPhoneAuthCredential(credential);
            } else {
                // Instant verification (no SMS code needed).
                signInWithPhoneAuthCredential(credential);
            }
        }

        @Override
        public void onVerificationFailed(@NonNull FirebaseException e) {
            mIsLoading = false;
            mError = "Verification failed: " + e.getLocalizedMessage();
            invalidate();
        }

        @Override
        public void onCodeSent(@NonNull String verId, @NonNull PhoneAuthProvider.ForceResendingToken token) {
            mVerificationId = verId;
            mResendToken = token;
            mIsLoading = false;
            getScreenManager().push(new OTPInputScreen(getCarContext()));
        }
    };

    private void startPhoneVerification(String phoneNumber) {
        mIsLoading = true;
        mError = null;
        invalidate();

        android.app.Activity activity = CarApplication.getCurrentActivity();
        if (activity == null) {
            mIsLoading = false;
            mError = "Unable to start verification: Activity not found.";
            invalidate();
            return;
        }

        PhoneAuthOptions options = PhoneAuthOptions.newBuilder(FirebaseAuth.getInstance())
                .setPhoneNumber(phoneNumber)
                .setTimeout(60L, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(mCallbacks)
                .build();
        PhoneAuthProvider.verifyPhoneNumber(options);
    }

    private void signInWithPhoneAuthCredential(PhoneAuthCredential credential) {
        if (mIsVerifying) return;
        mIsVerifying = true;
        mIsLoading = true;
        invalidate();
        FirebaseAuth.getInstance().signInWithCredential(credential)
                .addOnCompleteListener(task -> {
                    mIsVerifying = false;
                    if (task.isSuccessful()) {
                        createAccount();
                    } else {
                        mIsLoading = false;
                        mError = "Sign in failed: " + (task.getException() != null ? task.getException().getMessage() : "Unknown error");
                        invalidate();
                    }
                });
    }

    private boolean hasForegroundPermissions() {
        boolean hasFine = getCarContext().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasNotification = true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasNotification = getCarContext().checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        }
        return hasFine && hasNotification;
    }

    private boolean hasBackgroundPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return getCarContext().checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        if (!hasForegroundPermissions()) {
            return new MessageTemplate.Builder("To enable live tracking, WheresApp needs location access and notifications. Please ensure your car is in Park (P) to continue.")
                    .setTitle("Setup Permissions")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Grant Permissions")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                List<String> permissions = new ArrayList<>();
                                permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
                                permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissions.add(Manifest.permission.POST_NOTIFICATIONS);
                                }
                                getCarContext().requestPermissions(permissions, (granted, rejected) -> {
                                    invalidate();
                                });
                            }))
                            .build())
                    .build();
        }

        if (!hasBackgroundPermission()) {
            return new MessageTemplate.Builder("To keep tracking even when you switch apps, please set location access to 'Allow all the time' in the next screen.")
                    .setTitle("Background Location")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Grant Always")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                List<String> permissions = new ArrayList<>();
                                permissions.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
                                getCarContext().requestPermissions(permissions, (granted, rejected) -> {
                                    invalidate();
                                });
                            }))
                            .build())
                    .build();
        }

        if (mIsLoading) {
            return new MessageTemplate.Builder("Creating your car profile...")
                    .setLoading(true)
                    .setHeaderAction(Action.APP_ICON)
                    .build();
        }

        // --- Proper Wizard UI using PaneTemplate ---
        androidx.car.app.model.Pane.Builder paneBuilder = new androidx.car.app.model.Pane.Builder();
        
        if (mName.isEmpty()) {
            paneBuilder.addRow(new Row.Builder()
                    .setTitle("Welcome to WheresApp")
                    .addText("Let's start by giving this car a name so you can identify it on your phone.")
                    .build());
            
            paneBuilder.addAction(new Action.Builder()
                    .setTitle("Set Car Name")
                    .setBackgroundColor(androidx.car.app.model.CarColor.GREEN)
                    .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                        getScreenManager().push(new NameInputScreen(getCarContext()));
                    }))
                    .build());
        } else if (mPhone.isEmpty()) {
            paneBuilder.addRow(new Row.Builder()
                    .setTitle("Account Security")
                    .addText("Add your phone number to sync this car with your mobile account.")
                    .build());

            paneBuilder.addAction(new Action.Builder()
                    .setTitle("Add Phone Number")
                    .setBackgroundColor(androidx.car.app.model.CarColor.GREEN)
                    .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                        getScreenManager().push(new PhoneInputScreen(getCarContext()));
                    }))
                    .build());
            
            paneBuilder.addAction(new Action.Builder()
                    .setTitle("Change Name")
                    .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                        getScreenManager().push(new NameInputScreen(getCarContext()));
                    }))
                    .build());
        } else {
            paneBuilder.addRow(new Row.Builder()
                    .setTitle("Ready to Sync")
                    .addText("Car: " + mName + " | " + mPhone)
                    .build());

            paneBuilder.addAction(new Action.Builder()
                    .setTitle("Edit Details")
                    .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                        mPhone = ""; // Reset to re-trigger wizard flow
                        invalidate();
                    }))
                    .build());

            paneBuilder.addAction(new Action.Builder()
                    .setTitle("Create Profile & Get ID")
                    .setBackgroundColor(androidx.car.app.model.CarColor.GREEN)
                    .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                        startPhoneVerification(mPhone);
                    }))
                    .build());
        }

        if (mError != null) {
            paneBuilder.addRow(new Row.Builder()
                    .setTitle("Something went wrong")
                    .addText(mError)
                    .build());
        }

        return new androidx.car.app.model.PaneTemplate.Builder(paneBuilder.build())
                .setTitle("Car Setup")
                .setHeaderAction(Action.APP_ICON)
                .build();
    }

    private void createAccount() {
        if (mName.trim().isEmpty() || mPhone.trim().isEmpty()) return;

        mIsLoading = true;
        invalidate();

        UserHelper.findAndCleanupAccounts(mPhone, "car", new UserHelper.OnAccountFound() {
            @Override
            public void onFound(String existingId, Map<String, Object> data) {
                String deviceId = android.provider.Settings.Secure.getString(getCarContext().getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
                Map<String, Object> updates = new HashMap<>();
                updates.put("name", mName);
                updates.put("lastUpdated", System.currentTimeMillis());
                updates.put("deviceId", deviceId);
                updates.put("loggedOutElsewhere", false);

                UserHelper.saveUserProfile(existingId, updates, new UserHelper.OnComplete() {
                    @Override
                    public void onFinished() {
                        saveLocalAndFinish(existingId, deviceId);
                    }
                    @Override public void onFailed(String error) {
                        mIsLoading = false;
                        mError = "Sync Error: " + error;
                        invalidate();
                    }
                });
            }

            @Override
            public void onNotFound() {
                createNewCarAccount();
            }

            @Override
            public void onError(String error) {
                mIsLoading = false;
                mError = "Search Error: " + error;
                invalidate();
            }
        });
    }

    private void saveLocalAndFinish(String myId, String deviceId) {
        getCarContext().getSharedPreferences("car_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("uid", myId)
                .putString("device_id", deviceId)
                .putBoolean("setup_done", true)
                .apply();

        getScreenManager().push(new CarTutorialScreen(getCarContext()));
        getScreenManager().remove(CarOnboardingScreen.this);
    }

    private void createNewCarAccount() {
        String deviceId = android.provider.Settings.Secure.getString(getCarContext().getContentResolver(), android.provider.Settings.Secure.ANDROID_ID);
        long min = 1_000_000_000L, max = 9_999_999_999L;
        String myId = "WA_" + (min + (long)(Math.random() * (max - min)));

        HashMap<String, Object> user = new HashMap<>();
        user.put("name", mName);
        user.put("userId", myId);
        user.put("phone", mPhone);
        user.put("deviceId", deviceId);
        user.put("trackingEnabled", true);
        user.put("privacy", "friends");
        user.put("type", "car");
        user.put("lastUpdated", System.currentTimeMillis());
        
        if (FirebaseAuth.getInstance().getCurrentUser() != null) {
            user.put("authUid", FirebaseAuth.getInstance().getCurrentUser().getUid());
        }

        UserHelper.saveUserProfile(myId, user, new UserHelper.OnComplete() {
            @Override
            public void onFinished() {
                saveLocalAndFinish(myId, deviceId);
            }

            @Override
            public void onFailed(String error) {
                mIsLoading = false;
                mError = error;
                invalidate();
            }
        });
    }

    private class OTPInputScreen extends Screen {
        private String mOTP = "";

        public OTPInputScreen(@NonNull CarContext carContext) {
            super(carContext);
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            InputSignInMethod otpInput = new InputSignInMethod.Builder(new InputCallback() {
                @Override
                public void onInputSubmitted(@NonNull String text) {
                    mOTP = text;
                    invalidate();
                }

                @Override
                public void onInputTextChanged(@NonNull String text) {
                    mOTP = text;
                    invalidate();
                }
            })
            .setHint("Enter 6-digit OTP")
            .setDefaultValue(mOTP)
            .build();

            return new SignInTemplate.Builder(otpInput)
                    .setTitle("Verify Phone")
                    .setInstructions("We've sent a code to " + mPhone)
                    .setHeaderAction(Action.BACK)
                    .addAction(new Action.Builder()
                            .setTitle("Verify")
                            .setEnabled(mOTP.length() == 6 && !mIsVerifying)
                            .setBackgroundColor(androidx.car.app.model.CarColor.GREEN)
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                PhoneAuthCredential credential = PhoneAuthProvider.getCredential(mVerificationId, mOTP);
                                signInWithPhoneAuthCredential(credential);
                            }))
                            .build())
                    .addAction(new Action.Builder()
                            .setTitle("Resend")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                startPhoneVerification(mPhone);
                                getScreenManager().pop();
                            }))
                            .build())
                    .build();
        }
    }

    private class PhoneInputScreen extends Screen {
        private String mRawInput = "";
        private final String mDetectedCode;

        public PhoneInputScreen(@NonNull CarContext carContext) {
            super(carContext);
            mDetectedCode = CountryHelper.detectCountryCode(carContext);
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            InputSignInMethod phoneInput = new InputSignInMethod.Builder(new InputCallback() {
                @Override
                public void onInputSubmitted(@NonNull String text) {
                    mRawInput = text;
                    invalidate();
                }

                @Override
                public void onInputTextChanged(@NonNull String text) {
                    mRawInput = text;
                    invalidate();
                }
            })
            .setHint("Phone number (e.g. 1234567890)")
            .setDefaultValue(mRawInput)
            .build();

            return new SignInTemplate.Builder(phoneInput)
                    .setTitle("Link Phone Number")
                    .setInstructions("We'll automatically add " + mDetectedCode + " if needed.")
                    .setHeaderAction(Action.BACK)
                    .addAction(new Action.Builder()
                            .setTitle("Next")
                            .setEnabled(!mRawInput.trim().isEmpty())
                            .setBackgroundColor(androidx.car.app.model.CarColor.GREEN)
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                mPhone = CountryHelper.formatPhoneNumber(mRawInput, mDetectedCode);
                                getScreenManager().pop();
                            }))
                            .build())
                    .build();
        }
    }

    private class NameInputScreen extends Screen {
        public NameInputScreen(@NonNull CarContext carContext) {
            super(carContext);
        }

        @NonNull
        @Override
        public Template onGetTemplate() {
            InputSignInMethod nameInput = new InputSignInMethod.Builder(new InputCallback() {
                @Override
                public void onInputSubmitted(@NonNull String text) {
                    mName = text;
                    invalidate();
                }

                @Override
                public void onInputTextChanged(@NonNull String text) {
                    mName = text;
                    invalidate();
                }
            })
            .setHint("Enter car name")
            .setDefaultValue(mName)
            .build();

            return new SignInTemplate.Builder(nameInput)
                    .setTitle("Name Your Car")
                    .setInstructions("This name will show up on your mobile app map.")
                    .setHeaderAction(Action.BACK)
                    .addAction(new Action.Builder()
                            .setTitle("Next")
                            .setEnabled(!mName.trim().isEmpty())
                            .setBackgroundColor(androidx.car.app.model.CarColor.GREEN)
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                // The value is already updated via InputCallback if needed, 
                                // but we ensure it's captured here too.
                                getScreenManager().pop();
                            }))
                            .build())
                    .build();
        }
    }
}
