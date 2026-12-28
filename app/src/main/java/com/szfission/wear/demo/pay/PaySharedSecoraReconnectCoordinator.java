package com.szfission.wear.demo.pay;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.Lifecycle;

import com.blankj.utilcode.util.ActivityUtils;
import com.blankj.utilcode.util.LogUtils;
import com.fission.wear.sdk.v2.FissionSdkBleManage;
import com.infineon.secora.wallet.PayExternalLaunch;
import com.infineon.secora.wallet.PaySharedSecoraBridge;
import com.infineon.secora.wallet.ui.home.MainActivity;
import com.polidea.rxandroidble2.RxBleConnection;

/**
 * 仅在支付钱包页处于前台时，随主 BLE 重连恢复共享 SECORA 通道。
 */
public final class PaySharedSecoraReconnectCoordinator {

    private static final String TAG = "PaySecoraReconnect";
    private static final long REBUILD_DELAY_MS = 900L;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable scheduledRebuild;

    private PaySharedSecoraReconnectCoordinator() {
    }

    public static void onFissionConnectionStateChange(RxBleConnection.RxBleConnectionState state) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> onFissionConnectionStateChange(state));
            return;
        }
        if (state == RxBleConnection.RxBleConnectionState.DISCONNECTED) {
            PaySharedSecoraBridge.INSTANCE.invalidateSharedLinkIfStale();
            cancelScheduled();
            return;
        }
        if (state != RxBleConnection.RxBleConnectionState.CONNECTED) {
            return;
        }
        cancelScheduled();
        if (!PayExternalLaunch.INSTANCE.usesFissionSharedBleTransport() || !isWalletForeground()) {
            LogUtils.d(TAG, "BLE connected outside wallet, skip SECORA rebuild");
            return;
        }
        scheduleRebuild();
    }

    private static boolean isWalletForeground() {
        Activity top = ActivityUtils.getTopActivity();
        if (!(top instanceof MainActivity) || top.isFinishing() || top.isDestroyed()) {
            return false;
        }
        MainActivity wallet = (MainActivity) top;
        return wallet.getLifecycle().getCurrentState() == Lifecycle.State.RESUMED
                && wallet.isWalletTabVisible();
    }

    private static void scheduleRebuild() {
        scheduledRebuild = () -> {
            scheduledRebuild = null;
            if (!isWalletForeground() || !FissionSdkBleManage.getInstance().isConnected()) {
                return;
            }
            if (!PaySharedSecoraBridge.INSTANCE.sharedSecoraNeedsRecovery()) {
                return;
            }
            LogUtils.d(TAG, "Fission CONNECTED -> rebuilding shared SECORA");
            PaySharedSecoraBridge.INSTANCE.ensureReady(
                    () -> LogUtils.d(TAG, "shared SECORA ready after reconnect"),
                    message -> LogUtils.d(TAG, "shared SECORA rebuild failed: " + message));
        };
        MAIN.postDelayed(scheduledRebuild, REBUILD_DELAY_MS);
    }

    private static void cancelScheduled() {
        if (scheduledRebuild != null) {
            MAIN.removeCallbacks(scheduledRebuild);
            scheduledRebuild = null;
        }
    }
}
