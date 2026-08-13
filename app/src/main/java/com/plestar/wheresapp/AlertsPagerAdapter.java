package com.plestar.wheresapp;

import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

public class AlertsPagerAdapter extends FragmentStateAdapter {
    private final Bundle arguments;

    public AlertsPagerAdapter(@NonNull Fragment fragment, Bundle args) {
        super(fragment);
        this.arguments = args;
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        Fragment f;
        if (position == 0) {
            f = new AlertSettingFragment();
        } else {
            f = new ActiveAlertsFragment();
        }
        if (arguments != null) {
            f.setArguments(new Bundle(arguments));
        }
        return f;
    }

    @Override
    public int getItemCount() {
        return 2;
    }
}
