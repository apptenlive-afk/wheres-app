package com.plestar.wheresapp;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import androidx.fragment.app.Fragment;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageReference;
import com.plestar.wheresapp.common.UserHelper;
import com.plestar.wheresapp.databinding.FragmentProfileBinding;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;

public class ProfileFragment extends Fragment {

    private FragmentProfileBinding binding;
    private DatabaseReference profileRef;
    private StorageReference storageRef;
    private String myId;
    private Uri selectedImageUri;
    private DatabaseReference usersRef;
    private FirebaseDatabase databaseReference;

    private boolean isDirty = false;
    private boolean ignoreChanges = false;
    private String currentImageUrl;

    private final ActivityResultLauncher<Intent> imagePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Uri sourceUri = result.getData().getData();
                    if (sourceUri != null) {
                        startCrop(sourceUri);
                    }
                }
            }
    );

    private final ActivityResultLauncher<Intent> cropImageLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    selectedImageUri = com.yalantis.ucrop.UCrop.getOutput(result.getData());
                    if (selectedImageUri != null) {
                        binding.imgProfile.setImageURI(selectedImageUri);
                        markDirty();
                    }
                } else if (result.getResultCode() == com.yalantis.ucrop.UCrop.RESULT_ERROR) {
                    Throwable cropError = com.yalantis.ucrop.UCrop.getError(result.getData());
                    Toast.makeText(getContext(), "Crop error: " + cropError.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
    );

    private final ActivityResultLauncher<String[]> phonePermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean granted = result.getOrDefault(android.Manifest.permission.READ_PHONE_NUMBERS, false) ||
                        result.getOrDefault(android.Manifest.permission.READ_PHONE_STATE, false);

                if (granted) {
                    getPhoneFromSIM();
                } else {
                    if (getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(false);
                    }
                    Toast.makeText(getContext(), "Permission denied. Cannot add phone number.", Toast.LENGTH_LONG).show();
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);

        binding.etPhone.setFocusable(false);
        binding.etPhone.setClickable(true);

        myId = requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE).getString("user_id", "");
        binding.etUserId.setText(myId);

        databaseReference = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL);
        profileRef = databaseReference.getReference("users").child(myId);
        usersRef = databaseReference.getReference("users");
        storageRef = FirebaseStorage.getInstance().getReference("profile_pics").child(myId + ".jpg");

        loadProfileData();

        setupListeners();
        checkProfileTutorial();

        binding.btnEditPic.setOnClickListener(v -> showPhotoOptions());
        binding.profileCard.setOnClickListener(v -> showPhotoOptions());

        binding.btnSaveProfile.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(true);
            }
            if (selectedImageUri != null) {
                if (FirebaseAuth.getInstance().getCurrentUser() == null) {
                    FirebaseAuth.getInstance().signInAnonymously().addOnSuccessListener(authResult -> {
                        uploadImageAndSaveProfile();
                    });
                } else {
                    uploadImageAndSaveProfile();
                }
            } else {
                saveProfileData(null);
            }
        });

        binding.btnLogout.setOnClickListener(v -> showLogoutDialog());
        binding.btnDeleteAccount.setOnClickListener(v -> showDeleteAccountDialog());

        binding.tilPhoneNo.setEndIconOnClickListener(v -> {
            String userId = binding.etUserId.getText().toString();
            if (!userId.isEmpty()) {
                ClipboardManager clipboard = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = ClipData.newPlainText("User ID", userId);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(clip);
                    Toast.makeText(getContext(), "User ID copied to clipboard", Toast.LENGTH_SHORT).show();
                }
                String name = (binding.etName.getText().toString().isEmpty() ? "User" : binding.etName.getText().toString());
                String phone = binding.etPhone.getText().toString().trim();
                
                String shareMessage = "Hey! Add me on WheresApp.\n\n" +
                        "Name: " + name + "\n" +
                        "WheresApp ID: " + (phone.isEmpty() ? userId : phone) + "\n\n" +
                        "Download the app here to stay connected:\n" +
                        "https://play.google.com/store/apps/details?id=com.plestar.wheresapp";

                Intent shareIntent = new Intent(Intent.ACTION_SEND);
                shareIntent.setType("text/plain");
                shareIntent.putExtra(Intent.EXTRA_SUBJECT, "My WheresApp ID");
                shareIntent.putExtra(Intent.EXTRA_TEXT, shareMessage);

                startActivity(Intent.createChooser(shareIntent, "Share WheresApp ID via"));
            }
        });

        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (isDirty) {
                    showUnsavedChangesDialog(() -> {
                        setEnabled(false);
                        requireActivity().onBackPressed();
                    });
                } else {
                    setEnabled(false);
                    requireActivity().onBackPressed();
                }
            }
        });

        binding.etPhone.setOnClickListener(v -> {
            boolean hasNumbersPerm = ContextCompat.checkSelfPermission(requireContext(), android.Manifest.permission.READ_PHONE_NUMBERS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            boolean hasStatePerm = ContextCompat.checkSelfPermission(requireContext(), android.Manifest.permission.READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (hasNumbersPerm || hasStatePerm) {
                if (getActivity() instanceof HomeActivity) {
                    ((HomeActivity) getActivity()).setGlobalLoading(true);
                }
                getPhoneFromSIM();
            } else {
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                        .setTitle("Identity Verification")
                        .setMessage("To protect your account from spoofing, WheresApp verifies your identity using your physical SIM card.\n\nIn the next step, please tap 'Allow' to let the app securely read your verified phone number.")
                        .setPositiveButton("Continue", (dialog, which) -> {
                            if (getActivity() instanceof HomeActivity) {
                                ((HomeActivity) getActivity()).setGlobalLoading(true);
                            }
                            phonePermissionLauncher.launch(new String[]{
                                    android.Manifest.permission.READ_PHONE_NUMBERS,
                                    android.Manifest.permission.READ_PHONE_STATE
                            });
                        })
                        .setNegativeButton("Not Now", (dialog, which) -> {
                            Toast.makeText(getContext(), "Verification cancelled. Cannot add phone number.", Toast.LENGTH_LONG).show();
                        })
                        .show();
            }
        });

        return binding.getRoot();
    }

    @android.annotation.SuppressLint("HardwareIds")
    private void getPhoneFromSIM() {
        try {
            Context context = requireContext();
            SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);

            if (androidx.core.app.ActivityCompat.checkSelfPermission(context, android.Manifest.permission.READ_PHONE_NUMBERS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return;
            }

            List<SubscriptionInfo> subs = sm.getActiveSubscriptionInfoList();
            String phoneNumber = null;

            if (subs != null && !subs.isEmpty()) {
                int subId = subs.get(0).getSubscriptionId();

                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    phoneNumber = sm.getPhoneNumber(subId);
                } else {
                    TelephonyManager tm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
                    phoneNumber = tm.getLine1Number();

                    if (phoneNumber == null || phoneNumber.isEmpty()) {
                        phoneNumber = subs.get(0).getNumber();
                    }
                }
            }

            if (phoneNumber != null && !phoneNumber.isEmpty()) {
                phoneNumber = phoneNumber.replace(" ", "").replace("-", "");
                binding.etPhone.setText(phoneNumber);
                Toast.makeText(context, "SIM Verified: " + phoneNumber, Toast.LENGTH_SHORT).show();
                markDirty();
            } else {
                showHardwareErrorDialog();
            }

        } catch (Exception e) {
            Log.e("SIM_ERROR", "Error fetching number", e);
        } finally {
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
        }
    }

    private void showHardwareErrorDialog() {
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Hardware Limitation")
                .setMessage("Your SIM card does not store its phone number on the chip. This is a limitation of your mobile carrier.\n\nVerification cannot proceed automatically.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void loadProfileData() {
        if (getActivity() instanceof HomeActivity) {
            ((HomeActivity) getActivity()).setGlobalLoading(true);
        }
        ignoreChanges = true;
        profileRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (snapshot.exists()) {
                    if (isAdded()) {
                        String name = snapshot.child("name").getValue(String.class);
                        String phone = snapshot.child("phone").getValue(String.class);
                        currentImageUrl = snapshot.child("profilePic").getValue(String.class);
                        String vehicleNum = snapshot.child("vehicleNumber").getValue(String.class);
                        binding.etName.setText(name);
                        binding.etPhone.setText(phone);
                        binding.etVehicleNumber.setText(vehicleNum);

                        if (getContext() != null && currentImageUrl != null && !currentImageUrl.isEmpty()) {
                            com.bumptech.glide.Glide.with(requireContext())
                                    .load(currentImageUrl)
                                    .placeholder(R.drawable.user)
                                    .error(R.drawable.user)
                                    .circleCrop()
                                    .into(binding.imgProfile);
                        }
                        if (getActivity() instanceof HomeActivity) {
                            ((HomeActivity) getActivity()).setGlobalLoading(false);
                        }
                        ignoreChanges = false;
                        isDirty = false;
                    }
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                if (isAdded()) {
                    if (getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(false);
                    }
                    Toast.makeText(getContext(), "Failed to load profile", Toast.LENGTH_SHORT).show();
                    ignoreChanges = false;
                }
            }
        });
    }

    private void setupListeners() {
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { markDirty(); }
            @Override public void afterTextChanged(android.text.Editable s) {}
        };
        binding.etName.addTextChangedListener(watcher);
        binding.etVehicleNumber.addTextChangedListener(watcher);
    }

    private void showPhotoOptions() {
        com.google.android.material.bottomsheet.BottomSheetDialog bottomSheet = new com.google.android.material.bottomsheet.BottomSheetDialog(requireContext());
        View view = getLayoutInflater().inflate(R.layout.bottom_sheet_photo_options, null);
        
        boolean hasPhoto = (selectedImageUri != null) || (currentImageUrl != null && !currentImageUrl.isEmpty());
        view.findViewById(R.id.btnRemovePhoto).setVisibility(hasPhoto ? View.VISIBLE : View.GONE);

        view.findViewById(R.id.btnNewPhoto).setOnClickListener(v -> {
            bottomSheet.dismiss();
            Intent intent = new Intent(Intent.ACTION_PICK, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            imagePickerLauncher.launch(intent);
        });

        view.findViewById(R.id.btnRemovePhoto).setOnClickListener(v -> {
            bottomSheet.dismiss();
            removeProfilePhoto();
        });

        bottomSheet.setContentView(view);
        bottomSheet.show();
    }

    private void startCrop(@NonNull Uri uri) {
        String destinationFileName = "cropped_profile_" + myId + ".jpg";
        com.yalantis.ucrop.UCrop.Options options = new com.yalantis.ucrop.UCrop.Options();
        options.setCircleDimmedLayer(true);
        options.setShowCropFrame(false);
        options.setShowCropGrid(false);
        options.setToolbarColor(Color.WHITE);
        options.setStatusBarColor(Color.WHITE);
        options.setToolbarWidgetColor(Color.BLACK);
        options.setActiveControlsWidgetColor(ContextCompat.getColor(requireContext(), R.color.primary_green));
        options.setToolbarTitle("Crop Your Photo");
        options.setCompressionFormat(Bitmap.CompressFormat.JPEG);
        options.setCompressionQuality(80);

        Uri destinationUri = Uri.fromFile(new java.io.File(requireContext().getCacheDir(), destinationFileName));

        Intent cropIntent = com.yalantis.ucrop.UCrop.of(uri, destinationUri)
                .withAspectRatio(1, 1)
                .withMaxResultSize(800, 800)
                .withOptions(options)
                .getIntent(requireContext());
        
        cropImageLauncher.launch(cropIntent);
    }

    private void removeProfilePhoto() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Remove Photo")
                .setMessage("Are you sure you want to remove your profile photo?")
                .setPositiveButton("Remove", (dialog, which) -> {
                    if (getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(true);
                    }
                    // Clear locally
                    selectedImageUri = null;
                    currentImageUrl = "";
                    binding.imgProfile.setImageResource(R.drawable.user);
                    
                    // Clear in DB
                    HashMap<String, Object> clearMap = new HashMap<>();
                    clearMap.put("profilePic", "");
                    profileRef.updateChildren(clearMap).addOnCompleteListener(task -> {
                        if (getActivity() instanceof HomeActivity) {
                            ((HomeActivity) getActivity()).setGlobalLoading(false);
                        }
                        if (task.isSuccessful()) {
                            Toast.makeText(getContext(), "Profile photo removed", Toast.LENGTH_SHORT).show();
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void markDirty() {
        if (!ignoreChanges) {
            isDirty = true;
        }
    }

    public void checkUnsavedChanges(Runnable onReadyToNavigate) {
        if (isDirty) {
            showUnsavedChangesDialog(onReadyToNavigate);
        } else {
            onReadyToNavigate.run();
        }
    }

    private void showUnsavedChangesDialog(Runnable onConfirm) {
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Unsaved Changes")
                .setMessage("You have unsaved changes. Do you want to save them before leaving?")
                .setPositiveButton("Save", (dialog, which) -> {
                    saveProfileData(null, onConfirm);
                })
                .setNegativeButton("Discard", (dialog, which) -> {
                    isDirty = false;
                    onConfirm.run();
                })
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void uploadImageAndSaveProfile() {
        if (myId == null || myId.isEmpty()) {
            Toast.makeText(getContext(), "Error: User ID not found", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Bitmap originalBitmap;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                originalBitmap = android.graphics.ImageDecoder.decodeBitmap(
                        android.graphics.ImageDecoder.createSource(requireActivity().getContentResolver(), selectedImageUri)
                );
            } else {
                android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
                options.inJustDecodeBounds = true;

                java.io.InputStream input = requireActivity().getContentResolver().openInputStream(selectedImageUri);
                android.graphics.BitmapFactory.decodeStream(input, null, options);
                if (input != null) input.close();

                options.inSampleSize = calculateInSampleSize(options, 800, 800);
                options.inJustDecodeBounds = false;

                input = requireActivity().getContentResolver().openInputStream(selectedImageUri);
                originalBitmap = android.graphics.BitmapFactory.decodeStream(input, null, options);
                if (input != null) input.close();
            }
            if (originalBitmap == null) {
                throw new IOException("Failed to decode bitmap");
            }
            Bitmap scaledBitmap = resizeBitmap(originalBitmap, 800, 800);
            if (scaledBitmap != originalBitmap) {
                originalBitmap.recycle();
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 75, baos);
            byte[] data = baos.toByteArray();
            scaledBitmap.recycle();
            com.google.firebase.storage.StorageMetadata metadata = new com.google.firebase.storage.StorageMetadata.Builder()
                    .setContentType("image/jpeg")
                    .build();

            storageRef.putBytes(data, metadata).addOnSuccessListener(taskSnapshot -> {
                storageRef.getDownloadUrl().addOnSuccessListener(uri -> {
                    saveProfileData(uri.toString());
                });
            }).addOnFailureListener(e -> {
                if (isAdded() && getActivity() instanceof HomeActivity) {
                    ((HomeActivity) getActivity()).setGlobalLoading(false);
                }
                Toast.makeText(getContext(), "Upload failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            });

        } catch (IOException e) {
            e.printStackTrace();
            if (isAdded() && getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
            Toast.makeText(getContext(), "Error processing image", Toast.LENGTH_SHORT).show();
        }
    }

    private void showLogoutDialog() {
        LogoutHelper.showLogoutDialog(requireActivity());
    }

    private void showDeleteAccountDialog() {
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle("Permanently Delete Account")
                .setMessage("This will permanently remove your location history, friends list, and profile from WheresApp. This action cannot be undone.\n\nAre you sure you want to proceed?")
                .setPositiveButton("Delete Permanently", (dialog, which) -> {
                    if (getActivity() instanceof HomeActivity) {
                        ((HomeActivity) getActivity()).setGlobalLoading(true);
                    }
                    UserHelper.deleteUserCompletely(myId);
                    // Give Firebase a moment to process the deletion then logout
                    binding.getRoot().postDelayed(() -> {
                        if (isAdded()) {
                            if (getActivity() instanceof HomeActivity) {
                                ((HomeActivity) getActivity()).setGlobalLoading(false);
                            }
                            LogoutHelper.performLogout(requireActivity());
                        }
                    }, 2000);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int calculateInSampleSize(android.graphics.BitmapFactory.Options options, int reqWidth, int reqHeight) {
        final int height = options.outHeight;
        final int width = options.outWidth;
        int inSampleSize = 1;

        if (height > reqHeight || width > reqWidth) {
            final int halfHeight = height / 2;
            final int halfWidth = width / 2;

            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return inSampleSize;
    }

    private Bitmap resizeBitmap(Bitmap source, int maxWidth, int maxHeight) {
        float ratioW = (float) maxWidth / source.getWidth();
        float ratioH = (float) maxHeight / source.getHeight();
        float ratio = Math.min(ratioW, ratioH);
        int newW = (int) (source.getWidth() * ratio);
        int newH = (int) (source.getHeight() * ratio);
        return Bitmap.createScaledBitmap(source, newW, newH, true);
    }

    private void saveProfileData(@Nullable String imageUrl) {
        saveProfileData(imageUrl, null);
    }

    private void saveProfileData(@Nullable String imageUrl, @Nullable Runnable onCompleteCallback) {
        if (imageUrl == null && getActivity() instanceof HomeActivity) {
            ((HomeActivity) getActivity()).setGlobalLoading(true);
        }
        String name = binding.etName.getText().toString().trim();
        String phone = binding.etPhone.getText().toString().trim();
        String vehicleNumber = binding.etVehicleNumber.getText().toString().trim().toUpperCase();

        if (name.isEmpty()) {
            binding.etName.setError("Name is required");
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
            return;
        }

        if (!vehicleNumber.isEmpty() && vehicleNumber.length() < 3) {
            binding.etVehicleNumber.setError("Please enter a valid vehicle number");
            if (getActivity() instanceof HomeActivity) {
                ((HomeActivity) getActivity()).setGlobalLoading(false);
            }
            return;
        }

        HashMap<String, Object> update = new HashMap<>();
        update.put("name", name);
        update.put("phone", phone);
        update.put("vehicleNumber", vehicleNumber);
        update.put("lastUpdated", System.currentTimeMillis());
        if (imageUrl != null) {
            update.put("profilePic", imageUrl);
        }
        UserHelper.saveUserProfile(myId, update, new UserHelper.OnComplete() {
            @Override
            public void onFinished() {
                isDirty = false;
                if (isAdded() && getActivity() instanceof HomeActivity) {
                    ((HomeActivity) getActivity()).setGlobalLoading(false);
                    Toast.makeText(getContext(), "Profile updated and synced", Toast.LENGTH_SHORT).show();
                }
                if (onCompleteCallback != null) onCompleteCallback.run();
            }

            @Override
            public void onFailed(String error) {
                if (isAdded() && getActivity() instanceof HomeActivity) {
                    ((HomeActivity) getActivity()).setGlobalLoading(false);
                    Toast.makeText(getContext(), "Save failed: " + error, Toast.LENGTH_LONG).show();
                }
                if (onCompleteCallback != null) onCompleteCallback.run();
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }

    private TutorialHelper tutorialHelper;

    private void checkProfileTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("profile_main_tour")) return;

        tutorialHelper.showStep(binding.profileCard, "Profile Photo",
                "Personalize your account by adding a photo. Tap here to select and crop your profile image professionally.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showIdStep(); }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("profile_main_tour");
                    }
                });
    }

    private void showIdStep() {
        tutorialHelper.showStep(binding.tilPhoneNo, "Your WheresApp ID",
                "This is your unique ID. Tap the copy icon to share it with family members so they can add you and see your live updates.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("profile_main_tour");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("profile_main_tour");
                    }
                });
    }
}
