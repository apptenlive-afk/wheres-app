package com.plestar.wheresapp;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.plestar.wheresapp.databinding.PrivacyFragmentBinding;

public class PrivacyFragment extends Fragment {

    private PrivacyFragmentBinding binding;
    private DatabaseReference userRef;
    private String userId;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = PrivacyFragmentBinding.inflate(inflater, container, false);

        userId = requireActivity()
                .getSharedPreferences("app", Context.MODE_PRIVATE)
                .getString("user_id", "");

        userRef = FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL)
                .getReference("users")
                .child(userId);

        loadCurrentPrivacy();

        binding.switchTracking.setOnCheckedChangeListener((buttonView, isChecked) -> {
            userRef.child("trackingEnabled").setValue(isChecked);
            requireActivity().getSharedPreferences("app", Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean("tracking_enabled_cache", isChecked)
                    .apply();
            binding.privacyGroup.setAlpha(isChecked ? 1.0f : 0.5f);
            for (int i = 0; i < binding.privacyGroup.getChildCount(); i++) {
                binding.privacyGroup.getChildAt(i).setEnabled(isChecked);
            }
            Intent serviceIntent = new Intent(requireContext(), LocationService.class);
            if (isChecked) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    requireContext().startForegroundService(serviceIntent);
                } else {
                    requireContext().startService(serviceIntent);
                }
            } else {
                requireContext().stopService(serviceIntent);
                if (userId != null) {
                    userRef.child("lastUpdated").setValue(0L);
                }
            }
        });

        userRef.child("trackingEnabled").get().addOnSuccessListener(snapshot -> {
            boolean isEnabled = true;
            if (snapshot.exists() && snapshot.getValue() != null) {
                isEnabled = snapshot.getValue(Boolean.class);
            }
            binding.switchTracking.setChecked(isEnabled);
            binding.privacyGroup.setAlpha(isEnabled ? 1.0f : 0.5f);
            for (int i = 0; i < binding.privacyGroup.getChildCount(); i++) {
                binding.privacyGroup.getChildAt(i).setEnabled(isEnabled);
            }
        });

        binding.privacyGroup.setOnCheckedChangeListener((group, id) -> {
            String privacy = "public";
            if (id == R.id.privacyFriends) {
                privacy = "friends";
                showFriendsSelection(true);
            } else {
                showFriendsSelection(false);
            }
            userRef.child("privacy").setValue(privacy);
        });

        return binding.getRoot();
    }

    private void showFriendsSelection(boolean show) {
        if (show) {
            binding.friendsListContainer.setVisibility(View.VISIBLE);
            binding.friendsListContainer.setAlpha(0f);
            binding.friendsListContainer.animate().alpha(1f).setDuration(300).start();

            getChildFragmentManager().beginTransaction()
                    .replace(R.id.friendsListContainer, new FriendsFragment())
                    .commit();
        } else {
            binding.friendsListContainer.setVisibility(View.GONE);
        }
    }

    private void loadCurrentPrivacy() {
        userRef.child("privacy").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    binding.privacyPublic.setChecked(true);
                    return;
                }

                String privacy = snapshot.getValue(String.class);

                if ("friends".equals(privacy)) {
                    binding.privacyFriends.setChecked(true);
                    showFriendsSelection(true);
                } else {
                    binding.privacyPublic.setChecked(true);
                    showFriendsSelection(false);
                }
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {}
        });
        
        checkPrivacyTutorial();
    }

    private TutorialHelper tutorialHelper;

    private void checkPrivacyTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("privacy_main_tour")) return;

        tutorialHelper.showStep(binding.privacyFriends, "Control Your Visibility",
                "Your privacy is our priority. Choose who can see your live location and history. 'Connections Only' is recommended for maximum safety.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("privacy_main_tour");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("privacy_main_tour");
                    }
                });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (tutorialHelper != null) tutorialHelper.hide();
        binding = null;
    }
}
