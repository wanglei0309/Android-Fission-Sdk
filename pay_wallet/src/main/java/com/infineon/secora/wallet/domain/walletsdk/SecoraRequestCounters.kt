package com.infineon.secora.wallet.domain.walletsdk

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Supplies the fresh SE counter to the 2.3.2 PERF SDK's asynchronous Retrofit transport. */
object SecoraRequestCounters {
    private val pending = ConcurrentHashMap<Pair<String, String>, String>()
    private val taskCounters = ConcurrentHashMap<Pair<String, String>, String>()
    private val statusCounters = ConcurrentHashMap<Pair<String, String>, String>()

    internal fun beginStatus(reference: String, instanceId: String, counter: String): Boolean =
        statusCounters.putIfAbsent(reference to instanceId, counter) == null

    internal fun finishStatus(reference: String, instanceId: String) {
        statusCounters.remove(reference to instanceId)
    }

    @JvmStatic
    fun forStatus(reference: String?, instanceId: String?): String? =
        if (reference == null || instanceId == null) null else statusCounters[reference to instanceId]

    private val prepCounters = ConcurrentHashMap<Pair<String, String>, String>()

    internal fun beginPreparation(seId: String, instanceId: String, counter: String): Boolean =
        prepCounters.putIfAbsent(key(seId, instanceId), counter) == null

    internal fun finishPreparation(seId: String, instanceId: String) {
        prepCounters.remove(key(seId, instanceId))
    }

    @JvmStatic
    fun forPreparation(seId: String?, instanceId: String?): String? =
        if (seId == null || instanceId == null) null else prepCounters[key(seId, instanceId)]

    internal fun beginPendingTasks(seId: String, reference: String?, counter: String): Boolean =
        taskCounters.putIfAbsent(key(seId, reference.orEmpty()), counter) == null

    internal fun finishPendingTasks(seId: String, reference: String?) {
        taskCounters.remove(key(seId, reference.orEmpty()))
    }

    @JvmStatic
    fun forPendingTasks(seId: String, reference: String?): String? =
        taskCounters[key(seId, reference.orEmpty())]

    private fun key(seId: String, wearableAppInstanceId: String) =
        seId.uppercase(Locale.ROOT) to wearableAppInstanceId

    internal fun begin(seId: String, wearableAppInstanceId: String, counter: String): Boolean =
        pending.putIfAbsent(key(seId, wearableAppInstanceId), counter) == null

    internal fun finish(seId: String, wearableAppInstanceId: String) {
        pending.remove(key(seId, wearableAppInstanceId))
    }

    @JvmStatic
    fun forRequest(seId: String?, wearableAppInstanceId: String?, connected: Boolean): String? {
        if (!connected || seId == null || wearableAppInstanceId == null) return null
        return pending[key(seId, wearableAppInstanceId)]
    }
}
