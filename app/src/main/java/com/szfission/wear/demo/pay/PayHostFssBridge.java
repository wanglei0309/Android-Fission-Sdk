package com.szfission.wear.demo.pay;

import com.fission.wear.sdk.v2.FissionSdkBleManage;
import com.fission.wear.sdk.v2.bean.FssStatus;
import com.fission.wear.sdk.v2.callback.FissionAtCmdResultListener;
import com.fission.wear.sdk.v2.callback.FissionBigDataCmdResultListener;
import android.content.Context;

import com.infineon.secora.wallet.PayCardBusinessHost;
import com.infineon.secora.wallet.PayCardProtocol;
import com.infineon.secora.wallet.PayCardWatchDiag;
import com.infineon.secora.wallet.watch.PayCardBigDataAckTracker;
import com.infineon.secora.wallet.watch.WatchCardListSyncCoordinator;
import com.infineon.secora.wallet.watch.WatchPayFactoryReset;
import com.infineon.secora.wallet.PayHostFssSync;
import com.szfission.wear.sdk.parse.AtCmd;

/**
 * 将 pay_wallet 添卡流程与 Fission 主 BLE 的 AT+FSS 功能开关同步对接。
 */
public final class PayHostFssBridge {

    private static Context sAppContext;

    private PayHostFssBridge() {
    }

    public static void register(Context context) {
        sAppContext = context.getApplicationContext();
        PayCardBusinessHost.INSTANCE.attach(context);
        PayCardProtocol.INSTANCE.setBusiness(PayCardBusinessHost.INSTANCE);
        PayWalletHostBridge.registerPaySharedSecoraHost(context);
        PayHostFssSync.INSTANCE.setDelegate(new PayHostFssSync.Delegate() {
            @Override
            public void notifyInfineonPayAddCardStarting() {
                FissionSdkBleManage.getInstance().notifyInfineonPayAddCardStarting();
            }

            @Override
            public void notifyInfineonPayAddCardCancelled() {
                FissionSdkBleManage.getInstance().notifyInfineonPayAddCardCancelled();
            }

            @Override
            public void notifyInfineonPayAddCardSuccess() {
                FissionSdkBleManage.getInstance().notifyInfineonPayAddCardSuccess();
            }

            @Override
            public void notifyInfineonPayAddCardFailed() {
                FissionSdkBleManage.getInstance().notifyInfineonPayAddCardFailed();
            }

            @Override
            public void sendPaymentIcPowerOn() {
                FissionSdkBleManage manage = FissionSdkBleManage.getInstance();
                if (!manage.isConnected()) {
                    PayHostFssSync.onPaymentIcPowerResult(false);
                    return;
                }
                // 勿实现 PaymentIcPowerCallback；ICP 结果由 listener#onPaymentIcPower 转发给 PayHostFssSync。
                manage.beginPaymentIcPowerRequest();
            }

            @Override
            public boolean awaitHostBleTransportIdle(long timeoutMs) {
                return FissionSdkBleManage.getInstance().awaitHostBleTransportIdle(timeoutMs);
            }
        });
        PayCardProtocol.INSTANCE.setTransport(new PayCardProtocol.Transport() {
            @Override
            public void sendAt(String cmd, String content) {
                FissionSdkBleManage.getInstance().sendAtNoWait(cmd, content);
            }

            @Override
            public void sendCardInfo(byte[] body) {
                FissionSdkBleManage.getInstance().sendPayCardInfo(body);
            }

            @Override
            public void sendClearAll() {
                FissionSdkBleManage.getInstance().sendPayCardClear();
            }

            @Override
            public void sendTxn(byte[] body) {
                FissionSdkBleManage.getInstance().sendPayCardTxn(body);
            }
        });
        FissionSdkBleManage.getInstance().addCmdResultListener(new FissionAtCmdResultListener() {
            @Override
            public void sendSuccess(String cmdId) {
            }

            @Override
            public void sendFail(String cmdId) {
                if (AtCmd.AT_CMD_ICP.equals(cmdId)) {
                    PayHostFssSync.onPaymentIcPowerResult(false);
                }
            }

            @Override
            public void onResultTimeout(String cmdId) {
            }

            @Override
            public void onResultError(String errorMsg) {
            }

            @Override
            public void onPaymentIcPower(boolean powered) {
                PayHostFssSync.onPaymentIcPowerResult(powered);
            }

            @Override
            public void fssSuccess(FssStatus fssStatus) {
                if (fssStatus != null) {
                    // 65/67/68 由协议流程原串返回后再进入支付模块。
                    PayCardProtocol.onWatchFss(fssStatus.getFssType(), fssStatus.getFssStatus());
                }
            }

            @Override
            public void onPayPin(String fields) {
                PayCardProtocol.onWatchPin(fields);
            }

            @Override
            public void onPaySetDefault(String fields) {
                PayCardProtocol.onWatchSetDefault(fields);
            }

            @Override
            public void resetDevice() {
                if (sAppContext != null) {
                    WatchPayFactoryReset.onDeviceFactoryReset(sAppContext);
                }
            }
        });
        FissionSdkBleManage.getInstance().addCmdResultListener(new FissionBigDataCmdResultListener() {
            @Override
            public void sendSuccess(String cmdId) {
            }

            @Override
            public void sendFail(String cmdId) {
            }

            @Override
            public void onResultTimeout(String cmdId) {
                if (cmdId == null) {
                    return;
                }
                if (cmdId.contains("0702")) {
                    PayCardBigDataAckTracker.onPayCardBleResult("0702", false);
                    WatchCardListSyncCoordinator.onBlePayCardAck(false, "0702");
                } else if (cmdId.contains("0703")) {
                    PayCardBigDataAckTracker.onPayCardBleResult("0703", false);
                } else if (cmdId.contains("0701")) {
                    PayCardBigDataAckTracker.onPayCardBleResult("0701", false);
                    WatchCardListSyncCoordinator.onBlePayCardAck(false, "0701");
                }
            }

            @Override
            public void onPayCardResult(String cmdId, Object data) {
                if ("0704".equals(cmdId)) {
                    ResetScriptTransfer.complete(data);
                    return;
                }
                PayCardWatchDiag.onBlePayCardSuccess(cmdId);
                PayCardBigDataAckTracker.onPayCardBleResult(cmdId, true);
                if (cmdId != null && (cmdId.contains("0701") || cmdId.contains("0702"))) {
                    WatchCardListSyncCoordinator.onBlePayCardAck(true, cmdId);
                }
            }

            @Override
            public void onResultError(String errorMsg) {
                if (errorMsg != null && errorMsg.contains("PAY_CARD_NACK|0704|")) {
                    ResetScriptTransfer.complete(null);
                    return;
                }
                PayCardWatchDiag.onBlePayCardError(errorMsg);
                if (errorMsg != null && errorMsg.contains(PayCardWatchDiag.NACK_PREFIX)) {
                    PayCardBigDataAckTracker.onPayCardNackFromError(errorMsg);
                } else if (errorMsg != null && (errorMsg.contains("0701") || errorMsg.contains("0702")
                        || errorMsg.contains("0703"))) {
                    String cmdId = "0701";
                    if (errorMsg.contains("0702")) {
                        cmdId = "0702";
                    } else if (errorMsg.contains("0703")) {
                        cmdId = "0703";
                    }
                    PayCardBigDataAckTracker.onPayCardBleResult(cmdId, false);
                    if ("0701".equals(cmdId) || "0702".equals(cmdId)) {
                        WatchCardListSyncCoordinator.onBlePayCardAck(false, cmdId);
                    }
                }
            }
        });
    }
}
