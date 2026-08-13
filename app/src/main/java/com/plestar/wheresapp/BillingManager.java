package com.plestar.wheresapp;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryPurchasesParams;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.google.firebase.database.FirebaseDatabase;

import java.util.ArrayList;
import java.util.List;

public class BillingManager implements PurchasesUpdatedListener {
    private final BillingClient billingClient;
    private final String userId;
    private final Context context;
    private ProductDetails premiumProductDetails;

    private static final String SUBS_ID = "wheresapp_subscription";
    private static final String PLAN_ID = "premium";
    private int purchaseRetryCount = 0;

    public interface BillingCallback {
        void onPremiumStatusChecked(boolean isPremium);

        void onPurchaseFinished(boolean success);
    }

    private BillingCallback billingCallback;

    public BillingManager(Context context, String userId) {
        this.context = context;
        this.userId = userId;

        PendingPurchasesParams pendingPurchasesParams = PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build();

        billingClient = BillingClient.newBuilder(context)
                .setListener(this)
                .enablePendingPurchases(pendingPurchasesParams)
                .build();
    }

    private void showLoading(boolean show) {
        if (context instanceof HomeActivity) {
            ((HomeActivity) context).runOnUiThread(() -> ((HomeActivity) context).setGlobalLoading(show));
        }
    }

    public void startConnection(BillingCallback callback) {
        this.billingCallback = callback;
        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(@NonNull BillingResult billingResult) {
                if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    checkSubscriptionStatus(billingCallback);
                    querySubscriptionDetails();
                } else {
                    Log.e("BillingManager", "Setup Failed: " + billingResult.getDebugMessage());
                }
            }

            @Override
            public void onBillingServiceDisconnected() {
                Log.w("BillingManager", "Service Disconnected");
            }
        });
    }

    public void checkSubscriptionStatus(BillingCallback callback) {
        QueryPurchasesParams params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build();

        billingClient.queryPurchasesAsync(params, (billingResult, purchases) -> {
            boolean isActive = false;
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                for (Purchase purchase : purchases) {
                    if (purchase.getProducts().contains(SUBS_ID) &&
                            purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                        isActive = true;
                        break;
                    }
                }
            }
            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users")
                    .child(userId).child("isPremium").setValue(isActive);

            if (callback != null)
                callback.onPremiumStatusChecked(isActive);
        });
    }

    private void querySubscriptionDetails() {
        List<QueryProductDetailsParams.Product> productList = new ArrayList<>();
        productList.add(QueryProductDetailsParams.Product.newBuilder()
                .setProductId(SUBS_ID)
                .setProductType(BillingClient.ProductType.SUBS)
                .build());

        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(productList)
                .build();

        billingClient.queryProductDetailsAsync(params, (billingResult, result) -> {
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK
                    && result.getProductDetailsList() != null
                    && !result.getProductDetailsList().isEmpty()) {

                premiumProductDetails = result.getProductDetailsList().get(0);
                Log.d("BillingManager", "Product loaded: " + premiumProductDetails.getTitle());
            } else {
                Log.e("BillingManager", "Query Failed: " + billingResult.getDebugMessage());
            }
        });
    }

    public void launchPurchaseFlow(Activity activity) {
        showLoading(true);

        if (premiumProductDetails == null) {
            if (purchaseRetryCount < 3) {
                Log.d("BillingManager", "Details null, attempting last-second query...");
                purchaseRetryCount++;
                querySubscriptionDetails();

                new Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    launchPurchaseFlow(activity);
                }, 2000);
                return;
            } else {
                showLoading(false);
                purchaseRetryCount = 0;
                Toast.makeText(activity, "Store unavailable. Check your internet or Play Store account.",
                        Toast.LENGTH_LONG).show();
                return;
            }
        }
        purchaseRetryCount = 0;
        if (premiumProductDetails.getSubscriptionOfferDetails() != null) {
            String offerToken = null;

            for (ProductDetails.SubscriptionOfferDetails offer : premiumProductDetails.getSubscriptionOfferDetails()) {
                if (offer.getBasePlanId().equals(PLAN_ID)) {
                    offerToken = offer.getOfferToken();
                    break;
                }
            }

            if (offerToken == null) {
                showLoading(false);
                Log.e("BillingManager", "CRITICAL: No offer token found for PLAN_ID: " + PLAN_ID);
                Toast.makeText(activity, "Error: Plan '" + PLAN_ID + "' not found in Play Console", Toast.LENGTH_LONG)
                        .show();
                return;
            }

            List<BillingFlowParams.ProductDetailsParams> productDetailsParamsList = new ArrayList<>();
            productDetailsParamsList.add(BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(premiumProductDetails)
                    .setOfferToken(offerToken)
                    .build());

            BillingFlowParams billingFlowParams = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(productDetailsParamsList)
                    .build();

            billingClient.launchBillingFlow(activity, billingFlowParams);
            showLoading(false);
        } else {
            showLoading(false);
            Log.e("BillingManager", "No subscription offers available for this product");
            Toast.makeText(activity, "No offers available", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onPurchasesUpdated(@NonNull BillingResult billingResult, List<Purchase> purchases) {
        showLoading(false);
        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (Purchase purchase : purchases) {
                handlePurchase(purchase);
            }
        } else if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.USER_CANCELED) {
            Log.i("BillingManager", "User cancelled the purchase");
        } else {
            Log.e("BillingManager", "Error updating purchase: " + billingResult.getDebugMessage());
        }
    }

    public String getFormattedPrice() {
        if (premiumProductDetails != null && premiumProductDetails.getSubscriptionOfferDetails() != null) {
            for (ProductDetails.SubscriptionOfferDetails offer : premiumProductDetails.getSubscriptionOfferDetails()) {
                if (offer.getBasePlanId().equals(PLAN_ID)) {
                    for (ProductDetails.PricingPhase pricing : offer.getPricingPhases().getPricingPhaseList()) {
                        return pricing.getFormattedPrice();
                    }
                }
            }
        }
        return "Loading...";
    }

    private void handlePurchase(Purchase purchase) {
        if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
            showLoading(true);

            FirebaseDatabase.getInstance(BuildConfig.FIREBASE_URL).getReference("users")
                    .child(userId).child("isPremium").setValue(true);

            if (!purchase.isAcknowledged()) {
                AcknowledgePurchaseParams acknowledgePurchaseParams = AcknowledgePurchaseParams.newBuilder()
                        .setPurchaseToken(purchase.getPurchaseToken())
                        .build();
                billingClient.acknowledgePurchase(acknowledgePurchaseParams, billingResult -> {
                    showLoading(false);
                    if (billingCallback != null) {
                        new android.os.Handler(android.os.Looper.getMainLooper())
                                .post(() -> billingCallback.onPurchaseFinished(true));
                    }
                });
            } else {
                showLoading(false);
                if (billingCallback != null)
                    billingCallback.onPurchaseFinished(true);
            }
        }
    }
}
