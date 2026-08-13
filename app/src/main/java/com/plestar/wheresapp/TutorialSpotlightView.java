package com.plestar.wheresapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

public class TutorialSpotlightView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint eraser = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF spotlightRect = new RectF();
    private float cornerRadius = 24f;

    public TutorialSpotlightView(Context context) {
        super(context);
        init();
    }

    public TutorialSpotlightView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setLayerType(LAYER_TYPE_HARDWARE, null);
        paint.setColor(Color.parseColor("#CC000000")); // 80% black dim
        eraser.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
    }

    public void setSpotlight(float left, float top, float right, float bottom, float radius) {
        spotlightRect.set(left, top, right, bottom);
        this.cornerRadius = radius;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        // Draw the dark overlay
        canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
        
        // Erase the spotlight hole
        if (!spotlightRect.isEmpty()) {
            canvas.drawRoundRect(spotlightRect, cornerRadius, cornerRadius, eraser);
        }
    }
}
