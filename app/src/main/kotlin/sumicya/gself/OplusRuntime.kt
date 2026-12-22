package sumicya.gself

import android.os.WorkSource
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val WAKELOCK_TAG = "FCMXX"
private const val WAKELOCK_OWNER = "Gself"

internal object OplusRuntime {
    private val proxyWakeLock = AtomicReference<Any?>()
    private val unfreezeMethod = AtomicReference<Method?>()
    private val unfreezeFailed = AtomicBoolean()
    private val unfreezeSucceeded = AtomicBoolean()
    private val emptyWorkSource = WorkSource()

    fun registerWakeLock(instance: Any) {
        proxyWakeLock.compareAndSet(null, instance)
    }

    fun registerUnfreezeMethod(method: Method) {
        unfreezeMethod.set(method)
    }

    fun unfreeze(packageName: String) {
        val instance = proxyWakeLock.get() ?: return
        val uid = PackageFacts.packageUid(packageName) ?: return
        val method = unfreezeMethod.get() ?: return
        try {
            if (method.parameterCount == 4) {
                method.invoke(instance, uid, emptyWorkSource, WAKELOCK_TAG, WAKELOCK_OWNER)
            } else {
                method.invoke(instance, uid, emptyWorkSource, WAKELOCK_TAG)
            }
            if (unfreezeSucceeded.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用成功：$packageName")
            }
        } catch (error: Throwable) {
            if (error is VirtualMachineError || error is ThreadDeath) throw error
            if (unfreezeFailed.compareAndSet(false, true)) {
                eventLog("Oplus unfreeze 调用失败（仅记录一次）：${error.cause ?: error}")
            }
        }
    }
}
