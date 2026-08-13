package com.plestar.wheresapp;

import android.content.Context;
import android.location.Address;
import android.location.Geocoder;
import android.util.Log;

import com.google.android.gms.maps.model.LatLng;
import com.google.android.libraries.places.api.Places;
import com.google.android.libraries.places.api.model.CircularBounds;
import com.google.android.libraries.places.api.model.Place;
import com.google.android.libraries.places.api.model.PlaceTypes;
import com.google.android.libraries.places.api.net.PlacesClient;
import com.google.android.libraries.places.api.net.SearchNearbyRequest;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class LocationUtils {

    private static final Set<String> pendingRequests = ConcurrentHashMap.newKeySet();
    private static final Map<String, CachedResult> addressCache = new ConcurrentHashMap<>();

    private static class CachedResult {
        String address;
        long expiry;
        CachedResult(String address) {
            this.address = address;
            this.expiry = System.currentTimeMillis() + 86400000; // 24 hours
        }
    }

    public interface AddressCallback {
        void onAddressFound(String result);
    }

    public static void getAddressFromCoords(Context context, double lat, double lng, AddressCallback callback) {
        getAddressFromCoords(context, lat, lng, false, callback);
    }

    public static void getAddressFromCoords(Context context, double lat, double lng, boolean usePlacesApi, AddressCallback callback) {
        double roundedLat = Math.round(lat * 10000.0) / 10000.0;
        double roundedLng = Math.round(lng * 10000.0) / 10000.0;
        String cacheKey = String.format(Locale.US, "%.4f,%.4f_%b", roundedLat, roundedLng, usePlacesApi);
        
        CachedResult cached = addressCache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() < cached.expiry) {
            callback.onAddressFound(cached.address);
            return;
        }

        if (pendingRequests.contains(cacheKey)) return;
        pendingRequests.add(cacheKey);

        if (usePlacesApi) {
            fetchWithPlacesSDK(context, lat, lng, cacheKey, callback);
        } else {
            // Geocoder-only path (e.g. Map markers or Alerts)
            fetchWithGeocoderOnly(context, lat, lng, fullAddress -> {
                String splitResult;
                if (fullAddress != null && fullAddress.contains(",")) {
                    // Split into Title | Details for notifications and map
                    String title = fullAddress.substring(0, fullAddress.indexOf(",")).trim();
                    String details = fullAddress.substring(fullAddress.indexOf(",") + 1).trim();
                    splitResult = title + " | " + details;
                } else {
                    splitResult = fullAddress;
                }
                finalizeResult(cacheKey, splitResult, callback);
            });
        }
    }

    private static void fetchWithPlacesSDK(Context context, double lat, double lng, String cacheKey, AddressCallback callback) {
        if (!Places.isInitialized()) {
            Places.initialize(context.getApplicationContext(), BuildConfig.GOOGLE_API_KEY);
        }
        
        PlacesClient placesClient = Places.createClient(context);

        List<Place.Field> placeFields = Arrays.asList(Place.Field.ID, Place.Field.DISPLAY_NAME, Place.Field.TYPES);
        LatLng center = new LatLng(lat, lng);
        CircularBounds circle = CircularBounds.newInstance(center, 30.0); // Extreme proximity

        SearchNearbyRequest request = SearchNearbyRequest.builder(circle, placeFields)
                .setMaxResultCount(5)
                .build();

        placesClient.searchNearby(request)
                .addOnSuccessListener(response -> {
                    String landmarkName = null;
                    List<Place> places = response.getPlaces();
                    for (Place p : places) {
                        List<String> types = p.getPlaceTypes();
                        if (types != null && (types.contains(PlaceTypes.LOCALITY) 
                                || types.contains(PlaceTypes.POLITICAL) 
                                || types.contains(PlaceTypes.COUNTRY)
                                || types.contains(PlaceTypes.NEIGHBORHOOD)
                                || types.contains(PlaceTypes.SUBLOCALITY))) {
                            continue;
                        }
                        landmarkName = p.getDisplayName();
                        break;
                    }
                    
                    final String finalLandmark = landmarkName;
                    // FREE GEOCODER: Used for the full hidden address details (comma separated)
                    fetchWithGeocoderOnly(context, lat, lng, fullGeocoderAddress -> {
                        String finalResult;
                        if (finalLandmark != null) {
                            // FORMAT: Landmark (Bold Title) | Full Geocoder Address (Hidden Details)
                            finalResult = finalLandmark + " | " + fullGeocoderAddress;
                        } else {
                            // Fallback: Split Geocoder into Title | Details
                            if (fullGeocoderAddress != null && fullGeocoderAddress.contains(",")) {
                                String title = fullGeocoderAddress.substring(0, fullGeocoderAddress.indexOf(",")).trim();
                                String details = fullGeocoderAddress.substring(fullGeocoderAddress.indexOf(",") + 1).trim();
                                finalResult = title + " | " + details;
                            } else {
                                finalResult = fullGeocoderAddress;
                            }
                        }
                        finalizeResult(cacheKey, finalResult, callback);
                    });
                })
                .addOnFailureListener(e -> {
                    Log.e("LocationUtils", "Places SDK Error: " + e.getMessage());
                    // Total Fallback to Geocoder
                    fetchWithGeocoderOnly(context, lat, lng, fullAddress -> {
                        String finalResult;
                        if (fullAddress != null && fullAddress.contains(",")) {
                            String title = fullAddress.substring(0, fullAddress.indexOf(",")).trim();
                            String details = fullAddress.substring(fullAddress.indexOf(",") + 1).trim();
                            finalResult = title + " | " + details;
                        } else {
                            finalResult = fullAddress;
                        }
                        finalizeResult(cacheKey, finalResult, callback);
                    });
                });
    }

    private static void fetchWithGeocoderOnly(Context context, double lat, double lng, AddressCallback internalCallback) {
        new Thread(() -> {
            String finalResult = "Unknown Location";
            try {
                Geocoder geocoder = new Geocoder(context, Locale.getDefault());
                List<Address> addresses = geocoder.getFromLocation(lat, lng, 1);
                String addressLine = (addresses != null && !addresses.isEmpty()) ? addresses.get(0).getAddressLine(0) : null;

                if (addressLine != null) {
                    // Smart Plus Code Removal (e.g. PQMV+Q9W)
                    if (addressLine.contains("+") && addressLine.contains(",")) {
                        String firstPart = addressLine.substring(0, addressLine.indexOf(",")).trim();
                        if (firstPart.matches("^[A-Z0-9]{4,8}\\+[A-Z0-9]{2,3}$") || (firstPart.length() <= 9 && firstPart.contains("+"))) {
                            finalResult = addressLine.substring(addressLine.indexOf(",") + 1).trim();
                        } else {
                            finalResult = addressLine;
                        }
                    } else {
                        finalResult = addressLine;
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                // Internal callback returns the clean full address without any pipes
                internalCallback.onAddressFound(finalResult);
            }
        }).start();
    }

    private static void finalizeResult(String cacheKey, String result, AddressCallback callback) {
        pendingRequests.remove(cacheKey);
        if (!"Unknown Location".equals(result)) {
            addressCache.put(cacheKey, new CachedResult(result));
        }
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> callback.onAddressFound(result));
    }

    public static void getCityFromCoords(Context context, double lat, double lng, AddressCallback callback) {
        String cacheKey = String.format(Locale.US, "city_%.4f,%.4f", lat, lng);
        CachedResult cached = addressCache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() < cached.expiry) {
            callback.onAddressFound(cached.address);
            return;
        }

        new Thread(() -> {
            String city = "Unknown City";
            try {
                Geocoder geocoder = new Geocoder(context, Locale.getDefault());
                List<Address> addresses = geocoder.getFromLocation(lat, lng, 1);
                if (addresses != null && !addresses.isEmpty()) {
                    Address addr = addresses.get(0);
                    city = addr.getLocality();
                    if (city == null) city = addr.getSubAdminArea();
                    if (city == null) city = addr.getAdminArea();
                }
            } catch (Exception ignored) {}
            
            final String result = (city != null) ? city : "Unknown City";
            addressCache.put(cacheKey, new CachedResult(result));
            new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> callback.onAddressFound(result));
        }).start();
    }
}
