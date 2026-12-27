package io.github.libfdx.samples.cedarinlet.android;

import android.os.Bundle;
import android.view.WindowManager;
import io.github.libfdx.Fdx;
import io.github.libfdx.application.ApplicationAdapter;
import io.github.libfdx.application.ApplicationListener;
import io.github.libfdx.backend.android.AndroidApplicationActivity;
import io.github.libfdx.backend.android.AndroidApplicationConfig;
import io.github.libfdx.backend.android.AndroidAssetExecutor;
import io.github.libfdx.backend.android.AndroidGlesProvider;
import io.github.libfdx.backend.android.AndroidVulkanProvider;
import io.github.libfdx.samples.cedarinlet.CedarInletApplication;

public final class CedarInletAndroidActivity extends AndroidApplicationActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected AndroidApplicationConfig createApplicationConfig() {
        boolean vulkan = getIntent().getBooleanExtra("vulkan", false);
        return new AndroidApplicationConfig()
                .title("Cedar Inlet")
                .vSync(true)
                .foregroundFps(60)
                .graphics(vulkan ? new AndroidVulkanProvider().vSync(true) : new AndroidGlesProvider());
    }

    @Override
    protected ApplicationListener createApplicationListener() {
        return new Session(getIntent().getBooleanExtra("benchmark", false));
    }

    // Android can replace the surface while keeping the Activity and its listener alive.
    // The old scene owns GPU resources from the previous graphics context.
    private static final class Session extends ApplicationAdapter {
        private final boolean benchmark;
        private AndroidAssetExecutor assets;
        private CedarInletApplication demo;

        Session(boolean benchmark) {
            this.benchmark = benchmark;
        }

        @Override
        public void create(Fdx fdx) {
            if (benchmark) fdx.logger().info("Cedar Inlet starting mobile reference tour");
            assets = new AndroidAssetExecutor(2, 24);
            demo = new CedarInletApplication(0, assets, benchmark);
            demo.mobileProfile(true);
            demo.imageDecoder(new CedarImageDecoder());
            demo.create(fdx);
        }

        @Override
        public void render() {
            demo.render();
        }

        @Override
        public void pause() {
            demo.pause();
        }

        @Override
        public void resume() {
            demo.resume();
        }

        @Override
        public void dispose() {
            try {
                demo.dispose();
            } finally {
                assets.dispose();
                demo = null;
                assets = null;
            }
        }

    }

}
