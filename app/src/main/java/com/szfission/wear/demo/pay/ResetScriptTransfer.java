package com.szfission.wear.demo.pay;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import androidx.appcompat.app.AlertDialog;
import com.blankj.utilcode.util.ToastUtils;
import com.fission.wear.sdk.v2.FissionSdkBleManage;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;

public final class ResetScriptTransfer {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final FissionSdkBleManage BLE = FissionSdkBleManage.getInstance();
    private static String destination;
    private static byte[] expectedCrc;
    private static final Runnable TIMEOUT = () -> finish("手表存储确认超时");

    private ResetScriptTransfer() {}

    public static void confirm(Activity activity) {
        String mac = BLE.getConnectedMacAddress();
        if (!BLE.isConnected() || mac == null || mac.isEmpty()) {
            ToastUtils.showShort("请先连接手表");
            return;
        }
        if (!ChipEnvironment.isTestChip()) {
            ToastUtils.showShort("该脚本仅适用于测试芯片，请提供生产芯片脚本");
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("存储恢复出厂脚本")
                .setMessage("目标手表 " + mac + "\nCreek-Wearable / CW-S1-Pro 测试脚本，共 39 条 APDU。"
                        + "手表恢复出厂时将执行删除应用操作。请确认固件和芯片支持该脚本。")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("仅下发存储", (dialog, which) -> send(activity, mac))
                .show();
    }

    private static void send(Activity activity, String mac) {
        if (destination != null) {
            ToastUtils.showShort("正在等待手表确认");
            return;
        }
        if (!ChipEnvironment.isTestChip() || !mac.equalsIgnoreCase(BLE.getConnectedMacAddress())) {
            ToastUtils.showShort("设备或环境已变化，请重新确认");
            return;
        }
        try (DataInputStream input = new DataInputStream(
                activity.getAssets().open("reset_wearable_dsem_v1.bin"))) {
            byte[] body = new byte[1478];
            input.readFully(body);
            if (input.read() != -1) throw new IOException("Invalid script length");
            CRC32 crc = new CRC32();
            crc.update(body);
            if (crc.getValue() != 0x4EEE2145L) {
                ToastUtils.showShort("恢复出厂脚本 CRC 校验失败");
                return;
            }
            // 8704 carries the raw CRC-32/ISO-HDLC in network byte order.
            expectedCrc = ByteBuffer.allocate(4).putInt((int) crc.getValue()).array();
            destination = mac;
            MAIN.postDelayed(TIMEOUT, 30000);
            if (!BLE.sendPayResetScript(body)) {
                finish("脚本未发送，请检查连接");
                return;
            }
            ToastUtils.showShort("正在下发脚本，等待手表存储确认");
        } catch (IOException error) {
            finish("恢复出厂脚本读取失败");
        }
    }

    static void complete(Object response) {
        MAIN.post(() -> {
            if (destination == null) return;
            boolean stored = BLE.isConnected() && destination.equalsIgnoreCase(BLE.getConnectedMacAddress())
                    && response instanceof byte[] && Arrays.equals(expectedCrc, (byte[]) response);
            finish(stored ? "手表已确认存储恢复出厂脚本" : "脚本存储失败或确认信息不匹配");
        });
    }

    private static void finish(String message) {
        MAIN.removeCallbacks(TIMEOUT);
        destination = null;
        expectedCrc = null;
        ToastUtils.showShort(message);
    }
}
