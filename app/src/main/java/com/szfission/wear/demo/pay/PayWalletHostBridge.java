package com.szfission.wear.demo.pay;

import android.content.Context;
import android.bluetooth.BluetoothDevice;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.blankj.utilcode.util.LogUtils;
import com.fission.wear.sdk.v2.FissionSdkBleManage;
import com.fission.wear.sdk.v2.pay.FissionPayCallback;
import com.fission.wear.sdk.v2.pay.FissionPayManage;
import com.fission.wear.sdk.v2.pay.FissionPaySession;
import com.infineon.secora.iwearable.IOdmSharedLink;
import com.infineon.secora.iwearable.IWearable;
import com.infineon.secora.wallet.PayHostFssSync;
import com.infineon.secora.wallet.PaySharedSecoraBridge;
import com.infineon.secora.wallet.domain.wearable.ble.BluetoothStateManager;
import com.infineon.secora.wearable.util.CPLCData;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 在 Fission 主 BLE 上建立 SECORA 通道并注册到 pay_wallet {@link BluetoothStateManager}。
 */
public final class PayWalletHostBridge {

    private static final String TAG = "PayWalletHostBridge";
    private static final long IC_POWER_TIMEOUT_MS = 5_000L;
    private static final long CPLC_RETRY_DELAY_MS = 800L;
    private static final int CPLC_ATTEMPTS = 2;

    private PayWalletHostBridge() {
    }

    public interface PrepareCallback {
        void onReady(FissionPaySession session);

        void onFailure(String message);
    }

    public static void prepareSharedSecoraChannel(Context context, PrepareCallback callback) {
        if (callback == null) {
            return;
        }
        releaseStaleSharedLink();
        if (!FissionSdkBleManage.getInstance().isConnected()) {
            callback.onFailure("Fission 主 BLE 未连接");
            return;
        }
        FissionSdkBleManage.getInstance().awaitHostBleTransportIdle(6_000L);
        FissionPayManage.getInstance().connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
            @Override
            public void onSuccess(FissionPaySession session) {
                IWearable wearable = session != null ? session.getWearable() : null;
                if (!(wearable instanceof IOdmSharedLink)) {
                    callback.onFailure("SECORA ODM 链路无效");
                    return;
                }
                String mac = resolveMac(session);
                if (TextUtils.isEmpty(mac)) {
                    callback.onFailure("未获取到手表 MAC");
                    return;
                }
                registerWithChipSeId(context, session, wearable, mac, callback);
            }

            @Override
            public void onFailure(int code, String message) {
                callback.onFailure(message != null ? message : ("错误码 " + code));
            }
        });
    }

    private static void registerWithChipSeId(Context context, FissionPaySession session,
                                             IWearable wearable, String mac,
                                             PrepareCallback callback) {
        Handler handler = new Handler(Looper.getMainLooper());
        AtomicBoolean proceeded = new AtomicBoolean(false);
        Runnable fetch = () -> {
            if (proceeded.compareAndSet(false, true)) {
                fetchChipSeId(context, session, wearable, mac, callback, CPLC_ATTEMPTS);
            }
        };
        handler.postDelayed(() -> {
            LogUtils.d(TAG, "AT+ICP:1 无应答，超时后直接读取 CPLC");
            fetch.run();
        }, IC_POWER_TIMEOUT_MS);
        PayHostFssSync.requestPaymentIcPower(powered -> {
            LogUtils.d(TAG, "支付 IC 上电结果 powered=" + powered);
            handler.removeCallbacksAndMessages(null);
            handler.post(fetch);
        });
    }

    private static void fetchChipSeId(Context context, FissionPaySession session,
                                      IWearable wearable, String mac,
                                      PrepareCallback callback, int attemptsLeft) {
        FissionPayManage.getInstance().fetchCplcData(context, session, new FissionPayCallback<CPLCData>() {
            @Override
            public void onSuccess(CPLCData cplc) {
                if (!isCurrentWearable(wearable, mac)) {
                    callback.onFailure("支付设备已切换或断开");
                    return;
                }
                String seId = cplc != null ? cplc.getSeIdHex() : null;
                LogUtils.d(TAG, "CPLC 读取成功 seId=" + seId);
                BluetoothStateManager.INSTANCE.registerHostProtocol(wearable, mac, seId);
                callback.onReady(session);
            }

            @Override
            public void onFailure(int code, String message) {
                if (!isCurrentWearable(wearable, mac)) {
                    callback.onFailure("支付设备已切换或断开");
                    return;
                }
                LogUtils.d(TAG, "CPLC 读取失败 code=" + code + " msg=" + message + " 剩余重试=" + (attemptsLeft - 1));
                if (attemptsLeft > 1) {
                    new Handler(Looper.getMainLooper()).postDelayed(
                            () -> fetchChipSeId(context, session, wearable, mac, callback, attemptsLeft - 1),
                            CPLC_RETRY_DELAY_MS);
                    return;
                }
                BluetoothStateManager.INSTANCE.registerHostProtocol(wearable, mac, null);
                callback.onReady(session);
            }
        });
    }

    /**
     * 重建共享 SECORA 后，从当前设备重新读取芯片标识。
     */
    public static void ensureSharedSecoraChannel(
            Context context,
            Runnable onReady,
            java.util.function.Consumer<String> onFailure) {
        if (context == null || onReady == null || onFailure == null) {
            return;
        }
        IWearable active = BluetoothStateManager.INSTANCE.getActiveProtocol();
        String liveMac = resolveMac(null);
        if (active instanceof IOdmSharedLink
                && active.isConnected()
                && FissionSdkBleManage.getInstance().isConnected()
                && !TextUtils.isEmpty(liveMac)) {
            String protocolMac = resolveProtocolBluetoothMac(active);
            if (!TextUtils.isEmpty(protocolMac)
                    && liveMac.trim().equalsIgnoreCase(protocolMac.trim())) {
                onReady.run();
                return;
            }
            LogUtils.d(TAG, "ensureSharedSecoraChannel: live MAC " + liveMac
                    + " differs from active SECORA " + protocolMac + ", rebuilding");
            releaseStaleSharedLink();
        }
        releaseStaleSharedLink();
        if (!FissionSdkBleManage.getInstance().isConnected()) {
            onFailure.accept("Fission 主 BLE 未连接");
            return;
        }
        FissionSdkBleManage.getInstance().awaitHostBleTransportIdle(8_000L);
        FissionPayManage.getInstance().connectOverFissionBle(context, new FissionPayCallback<FissionPaySession>() {
            @Override
            public void onSuccess(FissionPaySession session) {
                IWearable wearable = session != null ? session.getWearable() : null;
                if (!(wearable instanceof IOdmSharedLink)) {
                    onFailure.accept("SECORA ODM 链路无效");
                    return;
                }
                String mac = resolveMac(session);
                if (TextUtils.isEmpty(mac)) {
                    onFailure.accept("未获取到手表 MAC");
                    return;
                }
                registerWithChipSeId(context, session, wearable, mac, new PrepareCallback() {
                    @Override
                    public void onReady(FissionPaySession readySession) {
                        onReady.run();
                    }
                    @Override
                    public void onFailure(String message) {
                        onFailure.accept(message);
                    }
                });
            }

            @Override
            public void onFailure(int code, String message) {
                onFailure.accept(message != null ? message : ("错误码 " + code));
            }
        });
    }

    public static void registerPaySharedSecoraHost(Context context) {
        Context appContext = context.getApplicationContext();
        PaySharedSecoraBridge.INSTANCE.setHost((onReady, onFail) ->
                ensureSharedSecoraChannel(appContext, onReady, onFail));
    }

    private static void releaseStaleSharedLink() {
        IWearable protocol = BluetoothStateManager.INSTANCE.getActiveProtocol();
        if (protocol instanceof IOdmSharedLink) {
            ((IOdmSharedLink) protocol).releaseSharedTransport();
        }
        BluetoothStateManager.INSTANCE.setActiveProtocol(null);
    }

    public static void releaseSharedSecoraChannel(FissionPaySession session) {
        if (session != null && session.getWearable() instanceof IOdmSharedLink) {
            ((IOdmSharedLink) session.getWearable()).releaseSharedTransport();
        }
        BluetoothStateManager.INSTANCE.setActiveProtocol(null);
    }

    private static String resolveProtocolBluetoothMac(IWearable wearable) {
        if (wearable == null) {
            return null;
        }
        try {
            java.lang.reflect.Method method = wearable.getClass().getMethod("getBluetoothDevice");
            Object device = method.invoke(wearable);
            if (device instanceof BluetoothDevice) {
                return ((BluetoothDevice) device).getAddress();
            }
        } catch (ReflectiveOperationException ignored) {
            // shared link may expose device via session only
        }
        return null;
    }

    private static boolean isCurrentWearable(IWearable wearable, String mac) {
        return wearable.isConnected() && mac.equalsIgnoreCase(resolveMac(null));
    }

    private static String resolveMac(FissionPaySession session) {
        BluetoothDevice device = session != null ? session.getDevice() : null;
        if (device == null) {
            device = FissionSdkBleManage.getInstance().getConnectedBleDevice();
        }
        String mac = device != null ? device.getAddress() : null;
        if (TextUtils.isEmpty(mac)) {
            mac = FissionSdkBleManage.getInstance().getConnectedMacAddress();
        }
        if (!TextUtils.isEmpty(mac)) {
            return mac.trim().toUpperCase(Locale.US);
        }
        return null;
    }
}