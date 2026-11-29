package com.soneyeanu.mirror;

import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.ConsumeParams;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Google Play Billing for the three glint packs (consumable one-time products).
 * Product IDs must match the ones created in Play Console: glints_70, glints_160, glints_350.
 * Money goes to the developer's Google payments profile; Google handles the card/payment.
 */
class Billing implements PurchasesUpdatedListener {

    static final String[] PRODUCT_IDS = {"glints_70", "glints_160", "glints_350"};

    private final MainActivity act;
    private final BillingClient client;
    private final Map<String, ProductDetails> details = new ConcurrentHashMap<>();

    Billing(MainActivity activity) {
        act = activity;
        client = BillingClient.newBuilder(activity)
                .setListener(this)
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .enableAutoServiceReconnection()
                .build();
        connect();
    }

    private void connect() {
        client.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(BillingResult result) {
                if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    queryProducts();
                    restoreUnfinished();
                }
            }

            @Override
            public void onBillingServiceDisconnected() { }
        });
    }

    private void queryProducts() {
        List<QueryProductDetailsParams.Product> products = new ArrayList<>();
        for (String id : PRODUCT_IDS) {
            products.add(QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(id)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build());
        }
        client.queryProductDetailsAsync(
                QueryProductDetailsParams.newBuilder().setProductList(products).build(),
                (result, queryResult) -> {
                    if (queryResult != null) {
                        for (ProductDetails d : queryResult.getProductDetailsList()) {
                            details.put(d.getProductId(), d);
                        }
                    }
                    act.js("window.mirrorPrices && window.mirrorPrices()");
                });
    }

    /** Purchases that were paid for but never finished (app closed, crash, slow payment). */
    private void restoreUnfinished() {
        client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                (result, purchases) -> {
                    if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                        for (Purchase p : purchases) handle(p);
                    }
                });
    }

    String pricesJson() {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, ProductDetails> e : details.entrySet()) {
            ProductDetails.OneTimePurchaseOfferDetails offer = e.getValue().getOneTimePurchaseOfferDetails();
            if (offer != null) {
                try { o.put(e.getKey(), offer.getFormattedPrice()); } catch (Exception ignored) { }
            }
        }
        return o.toString();
    }

    void buy(String productId) {
        ProductDetails d = details.get(productId);
        if (d == null) {
            act.js("window.mirrorBuyFailed && window.mirrorBuyFailed('unavailable')");
            if (client.isReady()) queryProducts(); else connect();
            return;
        }
        BillingFlowParams params = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(
                        BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()))
                .build();
        client.launchBillingFlow(act, params);
    }

    @Override
    public void onPurchasesUpdated(BillingResult result, List<Purchase> purchases) {
        int code = result.getResponseCode();
        if (code == BillingClient.BillingResponseCode.OK && purchases != null) {
            for (Purchase p : purchases) handle(p);
        } else if (code == BillingClient.BillingResponseCode.USER_CANCELED) {
            act.js("window.mirrorBuyFailed && window.mirrorBuyFailed('cancelled')");
        } else if (code == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            restoreUnfinished();
        } else {
            act.js("window.mirrorBuyFailed && window.mirrorBuyFailed('error')");
        }
    }

    private void handle(Purchase p) {
        if (p.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
            act.grant(p);
        } else if (p.getPurchaseState() == Purchase.PurchaseState.PENDING) {
            act.js("window.mirrorPending && window.mirrorPending()");
        }
    }

    /** Called by the page after it has saved the glints. Consuming lets the pack be bought again. */
    void consume(String token) {
        client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(token).build(), (result, t) -> { });
    }

    void end() {
        try { client.endConnection(); } catch (Exception ignored) { }
    }
}
