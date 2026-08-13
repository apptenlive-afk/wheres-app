package com.plestar.wheresapp;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.plestar.wheresapp.databinding.FragmentAppPermissionsBinding;

public class AppPermissionsFragment extends Fragment {

    private FragmentAppPermissionsBinding binding;
    private boolean isBatterySafe = false;
    private boolean isHibernationSafe = false;
    private boolean isLocationSafe = false;
    private boolean isNotificationSafe = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        binding = FragmentAppPermissionsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        binding.toolbar.setNavigationOnClickListener(v -> requireActivity().getOnBackPressedDispatcher().onBackPressed());
        setupClickListeners();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void setupClickListeners() {
        binding.cardBattery.setOnClickListener(v -> {
            if (isBatterySafe) {
                Toast.makeText(getContext(), "Setting is optimized for safety. No action needed.", Toast.LENGTH_SHORT).show();
            } else {
                showInstructionDialog("Background Power", 
                    "To prevent your live tracking from being stopped by Android, please select 'Unrestricted' for WheresApp in the next screen.", 
                    this::openBatterySettings);
            }
        });

        binding.cardHibernation.setOnClickListener(v -> {
            if (isHibernationSafe) {
                Toast.makeText(getContext(), "Setting is optimized for safety. No action needed.", Toast.LENGTH_SHORT).show();
            } else {
                showInstructionDialog("Permission Guard", 
                    "To ensure your tracking features never stop, find the option 'Remove permissions if app is unused' and turn it OFF in the next screen.", 
                    this::openAppInfo);
            }
        });

        binding.cardLocation.setOnClickListener(v -> {
            if (isLocationSafe) {
                showInstructionDialog("Location Access", 
                    "Location is set to ALWAYS. To change this, select 'While using the app' in the permission settings.", 
                    this::openLocationSettings);
            } else {
                showInstructionDialog("Location Access", 
                    "Please select 'Allow all the time' in the permission settings. This is required so your family can see your movement even when the app is closed.", 
                    this::openLocationSettings);
            }
        });

        binding.cardNotifications.setOnClickListener(v -> {
            if (isNotificationSafe) {
                showInstructionDialog("Safety Alerts", 
                    "Notifications are ENABLED. To turn them off, toggle the switch in the next screen.", 
                    this::openNotificationSettings);
            } else {
                showInstructionDialog("Safety Alerts", 
                    "To receive safety updates when family members move, please enable notifications in the next screen.", 
                    this::openNotificationSettings);
            }
        });
    }

    private void showInstructionDialog(String title, String message, Runnable onConfirm) {
        new MaterialAlertDialogBuilder(requireContext(), R.style.CustomMaterialAlertDialog)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Open Settings", (dialog, which) -> onConfirm.run())
                .setNegativeButton("Maybe Later", null)
                .show();
    }

    private void refreshStatus() {
        if (!isAdded() || getContext() == null) return;
        Context context = requireContext();
        boolean allGood = true;

        // 1. Battery Optimization
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        isBatterySafe = pm != null && pm.isIgnoringBatteryOptimizations(context.getPackageName());
        if (isBatterySafe) {
            binding.tvBatteryStatus.setText("SAFE");
            binding.tvBatteryStatus.setTextColor(Color.parseColor("#1CA960"));
        } else {
            binding.tvBatteryStatus.setText("AT RISK");
            binding.tvBatteryStatus.setTextColor(Color.RED);
            allGood = false;
        }

        // 2. Permission Hibernation (Auto-revoke)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            isHibernationSafe = context.getPackageManager().isAutoRevokeWhitelisted();
            if (isHibernationSafe) {
                binding.tvHibernationStatus.setText("PROTECTED");
                binding.tvHibernationStatus.setTextColor(Color.parseColor("#1CA960"));
            } else {
                binding.tvHibernationStatus.setText("AT RISK");
                binding.tvHibernationStatus.setTextColor(Color.RED);
                allGood = false;
            }
        } else {
            binding.cardHibernation.setVisibility(View.GONE);
            isHibernationSafe = true;
        }

        // 3. Location Access
        isLocationSafe = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (isLocationSafe) {
            binding.tvLocationStatus.setText("ALWAYS");
            binding.tvLocationStatus.setTextColor(Color.parseColor("#1CA960"));
        } else {
            boolean hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
            binding.tvLocationStatus.setText(hasFine ? "WHILE USING" : "DENIED");
            binding.tvLocationStatus.setTextColor(hasFine ? Color.parseColor("#F39C12") : Color.RED);
            allGood = false;
        }

        // 4. Notifications
        isNotificationSafe = NotificationManagerCompat.from(context).areNotificationsEnabled();
        if (isNotificationSafe) {
            binding.tvNotificationStatus.setText("ENABLED");
            binding.tvNotificationStatus.setTextColor(Color.parseColor("#1CA960"));
        } else {
            binding.tvNotificationStatus.setText("DISABLED");
            binding.tvNotificationStatus.setTextColor(Color.RED);
            allGood = false;
        }

        // Master Status
        if (allGood) {
            binding.imgSystemStatus.setImageResource(R.drawable.baseline_check_circle_24);
            binding.imgSystemStatus.setImageTintList(android.content.res.ColorStateList.valueOf(Color.parseColor("#1CA960")));
            binding.tvSystemStatus.setText("System Healthy");
            binding.tvSystemStatusSub.setText("Your tracking is running smoothly.");
        } else {
            binding.imgSystemStatus.setImageResource(R.drawable.megaphone);
            binding.imgSystemStatus.setImageTintList(android.content.res.ColorStateList.valueOf(Color.RED));
            binding.tvSystemStatus.setText("Action Required");
            binding.tvSystemStatusSub.setText("Some settings may prevent the tracker from working in the background.");
        }
    }

    private void openBatterySettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + requireContext().getPackageName()));
            startActivity(intent);
        } catch (Exception e) {
            openAppInfo();
        }
    }

    private void openAppInfo() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + requireContext().getPackageName()));
        startActivity(intent);
    }

    private void openLocationSettings() {
        openAppInfo();
    }

    private void openNotificationSettings() {
        Intent intent = new Intent();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intent.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName());
        } else {
            intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + requireContext().getPackageName()));
        }
        startActivity(intent);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
