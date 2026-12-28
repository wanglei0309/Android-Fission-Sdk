// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet

import android.content.Context
import com.infineon.secora.wallet.cdcvm.CdcvmApi
import com.infineon.secora.wallet.cdcvm.CdcvmOutcome
import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.ui.home.MainActivity
import com.infineon.secora.wallet.watch.AppCardListRefresh
import com.infineon.secora.wallet.watch.WatchClearAllCardsFlow
import com.infineon.secora.wallet.watch.WatchDeleteCardFlow
import com.infineon.secora.wallet.watch.WatchPinSyncStore
import com.infineon.secora.wallet.watch.WatchPinWeakCheck
import com.infineon.secora.wallet.watch.WatchSetDefaultCardFlow
import com.infineon.secora.wallet.watch.WatchTransactionSyncFlow
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ֧����ƬЭ���ҵ��ʵ�֣��ڽ����ڳ�פ��
 *
 * �ֱ� PIN��Ĭ�Ͽ��Ȳ�������ǰ Fragment�������ֱ�����������ͨ�� [watchAddCardHandler] �������б�ҳ��
 */
object PayCardBusinessHost : PayCardProtocol.Business {

    private val logger = getApplicationLogger("PayCardBusinessHost")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var foregroundMainActivity: WeakReference<MainActivity>? = null

    @JvmStatic
    fun registerForegroundMainActivity(activity: MainActivity) {
        foregroundMainActivity = WeakReference(activity)
    }

    @JvmStatic
    fun clearForegroundMainActivity(activity: MainActivity) {
        if (foregroundMainActivity?.get() === activity) {
            foregroundMainActivity = null
        }
    }

    /**
     * Э�� 11.1������ [CardListFragment] ��ǰ̨ʱ�ɸ�ҳע�ᣬ������������+����ͬ���������̡�
     */
    @Volatile
    var watchAddCardHandler: (() -> Unit)? = null

    @JvmStatic
    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    override fun onWatchAddCard() {
        watchAddCardHandler?.invoke() ?: logger.debug("�ֱ����������б�δǰ̨������ FSS 65")
    }

    override fun onWatchDelete(slot: Int, maskedPan: String?, done: (Boolean) -> Unit) {
        val ctx = appContext
        if (ctx == null) {
            logger.debug("�ֱ�ɾ����δ attach Application")
            done(false)
            return
        }
        logger.debug("�ֱ�ɾ����slot=$slot pan=$maskedPan")
        scope.launch {
            val deletedTokenRef = withContext(Dispatchers.IO) {
                WatchDeleteCardFlow.run(ctx, slot, maskedPan)
            }
            val success = deletedTokenRef != null
            if (success) {
                AppCardListRefresh.notifyAfterCardDeleted(
                    foregroundMainActivity?.get(),
                    deletedTokenRef!!,
                )
            }
            logger.debug("�ֱ�ɾ����slot=$slot success=$success")
            done(success)
        }
    }

    override fun onWatchClear(done: (Boolean) -> Unit) {
        val ctx = appContext
        if (ctx == null) {
            logger.debug("�ֱ���գ�δ attach Application")
            done(false)
            return
        }
        scope.launch {
            val success = withContext(Dispatchers.IO) { WatchClearAllCardsFlow.run(ctx) }
            logger.debug("�ֱ���գ�success=$success")
            done(success)
        }
    }

    /**
     * Э�� 4.2��ICP �ɹ��� onboard������Ҫ��+ UC-01 setupPasscode���ٻ� AT+PIN:2,p,r��
     */
    override fun onWatchSetPin(pin: String, done: (Boolean) -> Unit) {
        val ctx = appContext
        if (ctx == null) {
            logger.debug("�ֱ� PIN��δ attach Application")
            done(false)
            return
        }
        scope.launch {
            val accepted = withContext(Dispatchers.IO) { handleWatchSetPin(ctx, pin) }
            done(accepted)
        }
    }

    override fun onWatchChangePin(oldPin: String, newPin: String, done: (Boolean) -> Unit) {
        val ctx = appContext
        if (ctx == null) {
            done(false)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { handleWatchChangePin(ctx, oldPin, newPin) }
            done(ok)
        }
    }

    /** 协议 4.3：手表支付验 PIN → App 走 UC-02 verify/unlock。 */
    override fun onWatchVerifyPin(pin: String, done: (Boolean) -> Unit) {
        val ctx = appContext
        if (ctx == null) {
            logger.debug("手表 PIN 验证：未 attach Application")
            done(false)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                val skipWearCheck = BuildConfig.SKIP_WEAR_DETECTION_ON_WATCH_PIN_VERIFY
                when (
                    val outcome = CdcvmApi.verifyPasscode(
                        ctx,
                        pin,
                        skipBodyOnCheck = skipWearCheck,
                    )
                ) {
                    is CdcvmOutcome.Success -> {
                        logger.debug(
                            "手表 PIN 验证：SE unlock 成功 (skipWearCheck=$skipWearCheck)"
                        )
                        true
                    }
                    else -> {
                        logger.debug(
                            "手表 PIN 验证：失败 ${outcome.describe()} (skipWearCheck=$skipWearCheck)"
                        )
                        false
                    }
                }
            }
            done(ok)
        }
    }

    override fun onWatchRequestTransactions(
        slot: Int,
        catalogCard: PayCardProtocol.Card?,
        done: (Boolean) -> Unit,
    ) {
        val ctx = appContext
        if (ctx == null) {
            logger.debug("�ֱ����׼�¼��δ attach Application")
            done(false)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                WatchTransactionSyncFlow.run(ctx, slot, catalogCard)
            }
            done(ok)
        }
    }

    override fun onWatchSetDefault(
        maskedPan: String,
        done: (success: Boolean, changed: List<PayCardProtocol.Card>) -> Unit,
    ) {
        val ctx = appContext
        if (ctx == null) {
            logger.debug("�ֱ���Ĭ�ϣ�δ attach Application")
            done(false, emptyList())
            return
        }
        logger.debug("�ֱ���Ĭ�ϣ�maskedPan=$maskedPan")
        scope.launch {
            val (success, changed) = WatchSetDefaultCardFlow.run(ctx, maskedPan)
            done(success, changed)
        }
    }

    /**
     * LA66Pro��App/SE ���п���ʱ�ܾ��ֱ��������� `PIN:2,p,0` ������ `PIN:1`���Ѵ�����
     */
    private suspend fun handleWatchSetPin(context: Context, pin: String): Boolean {
        if (WatchPinWeakCheck.isWeak(pin)) {
            logger.debug("手表 PIN: 弱口令，拒绝 PIN:2")
            return false
        }
        when (val state = CdcvmApi.readState(context)) {
            is CdcvmOutcome.Success -> {
                if (state.state?.needsPasscodeSetup() != true) {
                    logger.debug("�ֱ� PIN�������п���ܾ��ֱ�������ͬ�� PIN:1")
                    WatchPinSyncStore.read(context)?.let { PayCardProtocol.onAppPinSet(it) }
                    return false
                }
            }
            is CdcvmOutcome.NotConnected -> {
                logger.debug("�ֱ� PIN��${state.describe()}")
                return false
            }
            else -> Unit
        }
        val setupOk = provisionWatchPin(context, pin)
        if (setupOk) {
            WatchPinSyncStore.save(context, pin)
        }
        return setupOk
    }

    private suspend fun handleWatchChangePin(context: Context, oldPin: String, newPin: String): Boolean {
        if (WatchPinWeakCheck.isWeak(newPin)) {
            return false
        }
        com.infineon.secora.wallet.utils.helper.SecureElementScriptCoordinator.awaitIdle()
        return when (val outcome = CdcvmApi.changePasscode(context, oldPin, newPin)) {
            is CdcvmOutcome.Success -> {
                WatchPinSyncStore.save(context, newPin)
                logger.debug("手表 PIN:4 changePasscode 成功")
                true
            }
            is CdcvmOutcome.WrongPasscode -> {
                logger.debug("手表 PIN:4 旧口令错误")
                false
            }
            is CdcvmOutcome.PolicyRejected -> {
                logger.debug("手表 PIN:4 新口令被策略拒绝")
                false
            }
            else -> {
                logger.debug("手表 PIN:4 失败 ${outcome.describe()}")
                false
            }
        }
    }

    /**
     * δ provision ʱ�� onboard���� UC-01 д����
     */
    private suspend fun provisionWatchPin(context: Context, pin: String): Boolean =
        run {
            com.infineon.secora.wallet.utils.helper.SecureElementScriptCoordinator.awaitIdle()
            if (!ensureOnboardedIfNeeded(context)) {
                return@run false
            }
            when (val setup = CdcvmApi.setupPasscode(context, pin)) {
                is CdcvmOutcome.Success -> {
                    logger.debug("�ֱ� PIN��SE setupPasscode �ɹ�")
                    true
                }
                else -> {
                    logger.debug("�ֱ� PIN��setupPasscode ʧ�� ${setup.describe()}")
                    false
                }
            }
        }

    private suspend fun ensureOnboardedIfNeeded(context: Context): Boolean {
        when (val state = CdcvmApi.readState(context)) {
            is CdcvmOutcome.NotConnected -> {
                logger.debug("�ֱ� PIN��${state.describe()}")
                return false
            }
            is CdcvmOutcome.Success -> {
                if (state.state?.needsPasscodeSetup() != true) {
                    return true
                }
            }
            is CdcvmOutcome.NotProvisioned -> Unit
            else -> logger.debug("�ֱ� PIN���� CVM ${state.describe()}������ onboard")
        }
        val onboard = CdcvmApi.onboard(context)
        if (!onboard.isSuccess) {
            logger.debug("�ֱ� PIN��onboard ʧ�� ${onboard.describe()}")
            return false
        }
        return true
    }
}
