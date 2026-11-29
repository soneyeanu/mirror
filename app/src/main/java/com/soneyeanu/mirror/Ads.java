package com.soneyeanu.mirror;

import androidx.annotation.NonNull;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AdMob rewarded ads. The advertiser pays Google; Google pays the developer's AdMob account.
 * The user's privacy choice (Google's consent form, required in the UK/EU) is asked first.
 */
class Ads {

    private final MainActivity act;
    private final ConsentInformation consent;
    private final AtomicBoolean started = new AtomicBoolean(false);
    private RewardedAd ad;
    private boolean loading = false;

    Ads(MainActivity activity) {
        act = activity;
        consent = UserMessagingPlatform.getConsentInformation(activity);
        ConsentRequestParameters params = new ConsentRequestParameters.Builder().build();
        consent.requestConsentInfoUpdate(activity, params,
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity, formError -> {
                    if (consent.canRequestAds()) start();
                }),
                requestError -> { if (consent.canRequestAds()) start(); });
        if (consent.canRequestAds()) start();
    }

    private void start() {
        if (!started.compareAndSet(false, true)) return;
        new Thread(() -> {
            MobileAds.initialize(act, status -> { });
            act.runOnUiThread(this::load);
        }).start();
    }

    private void load() {
        if (loading || ad != null) return;
        loading = true;
        RewardedAd.load(act, BuildConfig.REWARDED_ID, new AdRequest.Builder().build(),
                new RewardedAdLoadCallback() {
                    @Override
                    public void onAdLoaded(@NonNull RewardedAd rewardedAd) {
                        ad = rewardedAd;
                        loading = false;
                    }

                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError error) {
                        ad = null;
                        loading = false;
                    }
                });
    }

    boolean isReady() { return ad != null; }

    void show() {
        if (ad == null) {
            act.js("window.mirrorAdUnavailable && window.mirrorAdUnavailable()");
            if (started.get()) load(); else if (consent.canRequestAds()) start();
            return;
        }
        RewardedAd showing = ad;
        ad = null;
        final boolean[] earned = {false};
        showing.setFullScreenContentCallback(new FullScreenContentCallback() {
            @Override
            public void onAdDismissedFullScreenContent() {
                if (earned[0]) act.js("window.mirrorAdReward && window.mirrorAdReward()");
                load();
            }

            @Override
            public void onAdFailedToShowFullScreenContent(@NonNull AdError error) {
                act.js("window.mirrorAdUnavailable && window.mirrorAdUnavailable()");
                load();
            }
        });
        showing.show(act, rewardItem -> earned[0] = true);
    }

    /** Lets people change their ad-privacy choice later (required where the consent form applies). */
    void privacyOptions() {
        UserMessagingPlatform.showPrivacyOptionsForm(act, formError -> { });
    }
}
