package com.plestar.wheresapp.car;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.os.Build;
import android.provider.Settings;
import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Template;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import java.util.ArrayList;
import java.util.List;

public class CarTutorialScreen extends Screen {
    private int mStep = 0;

    public CarTutorialScreen(@NonNull CarContext carContext) {
        super(carContext);
    }

    private boolean hasLocationPermission() {
        boolean hasFine = getCarContext().checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean hasCoarse = getCarContext().checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            boolean hasBackground = getCarContext().checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
            return (hasFine || hasCoarse) && hasBackground;
        }
        return hasFine || hasCoarse;
    }

    private boolean isLocationEnabled() {
        LocationManager lm = (LocationManager) getCarContext().getSystemService(Context.LOCATION_SERVICE);
        try {
            return lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (Exception e) {
            return false;
        }
    }

    @NonNull
    @Override
    public Template onGetTemplate() {
        if (!hasLocationPermission()) {
            return new MessageTemplate.Builder("Permission required for setup.")
                    .setTitle("Permission Required")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Grant")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                List<String> permissions = new ArrayList<>();
                                permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
                                permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    permissions.add(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
                                }
                                getCarContext().requestPermissions(permissions, (granted, rejected) -> invalidate());
                            }))
                            .build())
                    .build();
        }

        if (!isLocationEnabled()) {
            return new MessageTemplate.Builder("Location is off. Please turn it on to continue setup.")
                    .setTitle("Location Disabled")
                    .setHeaderAction(Action.APP_ICON)
                    .addAction(new Action.Builder()
                            .setTitle("Turn On GPS")
                            .setOnClickListener(ParkedOnlyOnClickListener.create(() -> {
                                getCarContext().startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            }))
                            .build())
                    .build();
        }

        String title, message, buttonText;

        switch (mStep) {
            case 0:
                title = "Your Car ID";
                message = "Your car has a unique ID. Share this ID with your mobile phone to start tracking.";
                buttonText = "Next";
                break;
            case 1:
                title = "Link with Mobile";
                message = "Open WheresApp on your phone, go to 'Add Friend', and enter your Car's ID.";
                buttonText = "Next";
                break;
            default:
                title = "Safety First";
                message = "Tracking will run in the background. Please drive safely and focus on the road.";
                buttonText = "Start Tracking";
                break;
        }

        return new MessageTemplate.Builder(message)
                .setTitle(title)
                .setHeaderAction(Action.BACK)
                .addAction(new Action.Builder()
                        .setTitle(buttonText)
                        .setOnClickListener(ParkedOnlyOnClickListener.create(this::onNext))
                        .build())
                .build();
    }

    private void onNext() {
        if (mStep < 2) {
            mStep++;
            invalidate();
        } else {
            getCarContext().getSharedPreferences("car_prefs", CarContext.MODE_PRIVATE)
                    .edit().putBoolean("tutorial_done", true).apply();
            getScreenManager().push(new MainCarScreen(getCarContext()));
            getScreenManager().remove(this);
        }
    }
}
