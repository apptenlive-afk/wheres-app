package com.plestar.wheresapp;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.core.widget.NestedScrollView;

import com.plestar.wheresapp.databinding.ViewTutorialOverlayBinding;

public class TutorialHelper {

    public interface TutorialCallback {
        void onNextStep();
        void onTutorialFinished();
        void onSkip();
    }

    private static boolean isGlobalShowing = false;
    private final Activity activity;
    private final SharedPreferences prefs;
    private ViewTutorialOverlayBinding binding;

    public TutorialHelper(Activity activity) {
        this.activity = activity;
        this.prefs = activity.getSharedPreferences("app_tutorial_v5_final", Context.MODE_PRIVATE);
    }

    public boolean isTutorialDone(String key) {
        return prefs.getBoolean(key, false);
    }

    public void markTutorialDone(String key) {
        prefs.edit().putBoolean(key, true).apply();
    }

    public void showStep(@NonNull View target, String title, String desc, boolean isLast, TutorialCallback callback) {
        if (isGlobalShowing && binding == null) return; // Only allow one at a time

        if (binding == null) {
            isGlobalShowing = true;
            binding = ViewTutorialOverlayBinding.inflate(LayoutInflater.from(activity));
            ViewGroup root = activity.findViewById(android.R.id.content);
            root.addView(binding.getRoot());
        }

        binding.getRoot().setVisibility(View.VISIBLE);
        binding.tvTutorialTitle.setText(title);
        binding.tvTutorialDesc.setText(desc);
        binding.btnNext.setText(isLast ? "CLOSE" : "NEXT");
        binding.btnSkip.setText("CLOSE TUTORIAL");

        binding.btnNext.setOnClickListener(v -> {
            if (isLast) {
                hide();
                if (callback != null) callback.onTutorialFinished();
            } else {
                if (callback != null) callback.onNextStep();
            }
        });

        binding.btnSkip.setOnClickListener(v -> {
            hide();
            if (callback != null) callback.onSkip();
        });

        target.setVisibility(View.VISIBLE);
        scrollToView(target);

        target.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                if (binding != null) positionOverlay(target);
            }
        });
        
        target.postDelayed(() -> {
            if (binding != null) positionOverlay(target);
        }, 300);
    }

    private void scrollToView(View view) {
        ViewParent p = view.getParent();
        while (p != null) {
            if (p instanceof ScrollView) {
                ((ScrollView) p).smoothScrollTo(0, view.getTop());
                break;
            } else if (p instanceof NestedScrollView) {
                ((NestedScrollView) p).smoothScrollTo(0, view.getTop());
                break;
            }
            p = p.getParent();
        }
    }

    private void positionOverlay(View target) {
        if (binding == null) return;
        Rect rect = new Rect();
        if (!target.getGlobalVisibleRect(rect)) return;

        int[] screenPos = new int[2];
        activity.findViewById(android.R.id.content).getLocationOnScreen(screenPos);
        rect.offset(-screenPos[0], -screenPos[1]);

        if (rect.width() <= 0 || rect.height() <= 0) return;

        // 1. Spotlight
        binding.spotlightView.setSpotlight(rect.left - 25, rect.top - 25, rect.right + 25, rect.bottom + 25, 40);

        int screenHeight = activity.getResources().getDisplayMetrics().heightPixels;
        
        // 2. Info Box - POSITIONED TO NEVER HIDE THE TARGET
        FrameLayout.LayoutParams infoParams = (FrameLayout.LayoutParams) binding.infoContainer.getLayoutParams();
        boolean isBottomHalf = rect.centerY() > (screenHeight / 2);
        
        if (isBottomHalf) {
            // Target is low -> Move text to the VERY TOP to ensure no overlap
            infoParams.gravity = android.view.Gravity.TOP;
            infoParams.topMargin = 50; 
            infoParams.bottomMargin = 0;
        } else {
            // Target is high -> Move text to the VERY BOTTOM
            infoParams.gravity = android.view.Gravity.BOTTOM;
            infoParams.bottomMargin = 150;
            infoParams.topMargin = 0;
        }
        binding.infoContainer.setLayoutParams(infoParams);

        // 3. Hand Indicator
        binding.handIndicator.setVisibility(View.VISIBLE);
        com.bumptech.glide.Glide.with(activity).load(R.drawable.hand_indicator).into(binding.handIndicator);

        if (isBottomHalf) {
            binding.handIndicator.setRotation(180);
            binding.handIndicator.setX(rect.centerX() - 40);
            binding.handIndicator.setY(rect.top - 180);
            startBounce(binding.handIndicator, "translationY", rect.top - 180, rect.top - 150);
        } else {
            binding.handIndicator.setRotation(0);
            binding.handIndicator.setX(rect.centerX() - 40);
            binding.handIndicator.setY(rect.bottom + 40);
            startBounce(binding.handIndicator, "translationY", rect.bottom + 40, rect.bottom + 70);
        }
    }

    private void startBounce(View view, String prop, float start, float end) {
        ObjectAnimator anim = ObjectAnimator.ofFloat(view, prop, start, end);
        anim.setDuration(800);
        anim.setRepeatCount(ObjectAnimator.INFINITE);
        anim.setRepeatMode(ObjectAnimator.REVERSE);
        anim.start();
    }

    public void hide() {
        isGlobalShowing = false;
        if (binding != null) {
            ViewGroup root = activity.findViewById(android.R.id.content);
            root.removeView(binding.getRoot());
            binding = null;
        }
    }
}
