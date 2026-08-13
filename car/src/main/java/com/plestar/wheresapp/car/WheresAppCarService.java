package com.plestar.wheresapp.car;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.car.app.CarAppService;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.validation.HostValidator;

public class WheresAppCarService extends CarAppService {
    @NonNull
    @Override
    public HostValidator createHostValidator() {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
    }

    @NonNull
    @Override
    public Session onCreateSession() {
        return new Session() {
            @NonNull
            @Override
            public Screen onCreateScreen(@NonNull Intent intent) {
                SharedPreferences prefs = getCarContext().getSharedPreferences("car_prefs", Context.MODE_PRIVATE);
                if (!prefs.getBoolean("setup_done", false)) {
                    return new CarOnboardingScreen(getCarContext());
                } else if (!prefs.getBoolean("tutorial_done", false)) {
                    return new CarTutorialScreen(getCarContext());
                }
                return new MainCarScreen(getCarContext());
            }
        };
    }
}
