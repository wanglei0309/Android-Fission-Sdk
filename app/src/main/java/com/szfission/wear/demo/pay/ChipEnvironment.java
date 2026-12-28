package com.szfission.wear.demo.pay;

import android.content.Context;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.infineon.secora.wearable.cdcvm.CdcvmCredentialProvider;
import com.infineon.secora.wearable.cdcvm.CdcvmParameters;
import java.security.interfaces.ECPublicKey;
import java.util.Properties;

public final class ChipEnvironment {
    private static final String KEY = "CDCVM_ENVIRONMENT";
    private static volatile String selected = "ALL";

    private ChipEnvironment() {}

    static boolean isTestChip() {
        return "ALL".equals(selected);
    }

    public static void initialize(Context context) {
        selected = context.getSharedPreferences("secora_chip", Context.MODE_PRIVATE)
                .getString(KEY, "ALL");
    }

    public static Properties applySelection(Properties properties) {
        if (properties != null) properties.setProperty(KEY, selected);
        return properties;
    }

    public static void bind(TextView button) {
        Context context = button.getContext();
        String[] labels = {"测试芯片（ALL）", "生产芯片（PROD）"};
        button.setText("支付 SE 环境 · " + labels["PROD".equals(selected) ? 1 : 0]);
        button.setOnClickListener(view -> new AlertDialog.Builder(context)
                .setTitle("选择 SE 芯片环境（钱包服务 PERF）")
                .setSingleChoiceItems(labels, "PROD".equals(selected) ? 1 : 0, (dialog, index) -> {
                    String target = index == 1 ? "PROD" : "ALL";
                    dialog.dismiss();
                    if (target.equals(selected)) return;
                    Properties properties = CdcvmParameters.read(context);
                    if (properties != null) properties.setProperty(KEY, target);
                    ECPublicKey key = properties == null ? null : CdcvmParameters.caPublicKey(properties);
                    if (key == null || !target.equals(CdcvmParameters.environment(properties))
                            || properties.getProperty(target + "_SELECT_ISD_APDU", "").trim().isEmpty()) {
                        android.widget.Toast.makeText(context, "芯片环境配置无效", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    CdcvmCredentialProvider.configureCaPublicKey(key);
                    selected = target;
                    context.getSharedPreferences("secora_chip", Context.MODE_PRIVATE).edit()
                            .putString(KEY, target).apply();
                    button.setText("支付 SE 环境 · " + labels[index]);
                })
                .setNegativeButton(android.R.string.cancel, null).show());
    }
}
