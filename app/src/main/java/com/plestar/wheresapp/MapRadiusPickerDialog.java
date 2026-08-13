package com.plestar.wheresapp;

import android.app.Dialog;
import android.graphics.Point;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import com.google.android.gms.maps.CameraUpdateFactory;
import com.google.android.gms.maps.GoogleMap;
import com.google.android.gms.maps.OnMapReadyCallback;
import com.google.android.gms.maps.Projection;
import com.google.android.gms.maps.SupportMapFragment;
import com.google.android.gms.maps.model.BitmapDescriptorFactory;
import com.google.android.gms.maps.model.Circle;
import com.google.android.gms.maps.model.CircleOptions;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.maps.model.LatLngBounds;
import com.google.android.gms.maps.model.Marker;
import com.google.android.gms.maps.model.MarkerOptions;
import com.plestar.wheresapp.databinding.DialogMapRadiusPickerBinding;

public class MapRadiusPickerDialog extends DialogFragment implements OnMapReadyCallback {

    private static final String ARG_NAME   = "name";
    private static final String ARG_LAT    = "lat";
    private static final String ARG_LNG    = "lng";
    private static final String ARG_RADIUS = "radius";

    private static final double DEFAULT_RADIUS_METERS  = 50.0;
    private static final double MIN_RADIUS_METERS      = 20.0;
    private static final float  BORDER_TOUCH_SLOP_PX   = 60f;

    private static final int C_CIRCLE_STROKE = 0xFF2563EB;
    private static final int C_CIRCLE_FILL   = 0x282563EB;

    private DialogMapRadiusPickerBinding binding;
    private GoogleMap googleMap;
    private Circle    geofenceCircle;
    private Marker    centerMarker;

    private LatLng currentCenter;
    private double currentRadiusMeters = DEFAULT_RADIUS_METERS;
    private String placeName;

    private boolean isDraggingBorder = false;
    private final Runnable tutorialRunnable = this::showTutorial;
    private TutorialHelper tutorialHelper;

    public interface OnLocationRadiusPickedListener {
        void onPicked(String name, double lat, double lng, double radiusMeters);
    }
    private OnLocationRadiusPickedListener listener;
    public void setListener(OnLocationRadiusPickedListener l) { this.listener = l; }

    public static MapRadiusPickerDialog newInstance(String name, double lat, double lng) {
        return newInstance(name, lat, lng, DEFAULT_RADIUS_METERS);
    }

    public static MapRadiusPickerDialog newInstance(String name, double lat, double lng, double radius) {
        MapRadiusPickerDialog f = new MapRadiusPickerDialog();
        Bundle args = new Bundle();
        args.putString(ARG_NAME, name);
        args.putDouble(ARG_LAT, lat);
        args.putDouble(ARG_LNG, lng);
        args.putDouble(ARG_RADIUS, radius);
        f.setArguments(args);
        return f;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setStyle(STYLE_NO_FRAME, android.R.style.Theme_Light_NoTitleBar);

        Bundle args = getArguments();
        if (args != null) {
            placeName     = args.getString(ARG_NAME, "Selected Location");
            currentCenter = new LatLng(args.getDouble(ARG_LAT), args.getDouble(ARG_LNG));
            currentRadiusMeters = args.getDouble(ARG_RADIUS, DEFAULT_RADIUS_METERS);
            if (currentRadiusMeters <= 0) currentRadiusMeters = DEFAULT_RADIUS_METERS;
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog d = super.onCreateDialog(savedInstanceState);
        if (d.getWindow() != null) d.getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        return d;
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog d = getDialog();
        if (d != null && d.getWindow() != null) {
            Window w = d.getWindow();
            w.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.clearFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            w.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            );
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = DialogMapRadiusPickerBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.tvPlaceName.setText(placeName);
        binding.tvRadiusValue.setText(formatRadius(currentRadiusMeters));

        binding.btnClose.setOnClickListener(v -> dismiss());
        binding.btnCancel.setOnClickListener(v -> dismiss());
        binding.btnConfirm.setOnClickListener(v -> onConfirmClicked());

        setupTouchOverlay(binding.mapTouchOverlay);

        SupportMapFragment mapFrag = new SupportMapFragment();
        getChildFragmentManager()
                .beginTransaction()
                .replace(R.id.map_container, mapFrag)
                .commit();
        mapFrag.getMapAsync(this);
    }

    private void setupTouchOverlay(View overlay) {
        android.view.ScaleGestureDetector scaleDetector = new android.view.ScaleGestureDetector(requireContext(),
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override
                    public boolean onScale(android.view.ScaleGestureDetector detector) {
                        double factor = detector.getScaleFactor();
                        currentRadiusMeters *= factor;
                        if (currentRadiusMeters < MIN_RADIUS_METERS) currentRadiusMeters = MIN_RADIUS_METERS;
                        updateCircleRadius();
                        updateRadiusLabel();
                        return true;
                    }
                });

        overlay.setOnTouchListener((v, event) -> {
            if (googleMap == null || geofenceCircle == null) return false;

            scaleDetector.onTouchEvent(event);
            if (scaleDetector.isInProgress()) {
                isDraggingBorder = false;
                return true;
            }

            float x = event.getX();
            float y = event.getY();

            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    if (distanceFromCircleBorderPx(x, y) < BORDER_TOUCH_SLOP_PX) {
                        isDraggingBorder = true;
                        googleMap.getUiSettings().setScrollGesturesEnabled(false);
                        return true;
                    }
                    return false;

                case MotionEvent.ACTION_MOVE:
                    if (!isDraggingBorder) return false;
                    Projection proj = googleMap.getProjection();
                    LatLng fingerLatLng = proj.fromScreenLocation(new Point((int) x, (int) y));
                    currentRadiusMeters = Math.max(MIN_RADIUS_METERS,
                            distanceMeters(currentCenter, fingerLatLng));
                    updateCircleRadius();
                    updateRadiusLabel();
                    return true;

                case MotionEvent.ACTION_UP:
                    v.performClick();
                case MotionEvent.ACTION_CANCEL:
                    isDraggingBorder = false;
                    googleMap.getUiSettings().setScrollGesturesEnabled(true);
                    return true;
            }
            return false;
        });
    }

    private float distanceFromCircleBorderPx(float touchX, float touchY) {
        if (googleMap == null) return Float.MAX_VALUE;
        Projection proj = googleMap.getProjection();

        Point centerPx = proj.toScreenLocation(currentCenter);
        float dx = touchX - centerPx.x;
        float dy = touchY - centerPx.y;
        float touchDistPx = (float) Math.sqrt(dx * dx + dy * dy);

        Point edgePx = proj.toScreenLocation(eastPoint(currentCenter, currentRadiusMeters));
        float radiusPx = (float) Math.sqrt(
                Math.pow(edgePx.x - centerPx.x, 2) +
                        Math.pow(edgePx.y - centerPx.y, 2));

        return Math.abs(touchDistPx - radiusPx);
    }

    @Override
    public void onMapReady(@NonNull GoogleMap map) {
        this.googleMap = map;

        map.getUiSettings().setZoomControlsEnabled(true);
        map.getUiSettings().setCompassEnabled(true);
        map.getUiSettings().setScrollGesturesEnabled(true);
        map.getUiSettings().setRotateGesturesEnabled(false);
        map.getUiSettings().setTiltGesturesEnabled(false);
        map.getUiSettings().setZoomGesturesEnabled(false); // Disable gesture zoom, buttons only
        map.getUiSettings().setMyLocationButtonEnabled(false);
        map.getUiSettings().setMapToolbarEnabled(false);

        drawCircleAndMarker();
        map.setOnMapLoadedCallback(this::zoomToCircle);

        map.setOnMarkerDragListener(new GoogleMap.OnMarkerDragListener() {
            @Override public void onMarkerDragStart(@NonNull Marker marker) {}

            @Override
            public void onMarkerDrag(@NonNull Marker marker) {
                if ("center".equals(marker.getTag())) {
                    currentCenter = marker.getPosition();
                    updateCircleCenter();
                }
            }

            @Override
            public void onMarkerDragEnd(@NonNull Marker marker) {
                if ("center".equals(marker.getTag())) {
                    currentCenter = marker.getPosition();
                    updateCircleCenter();
                }
            }
        });

        binding.mapTouchOverlay.postDelayed(tutorialRunnable, 1000);
    }

    private void showTutorial() {
        if (!isAdded() || getContext() == null || isRemoving() || getDialog() == null || !getDialog().isShowing()) return;
        tutorialHelper = new TutorialHelper(requireActivity());
        if (tutorialHelper.isTutorialDone("map_radius_tutorial_done")) return;

        tutorialHelper.showStep(binding.mapTouchOverlay, "Customize Zone Range",
                "Drag the border of the blue circle to expand or shrink the alert area. You can also drag the center marker to move it.",
                true, new TutorialHelper.TutorialCallback() {
                    @Override public void onNextStep() {}
                    @Override public void onTutorialFinished() {
                        tutorialHelper.markTutorialDone("map_radius_tutorial_done");
                    }
                    @Override public void onSkip() {
                        tutorialHelper.markTutorialDone("map_radius_tutorial_done");
                    }
                });
    }

    private void drawCircleAndMarker() {
        geofenceCircle = googleMap.addCircle(new CircleOptions()
                .center(currentCenter)
                .radius(currentRadiusMeters)
                .strokeColor(C_CIRCLE_STROKE)
                .strokeWidth(4f)
                .fillColor(C_CIRCLE_FILL)
                .clickable(false));

        centerMarker = googleMap.addMarker(new MarkerOptions()
                .position(currentCenter)
                .title(placeName)
                .draggable(true)
                .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE))
                .anchor(0.5f, 1.0f));
        if (centerMarker != null) centerMarker.setTag("center");
    }

    private void updateCircleCenter() {
        if (geofenceCircle != null) geofenceCircle.setCenter(currentCenter);
    }

    private void updateCircleRadius() {
        if (geofenceCircle != null) geofenceCircle.setRadius(currentRadiusMeters);
    }

    private void updateRadiusLabel() {
        if (binding != null) binding.tvRadiusValue.setText(formatRadius(currentRadiusMeters));
    }

    private void zoomToCircle() {
        double deg = currentRadiusMeters / 111_320.0 * 3.0;
        LatLng sw = new LatLng(currentCenter.latitude - deg, currentCenter.longitude - deg);
        LatLng ne = new LatLng(currentCenter.latitude + deg, currentCenter.longitude + deg);
        DisplayMetrics dm = requireContext().getResources().getDisplayMetrics();
        googleMap.moveCamera(CameraUpdateFactory.newLatLngBounds(
                new LatLngBounds(sw, ne), dm.widthPixels, dm.heightPixels, 180));
    }

    private void onConfirmClicked() {
        if (tutorialHelper != null) tutorialHelper.hide();
        if (listener != null) {
            listener.onPicked(placeName,
                    currentCenter.latitude,
                    currentCenter.longitude,
                    currentRadiusMeters);
        }
        dismiss();
    }

    private static LatLng eastPoint(LatLng center, double radiusMeters) {
        double dLng = radiusMeters / (111_320.0 * Math.cos(Math.toRadians(center.latitude)));
        return new LatLng(center.latitude, center.longitude + dLng);
    }

    private static double distanceMeters(LatLng a, LatLng b) {
        final double R = 6_371_000;
        double dLat  = Math.toRadians(b.latitude  - a.latitude);
        double dLng  = Math.toRadians(b.longitude - a.longitude);
        double sinLat = Math.sin(dLat / 2);
        double sinLng = Math.sin(dLng / 2);
        double h = sinLat * sinLat
                + Math.cos(Math.toRadians(a.latitude))
                * Math.cos(Math.toRadians(b.latitude))
                * sinLng * sinLng;
        return 2 * R * Math.asin(Math.sqrt(h));
    }

    private static String formatRadius(double meters) {
        return meters >= 1000
                ? String.format("%.2f km", meters / 1000.0)
                : String.format("%.0f m", meters);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (binding != null) {
            binding.mapTouchOverlay.removeCallbacks(tutorialRunnable);
        }
        if (tutorialHelper != null) {
            tutorialHelper.hide();
        }
        binding = null;
    }
}
