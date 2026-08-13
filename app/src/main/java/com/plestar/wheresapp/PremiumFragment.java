package com.plestar.wheresapp;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.database.FirebaseDatabase;
import com.plestar.wheresapp.databinding.FragmentPremiumBinding;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class PremiumFragment extends Fragment {

    private FragmentPremiumBinding binding;
    private String myId;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentPremiumBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        myId = requireActivity().getSharedPreferences("app", android.content.Context.MODE_PRIVATE).getString("user_id", "");

        binding.toolbar.setNavigationOnClickListener(v -> requireActivity().getOnBackPressedDispatcher().onBackPressed());

        setupFeatureList();
        setupClickListeners();
        updateUI();

        binding.getRoot().postDelayed(() -> {
            if (isAdded()) checkMembershipTutorial();
        }, 1000);
    }

    private void checkMembershipTutorial() {
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("membership_v5_done")) return;

        tutorialHelper.showStep(binding.featHistory.getRoot(), "Interactive Safety Guide",
                "Every feature here is vital for your family's protection. Tap any benefit in this list to learn exactly why it's important and how it works.",
                false, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() { showSubscriptionStatusStep(); }
                    @Override public void onTutorialFinished() {}
                    @Override public void onSkip() { tutorialHelper.markTutorialDone("membership_v5_done"); }
                });
    }

    private void showSubscriptionStatusStep() {
        tutorialHelper.showStep(binding.tvPremiumPrice, "Manage Your Safety Pass",
                "View your current subscription plan and renewal date here. Once upgraded, your safety pass covers all features for your entire account.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("membership_v5_done");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("membership_v5_done");
                    }
                });
    }

    private TutorialHelper tutorialHelper;

    private void updateUI() {
        if (getActivity() instanceof HomeActivity) {
            HomeActivity home = (HomeActivity) getActivity();
            BillingManager bm = home.getBillingManager();
            boolean isPremium = home.isPremiumUser();

            if (bm != null) {
                String price = bm.getFormattedPrice();
                if (!"Loading...".equals(price)) {
                    binding.tvPremiumPrice.setText("Plan: " + price + "/mo");
                }
            }

            if (isPremium) {
                binding.btnUpgrade.setText("Active Subscriber");
                binding.btnUpgrade.setEnabled(false);
                binding.btnUpgrade.setAlpha(0.6f);
                fetchExpiryDate();
            } else {
                binding.btnUpgrade.setText("Unlock All Features");
                binding.btnUpgrade.setEnabled(true);
                binding.btnUpgrade.setAlpha(1.0f);
                binding.tvExpiryDate.setVisibility(View.GONE);
            }
        }
    }

    private void fetchExpiryDate() {
        FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users")
                .child(myId).child("premium_expiry").get().addOnSuccessListener(snapshot -> {
                    if (isAdded()) {
                        if (snapshot.exists()) {
                            Long expiry = snapshot.getValue(Long.class);
                            if (expiry != null) {
                                String dateStr = new SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(new Date(expiry));
                                binding.tvExpiryDate.setText("Premium Coverage until: " + dateStr);
                                binding.tvExpiryDate.setVisibility(View.VISIBLE);
                            } else {
                                binding.tvExpiryDate.setText("Managed via Google Play");
                                binding.tvExpiryDate.setVisibility(View.VISIBLE);
                            }
                        } else {
                            binding.tvExpiryDate.setText("Managed via Google Play");
                            binding.tvExpiryDate.setVisibility(View.VISIBLE);
                        }
                    }
                });
    }

    private void setupFeatureList() {
        // Row 1: Connections
        setupRow(binding.featHistory.getRoot(), R.drawable.baseline_person_24, "Connections", "5", "Unlimited",
                "Break the circle limits! Free accounts are restricted to 5 basic family templates and 2 connections in other categories. Premium unlocks unlimited tracking for your entire social and professional circle. You can also create custom role names for every family member, ensuring everyone—from uncles to close friends—is uniquely identified on your map.");

        // Row 2: Zones
        setupRow(binding.featZones.getRoot(), R.drawable.megaphone, "Zones", "5", "Unlimited",
                "Monitor every important place in your life. While free accounts are limited to 5 areas, Premium lets you create unlimited virtual boundaries for Home, Office, School, Gym, Bars, and more. Our advanced logic uses a 2-minute 'Dwell Time' to verify stays, preventing annoying false alerts and ensuring you only get notified when a family member has truly arrived or left a landmark.");

        // Row 3: History
        setupRow(binding.featFriends.getRoot(), R.drawable.location, "History", "Zones", "Advanced",
                "Go beyond simple alerts with deep 'Movement Insights'. Premium unlocks full 30-day map routes and detailed chronological timelines. You can review every path taken, see exactly how long your loved ones stayed at each stop, and check their travel speeds throughout the day. It's a complete 30-day safety diary of your family's journeys.");

        // Row 4: Alerts
        setupRow(binding.featAlerts.getRoot(), R.drawable.speed_alert, "Alerts", "Zones", "Advanced",
                "Get superior safety intelligence. In addition to standard zone alerts, Premium provides instant High-Speed Driving notifications and periodic 'Guaranteed Check-ins'. These time-interval updates keep you informed of your family's status even when they haven't moved, providing total protection whether they are on the road or stationary.");

        // Row 5: Ads
        setupRow(binding.featAds.getRoot(), R.drawable.outline_history_24, "Ad-Free", "No", "Yes",
                "Experience WheresApp at its professional best. Remove all intrusive advertisement banners and videos for a cleaner, faster, and more focused interface. In critical moments, every second counts—an ad-free experience ensures your safety feed is always distraction-free and ready when you need to monitor your loved ones.");
    }

    private void setupRow(View root, int icon, String title, String freeVal, String premVal, String explanation) {
        ((ImageView) root.findViewById(R.id.ivFeatureIcon)).setImageResource(icon);
        ((TextView) root.findViewById(R.id.tvFeatureTitle)).setText(title);
        ((TextView) root.findViewById(R.id.tvFreeValue)).setText(freeVal);
        ((TextView) root.findViewById(R.id.tvGoldValue)).setText(premVal);

        root.setOnClickListener(v -> {
            new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                    .setTitle(title)
                    .setMessage(explanation)
                    .setPositiveButton("Got it", null)
                    .show();
        });
    }

    private void setupClickListeners() {
        binding.btnUpgrade.setOnClickListener(v -> {
            if (getActivity() instanceof HomeActivity) {
                BillingManager bm = ((HomeActivity) getActivity()).getBillingManager();
                if (bm != null) {
                    bm.launchPurchaseFlow(getActivity());
                }
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
