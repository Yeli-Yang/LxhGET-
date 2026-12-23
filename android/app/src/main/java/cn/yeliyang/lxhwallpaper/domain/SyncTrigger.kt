package cn.yeliyang.lxhwallpaper.domain

/**
 * Abstraction for sync triggers so future optional push channels (e.g. FCM flavor)
 * can plug in without modifying core sync/state/wallpaper components.
 */
interface SyncTrigger {
    fun scheduleNext(delayMinutes: Long, wifiOnly: Boolean)
    fun triggerImmediateSync(reason: String, wifiOnly: Boolean)
    fun cancelAll()
}
