package livecricket.livecrickettv.cricketstreaming.newplayer;

import android.os.Bundle;
import android.util.Log;
import android.view.WindowManager;

import com.brouken.player.PlayerActivity;

import livecricket.livecrickettv.cricketstreaming.ads.AdsHelper;


public class NewPlayerActivity extends PlayerActivity {
    AdsHelper adsHelper;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
         super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        adsHelper = AdsHelper.getInstance(NewPlayerActivity.this);
        adsHelper.preloadAdsByPlatform();
    }

    @Override
    public void onBackPressed() {
        adsHelper.showRewardedOrInterstitialAd(NewPlayerActivity.this, new Runnable() {
            @Override
            public void run() {
                NewPlayerActivity.this.finish();
            }
        });
    }

    @Override
    public void onStop() {
        super.onStop();
        finish();
    }
}