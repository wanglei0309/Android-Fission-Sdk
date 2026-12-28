// SPDX-FileCopyrightText: 2025 Infineon Technologies AG
//
// SPDX-License-Identifier: MIT

package com.infineon.secora.wallet

import com.infineon.secora.wallet.logger.ApplicationLogger.Companion.getApplicationLogger
import com.infineon.secora.wallet.watch.PayCardBigDataAckTracker
import java.nio.charset.StandardCharsets

/**
 * 支付卡片应用层协议（V1.1）的手机侧流程。
 *
 * AT 的应答仍是 AT，大数据的应答仍是大数据。后一条指令是新的请求，不是上一条的应答。
 * 访问安全单元之前先发 AT+ICP:1，收到 r=1 再继续。
 */
object PayCardProtocol {

    private val logger = getApplicationLogger("PayCardProtocol")

    const val OP_ADD = 1
    const val OP_DELETE = 2
    const val OP_UPDATE = 3
    const val BANK_UNKNOWN = 0
    const val BANK_MASTERCARD = 1
    const val BANK_VISA = 2
    private const val CMD_CARD_INFO = "0701"
    private const val CMD_CARD_CLEAR = "0702"

    /** 协议第 2 节的一张展示卡。槽位由手机分配，卡号是脱敏串。 */
    data class Card(
        val slot: Int,
        val maskedPan: String,
        val nickname: String,
        val bankType: Int,
        val expiryMonth: Int,
        val expiryYear: Int,
        val isDefault: Boolean,
        /** V1.4：门户 Suspended 等映射为手表 `freeze=1`。 */
        val frozen: Boolean = false,
    )

    /** 0701H 里的一条变化。删除只使用卡号。 */
    data class Change(
        val op: Int,
        val card: Card
    )

    interface Transport {
        /** 发送 AT+cmd:content\\0，不等待下一次应答。 */
        fun sendAt(cmd: String, content: String)

        /** 发送 0701H。body 为第 8 节数据体。 */
        fun sendCardInfo(body: ByteArray)

        /** 发送 0702H，无数据体。 */
        fun sendClearAll()

        /** 发送 0703H。body 为 §10 交易记录数据体。 */
        fun sendTxn(body: ByteArray)
    }

    /**
     * 安全单元上的动作由支付模块完成。本对象只负责协议顺序。
     * 回调必须调用，否则手表会一直等结果。
     */
    interface Business {
        /** 协议 11.1：手表请求添卡。原串返回之后进入现有添卡流程，添卡过程再发 FSS 62/63/64。 */
        fun onWatchAddCard()

        /** 协议 11.2：按槽位找到卡号后，由支付模块删卡。 */
        fun onWatchDelete(slot: Int, maskedPan: String?, done: (Boolean) -> Unit)

        /** 协议 11.3：支付模块清除全部卡片。 */
        fun onWatchClear(done: (Boolean) -> Unit)

        /** 协议 4.2：用手表上传的 4 位 PIN 调用支付模块设置 PIN。 */
        fun onWatchSetPin(pin: String, done: (Boolean) -> Unit)

        /** 协议 4.4：手表 Settings 改密，支付模块 changePasscode（UC-07）。 */
        fun onWatchChangePin(oldPin: String, newPin: String, done: (Boolean) -> Unit)

        /** 协议 4.3：手表本地验 PIN 通过后，支付模块 verify/unlock（UC-02）。 */
        fun onWatchVerifyPin(pin: String, done: (Boolean) -> Unit)

        /** 协议 §12.5：FSS:75 后拉云端交易并通过 0703 下发。不需 ICP。 */
        fun onWatchRequestTransactions(slot: Int, catalogCard: Card?, done: (Boolean) -> Unit)

        /**
         * 协议第 5 节：按脱敏卡号设置默认卡。
         * 成功时 [changed] 只放默认标记发生变化的卡，每张用 op=3 下发。
         */
        fun onWatchSetDefault(maskedPan: String, done: (success: Boolean, changed: List<Card>) -> Unit)
    }

    @Volatile
    var transport: Transport? = null

    @Volatile
    var business: Business? = null

    private val catalog = LinkedHashMap<Int, Card>()
    private var lastEcho: String? = null

    /** In-memory snapshot of the last list successfully pushed to the watch (process lifetime). */
    @JvmStatic
    fun hasInMemoryCatalog(): Boolean = catalog.isNotEmpty()

    /**
     * 手表发来 AT+FSS。65/67/68 是手表请求，先原串返回，再做业务。
     * 本机刚回过的同一条不再处理，避免双方来回原串返回。
     */
    @JvmStatic
    fun onWatchFss(type: Int, status: Int) {
        val key = "$type,$status"
        if (key == lastEcho) {
            lastEcho = null
            return
        }
        when (type) {
            65 -> {
                if (status != 1) {
                    sendError()
                    return
                }
                // 11.1 第 1 步：AT+FSS:65,1 原串返回。
                echoFss(65, 1)
                business?.onWatchAddCard()
            }
            67 -> {
                if (status !in 1..6) {
                    sendError()
                    return
                }
                // 11.2 第 1 步：AT+FSS:67,slot 原串返回。
                echoFss(67, status)
                val pan = catalog[status]?.maskedPan
                runAfterIcPower(onFail = { finishDelete(status, pan, false) }) {
                    val host = business
                    if (host == null) {
                        finishDelete(status, pan, false)
                    } else {
                        host.onWatchDelete(status, pan) { success -> finishDelete(status, pan, success) }
                    }
                }
            }
            68 -> {
                if (status != 1) {
                    sendError()
                    return
                }
                // 11.3 第 1 步：AT+FSS:68,1 原串返回。
                echoFss(68, 1)
                runAfterIcPower(onFail = { finishClear(false) }) {
                    val host = business
                    if (host == null) {
                        finishClear(false)
                    } else {
                        host.onWatchClear { success -> finishClear(success) }
                    }
                }
            }
            75 -> {
                if (status !in 1..6) {
                    sendError()
                    return
                }
                echoFss(75, status)
                val host = business
                val card = catalog[status]
                if (host == null) {
                    finishTransactionSync(false)
                } else {
                    // §12.5：不要求 ICP。
                    host.onWatchRequestTransactions(status, card) { success ->
                        finishTransactionSync(success)
                    }
                }
            }
        }
    }

    /** 协议 §4：手表上传 `PIN:2/3/4`；带 `,r` 的为回显，忽略。 */
    @JvmStatic
    fun onWatchPin(fields: String) {
        val parts = fields.split(",")
        if (parts.isEmpty()) {
            return
        }
        val mode = parts[0].toIntOrNull() ?: return
        when (mode) {
            4 -> handleWatchPinChange(parts)
            2, 3 -> {
                if (parts.size != 2) {
                    return
                }
                val pin = parts[1]
                if (!pin.matches(Regex("\\d{4}"))) {
                    sendError()
                    return
                }
                when (mode) {
                    2 -> runAfterIcPower(onFail = { replyPin(2, pin, false) }) {
                        val host = business
                        if (host == null) {
                            replyPin(2, pin, false)
                        } else {
                            host.onWatchSetPin(pin) { success -> replyPin(2, pin, success) }
                        }
                    }
                    3 -> runAfterIcPower(onFail = { replyPin(3, pin, false) }) {
                        val host = business
                        if (host == null) {
                            replyPin(3, pin, false)
                        } else {
                            host.onWatchVerifyPin(pin) { success -> replyPin(3, pin, success) }
                        }
                    }
                    else -> Unit
                }
            }
            else -> Unit
        }
    }

    private fun handleWatchPinChange(parts: List<String>) {
        if (parts.size != 3) {
            return
        }
        val newPin = parts[2]
        // 应答回显 AT+PIN:4,new,r
        if ((newPin == "0" || newPin == "1") && parts[1].matches(Regex("\\d{4}"))) {
            return
        }
        val oldPin = parts[1]
        if (!oldPin.matches(Regex("\\d{4}")) || !newPin.matches(Regex("\\d{4}"))) {
            sendError()
            return
        }
        if (com.infineon.secora.wallet.watch.WatchPinWeakCheck.isWeak(newPin)) {
            replyPinChange(newPin, false)
            return
        }
        runAfterIcPower(onFail = { replyPinChange(newPin, false) }) {
            val host = business
            if (host == null) {
                replyPinChange(newPin, false)
            } else {
                host.onWatchChangePin(oldPin, newPin) { success -> replyPinChange(newPin, success) }
            }
        }
    }

    /** V1.4 §4.6：手表恢复出厂，丢弃本地对账快照，避免继续按旧表同步。 */
    @JvmStatic
    fun onFactoryResetFromWatch() {
        catalog.clear()
    }

    /** 协议第 5 节：手表发 AT+SDC:p。卡号非法时回 AT+ERR，不进支付模块。 */
    @JvmStatic
    fun onWatchSetDefault(fields: String) {
        // AT+SDC:p,r 是应答，不是新的设默认卡请求。
        if (fields.contains(",")) {
            return
        }
        val pan = fields
        if (!isMaskedPan(pan)) {
            sendError()
            return
        }
        runAfterIcPower(onFail = { replyDefault(pan, false) }) {
            val host = business
            if (host == null) {
                replyDefault(pan, false)
            } else {
                host.onWatchSetDefault(pan) { success, changed ->
                    replyDefault(pan, success)
                    if (success) {
                        // r=1 之后另发 0701H op=3，这是新的大数据请求，不是 AT+SDC 的应答。
                        pushChanges(changed.map { Change(OP_UPDATE, it) })
                    }
                }
            }
        }
    }

    /** 协议 4.1：支付模块已经设置成功后，才把 PIN 下发给手表。失败时不发送。 */
    @JvmStatic
    fun onAppPinSet(pin: String) {
        if (!pin.matches(Regex("\\d{4}"))) {
            logger.debug("onAppPinSet: PIN 不是 4 位数字，不发送 AT+PIN")
            return
        }
        if (com.infineon.secora.wallet.watch.WatchPinWeakCheck.isWeak(pin)) {
            logger.debug("onAppPinSet: 弱 PIN，不发送 AT+PIN:1")
            return
        }
        transport?.sendAt("PIN", "1,$pin")
    }

    /**
     * 协议 11.1 第 3 步和 11.4：添卡成功（FSS 63）之后，再发 0701H op=1。
     * FSS 63 已经由 [PayHostFssSync] 发送，这里只补卡片内容。
     */
    @JvmStatic
    fun pushAddedCard(card: Card) {
        if (!remember(card)) {
            logger.debug("pushAddedCard: invalid card or catalog full slot=${card.slot}")
            return
        }
        logger.debug("pushAddedCard: 0701 op=ADD slot=${card.slot} pan=${card.maskedPan}")
        pushChanges(listOf(Change(OP_ADD, card)))
    }

    /** 手表槽位 1..6；优先空槽，否则按当前列表数量。 */
    @JvmStatic
    fun slotForNewCard(localCardCount: Int): Int {
        for (slot in 1..6) {
            if (!catalog.containsKey(slot)) {
                return slot
            }
        }
        return localCardCount.coerceIn(1, 6)
    }

    /**
     * 以云端/ App 列表为准同步手表。若与本地 [catalog]（上次成功下发快照）不一致，则
     * 先 [clearWatchAndPushFullCloudList]（0702 + 全量 op=1），否则走增量 [reconcileAndPush]。
     */
    @JvmStatic
    fun syncCloudListToWatch(desired: List<Card>) {
        if (desired.isEmpty()) {
            logger.debug("syncCloudListToWatch: desired empty, 0702 only")
            catalog.clear()
            transport?.sendClearAll()
            com.infineon.secora.wallet.watch.WatchCardListSyncCoordinator.markDirty("syncCloud_empty_0702")
            return
        }
        if (isCloudWatchListConflict(desired)) {
            if (catalog.isEmpty()) {
                pushFullAddOnlyFireAndForget(desired)
            } else {
                clearWatchAndPushFullCloudList(desired)
            }
        } else {
            reconcileAndPush(desired)
        }
    }

    /**
     * 与 [syncCloudListToWatch] 相同逻辑，但每包 0701/0702 等待手表 ACK 后再改 [catalog]。
     * 供 [com.infineon.secora.wallet.watch.WatchCardListSyncCoordinator] 使用。
     */
    suspend fun syncCloudListToWatchAwaitAck(desired: List<Card>): Boolean {
        if (desired.isEmpty()) {
            logger.debug("syncCloudListToWatchAwaitAck: desired empty, 0702")
            if (!PayCardBigDataAckTracker.sendClearAllAndAwait()) {
                return false
            }
            catalog.clear()
            return true
        }
        return if (isCloudWatchListConflict(desired)) {
            if (catalog.isEmpty()) {
                pushFullAddOnlyAwaitAck(desired)
            } else {
                clearWatchAndPushFullCloudListAwaitAck(desired)
            }
        } else {
            reconcileAndPushAwaitAck(desired)
        }
    }

    /**
     * 本地 catalog 与云端列表是否可能和手表展示不一致（含 catalog 为空、槽位/卡号/字段不一致）。
     */
    @JvmStatic
    fun isCloudWatchListConflict(desired: List<Card>): Boolean {
        val target = desired.take(6).sortedBy { it.slot }
        if (catalog.isEmpty()) {
            return true
        }
        if (catalog.size != target.size) {
            return true
        }
        for (card in target) {
            val atSlot = catalog[card.slot]
            if (atSlot == null || atSlot.maskedPan != card.maskedPan || !sameWatchContent(atSlot, card)) {
                return true
            }
        }
        val desiredPans = target.map { it.maskedPan }.toSet()
        return catalog.values.any { it.maskedPan !in desiredPans }
    }

    /** 0702 清空手表展示后，按云端列表全量 op=1 写入；BLE 队列顺序保证先清后增。 */
    @JvmStatic
    fun clearWatchAndPushFullCloudList(desired: List<Card>) {
        val target = desired.take(6).sortedBy { it.slot }
        logger.debug(
            "clearWatchAndPushFullCloudList: 0702 then ${target.size}x op=1 " +
                target.joinToString { "s${it.slot}:${it.maskedPan.takeLast(4)}" }
        )
        catalog.clear()
        transport?.sendClearAll()
        val changes = target.map { Change(OP_ADD, it) }
        changes.chunked(6).forEach { chunk -> pushChanges(chunk) }
    }

    /**
     * 以期望列表为准与 [catalog] 对账：先删手表上多出的卡，再按 op=1/op=3 对齐槽位与内容。
     * 槽位由调用方按 App 列表顺序分配，不使用「猜空槽」。
     */
    @JvmStatic
    fun reconcileAndPush(desired: List<Card>) {
        if (desired.isEmpty()) {
            logger.debug("reconcileAndPush: desired empty")
            return
        }
        if (desired.size > 6) {
            logger.debug("reconcileAndPush: more than 6 cards, only first 6")
        }
        val target = desired.take(6).sortedBy { it.slot }
        val desiredPans = target.map { it.maskedPan }.toSet()
        val changes = ArrayList<Change>()
        catalog.values.forEach { existing ->
            if (existing.maskedPan !in desiredPans) {
                changes.add(
                    Change(
                        OP_DELETE,
                        Card(0, existing.maskedPan, "", BANK_UNKNOWN, 1, 0, false),
                    ),
                )
            }
        }
        for (card in target) {
            val byPan = catalog.entries.find { it.value.maskedPan == card.maskedPan }
            when {
                byPan == null -> changes.add(Change(OP_ADD, card))
                byPan.key != card.slot -> {
                    changes.add(
                        Change(
                            OP_DELETE,
                            Card(0, card.maskedPan, "", BANK_UNKNOWN, 1, 0, false),
                        ),
                    )
                    changes.add(Change(OP_ADD, card))
                }
                !sameWatchContent(byPan.value, card) -> changes.add(Change(OP_UPDATE, card))
            }
        }
        if (changes.isEmpty()) {
            logger.debug("reconcileAndPush: already in sync")
            return
        }
        logger.debug(
            "reconcileAndPush: desired=${target.size} changes=${changes.size} " +
                "ops=${changes.joinToString { "${it.op}@${it.card.slot}" }}"
        )
        changes.chunked(6).forEach { chunk -> pushChanges(chunk) }
    }

    private suspend fun reconcileAndPushAwaitAck(desired: List<Card>): Boolean {
        if (desired.isEmpty()) {
            return true
        }
        val target = desired.take(6).sortedBy { it.slot }
        val desiredPans = target.map { it.maskedPan }.toSet()
        val changes = ArrayList<Change>()
        catalog.values.forEach { existing ->
            if (existing.maskedPan !in desiredPans) {
                changes.add(
                    Change(
                        OP_DELETE,
                        Card(0, existing.maskedPan, "", BANK_UNKNOWN, 1, 0, false),
                    ),
                )
            }
        }
        for (card in target) {
            val byPan = catalog.entries.find { it.value.maskedPan == card.maskedPan }
            when {
                byPan == null -> changes.add(Change(OP_ADD, card))
                byPan.key != card.slot -> {
                    changes.add(
                        Change(
                            OP_DELETE,
                            Card(0, card.maskedPan, "", BANK_UNKNOWN, 1, 0, false),
                        ),
                    )
                    changes.add(Change(OP_ADD, card))
                }
                !sameWatchContent(byPan.value, card) -> changes.add(Change(OP_UPDATE, card))
            }
        }
        if (changes.isEmpty()) {
            logger.debug("reconcileAndPushAwaitAck: already in sync")
            return true
        }
        for (chunk in changes.chunked(6)) {
            if (!pushChangesAwaitAck(chunk)) {
                return false
            }
        }
        return true
    }

    private suspend fun pushFullAddOnlyAwaitAck(desired: List<Card>): Boolean {
        val target = desired.take(6).sortedBy { it.slot }
        logger.debug(
            "pushFullAddOnlyAwaitAck: skip 0702, ${target.size}x op=1 " +
                target.joinToString { "s${it.slot}:${it.maskedPan.takeLast(4)}" }
        )
        catalog.clear()
        val changes = target.map { Change(OP_ADD, it) }
        for (chunk in changes.chunked(6)) {
            if (!pushChangesAwaitAck(chunk)) {
                return false
            }
        }
        return true
    }

    private fun pushFullAddOnlyFireAndForget(desired: List<Card>) {
        val target = desired.take(6).sortedBy { it.slot }
        logger.debug("pushFullAddOnlyFireAndForget: skip 0702, ${target.size} cards")
        catalog.clear()
        val changes = target.map { Change(OP_ADD, it) }
        changes.chunked(6).forEach { chunk -> pushChanges(chunk) }
    }

    private suspend fun clearWatchAndPushFullCloudListAwaitAck(desired: List<Card>): Boolean {
        val target = desired.take(6).sortedBy { it.slot }
        val backup = catalog.toMap()
        if (!PayCardBigDataAckTracker.sendClearAllAndAwait()) {
            logger.debug("clearWatchAndPushFullCloudListAwaitAck: 0702 failed")
            return false
        }
        catalog.clear()
        val changes = target.map { Change(OP_ADD, it) }
        for (chunk in changes.chunked(6)) {
            if (!pushChangesAwaitAck(chunk)) {
                catalog.clear()
                backup.forEach { (slot, card) -> catalog[slot] = card }
                logger.debug("clearWatchAndPushFullCloudListAwaitAck: 0701 failed, restored catalog")
                return false
            }
        }
        return true
    }

    private suspend fun pushChangesAwaitAck(changes: List<Change>): Boolean {
        if (changes.isEmpty() || changes.size > 6) {
            logger.debug("pushChangesAwaitAck: 条数必须是 1..6")
            return false
        }
        val body = encodeCardInfo(changes) ?: return false
        val msSinceFss63 = if (PayHostFssSync.lastFss63AtMs > 0L) {
            System.currentTimeMillis() - PayHostFssSync.lastFss63AtMs
        } else {
            -1L
        }
        PayCardWatchDiag.on0701Outbound(body, formatCatalogSummary(), msSinceFss63)
        if (!PayCardBigDataAckTracker.sendCardInfoAndAwait(body)) {
            logger.debug("pushChangesAwaitAck: no 8701")
            return false
        }
        applyCatalogChanges(changes)
        return true
    }

    private fun applyCatalogChanges(changes: List<Change>) {
        changes.forEach { change ->
            if (change.op == OP_DELETE) {
                catalog.entries.removeAll { it.value.maskedPan == change.card.maskedPan }
            } else {
                remember(change.card)
            }
        }
    }

    private fun sameWatchContent(a: Card, b: Card): Boolean =
        a.maskedPan == b.maskedPan &&
            a.nickname == b.nickname &&
            a.bankType == b.bankType &&
            a.expiryMonth == b.expiryMonth &&
            a.expiryYear == b.expiryYear &&
            a.isDefault == b.isDefault &&
            a.frozen == b.frozen

    /** 协议 11.4：同一次列表变化里的新增、删除、内容更新放在同一条 0701H。 */
    @JvmStatic
    fun pushChanges(changes: List<Change>) {
        if (changes.isEmpty() || changes.size > 6) {
            logger.debug("pushChanges: 条数必须是 1..6")
            return
        }
        val body = encodeCardInfo(changes) ?: return
        val msSinceFss63 = if (PayHostFssSync.lastFss63AtMs > 0L) {
            System.currentTimeMillis() - PayHostFssSync.lastFss63AtMs
        } else {
            -1L
        }
        PayCardWatchDiag.on0701Outbound(body, formatCatalogSummary(), msSinceFss63)
        applyCatalogChanges(changes)
        transport?.sendCardInfo(body)
        com.infineon.secora.wallet.watch.WatchCardListSyncCoordinator.markDirty("pushChanges_fire_and_forget")
    }

    /** App 自己删卡完成后的 11.2 第 3、4 步。没有手表的 67 请求。 */
    @JvmStatic
    fun onAppDeleteFinished(slot: Int, maskedPan: String, success: Boolean) {
        finishDelete(slot, maskedPan, success)
    }

    /** App 自己清空完成后的 11.3 第 3、4 步。 */
    @JvmStatic
    fun onAppClearFinished(success: Boolean) {
        finishClear(success)
    }

    private fun finishDelete(slot: Int, maskedPan: String?, success: Boolean) {
        if (slot !in 1..6) {
            return
        }
        if (success && isMaskedPan(maskedPan)) {
            // 71 表示支付模块已删完。手表展示要等 0701H op=2 的 8701H。
            sendFss(71, slot)
            val card = Card(slot, maskedPan!!, "", BANK_UNKNOWN, 1, 0, false)
            pushChanges(listOf(Change(OP_DELETE, card)))
        } else {
            sendFss(72, slot)
        }
    }

    private fun finishClear(success: Boolean) {
        if (success) {
            sendFss(73, 1)
            catalog.clear()
            // 73 之后另发 0702H。8702H 之后手表才清展示。
            transport?.sendClearAll()
        } else {
            sendFss(74, 1)
        }
    }

    /** §12.5：0703/8703 完成后通知手表业务结果。 */
    private fun finishTransactionSync(success: Boolean) {
        sendFss(if (success) 76 else 77, 1)
    }

    private fun replyPin(mode: Int, pin: String, success: Boolean) {
        transport?.sendAt("PIN", "$mode,$pin,${if (success) 1 else 0}")
    }

    private fun replyPinChange(newPin: String, success: Boolean) {
        transport?.sendAt("PIN", "4,$newPin,${if (success) 1 else 0}")
    }

    private fun replyDefault(maskedPan: String, success: Boolean) {
        transport?.sendAt("SDC", "$maskedPan,${if (success) 1 else 0}")
    }

    private fun echoFss(type: Int, status: Int) {
        lastEcho = "$type,$status"
        sendFss(type, status)
    }

    private fun sendFss(type: Int, status: Int) {
        transport?.sendAt("FSS", "$type,$status")
    }

    private fun sendError() {
        transport?.sendAt("ERR", "INVAL PARA")
    }

    /** 协议第 11 节：访问支付 IC 前先 AT+ICP:1，r=1 才继续。失败时仍要给手表结果。 */
    private fun runAfterIcPower(onFail: () -> Unit, block: () -> Unit) {
        PayHostFssSync.requestPaymentIcPower { powered ->
            if (powered) {
                block()
            } else {
                logger.debug("支付 IC 未上电，按失败结束本次业务")
                onFail()
            }
        }
    }

    @JvmStatic
    fun formatCatalogSummary(): String =
        catalog.entries.sortedBy { it.key }.joinToString { (slot, c) ->
            "s$slot:${c.maskedPan.takeLast(4)} bank=${c.bankType} def=${c.isDefault}"
        }

    private fun remember(card: Card): Boolean {
        if (card.slot !in 1..6 || !isMaskedPan(card.maskedPan)) {
            return false
        }
        if (catalog.size >= 6 && !catalog.containsKey(card.slot)) {
            return false
        }
        catalog[card.slot] = card
        return true
    }

    private fun isMaskedPan(pan: String?): Boolean {
        return pan != null && pan.length in 1..19 && !pan.contains(",") && !pan.contains("\u0000")
    }

    /**
     * 0701H 数据体：版本 0，条数 N，然后每条一种结构。
     * op=1/3 带槽位、银行、默认标记、有效期、卡号和昵称。op=2 只带卡号。
     */
    private fun encodeCardInfo(changes: List<Change>): ByteArray? {
        val records = ArrayList<ByteArray>()
        for (change in changes) {
            val record = encodeRecord(change) ?: return null
            records.add(record)
        }
        var size = 2
        records.forEach { size += it.size }
        val body = ByteArray(size)
        body[0] = 0
        body[1] = changes.size.toByte()
        var offset = 2
        for (record in records) {
            System.arraycopy(record, 0, body, offset, record.size)
            offset += record.size
        }
        return body
    }

    private fun encodeRecord(change: Change): ByteArray? {
        val pan = change.card.maskedPan.toByteArray(StandardCharsets.UTF_8)
        if (!isMaskedPan(change.card.maskedPan) || pan.size !in 1..19) {
            return null
        }
        if (change.op == OP_DELETE) {
            val record = ByteArray(3 + pan.size)
            record[0] = (2 + pan.size).toByte()
            record[1] = OP_DELETE.toByte()
            record[2] = pan.size.toByte()
            System.arraycopy(pan, 0, record, 3, pan.size)
            return record
        }
        if (change.op != OP_ADD && change.op != OP_UPDATE) {
            return null
        }
        if (change.card.slot !in 1..6 || change.card.expiryMonth !in 1..12 || change.card.expiryYear !in 0..99) {
            return null
        }
        val name = change.card.nickname.toByteArray(StandardCharsets.UTF_8)
        if (name.size > 20 || change.card.nickname.contains("\u0000")) {
            return null
        }
        val record = ByteArray(10 + pan.size + name.size)
        record[0] = (9 + pan.size + name.size).toByte()
        record[1] = change.op.toByte()
        record[2] = change.card.slot.toByte()
        record[3] = change.card.bankType.toByte()
        record[4] = if (change.card.isDefault) 1 else 0
        record[5] = if (change.card.frozen) 1 else 0
        record[6] = change.card.expiryMonth.toByte()
        record[7] = change.card.expiryYear.toByte()
        record[8] = pan.size.toByte()
        System.arraycopy(pan, 0, record, 9, pan.size)
        record[9 + pan.size] = name.size.toByte()
        System.arraycopy(name, 0, record, 10 + pan.size, name.size)
        return record
    }
}
