package com.pridefulapps.ads.core

import android.app.Activity
import android.app.Application
import android.os.Bundle

/** Feeds [HostTracker] from the Activity lifecycle and keeps each screen's ID in its saved state. */
internal class HostCallbacks(
    private val hosts: HostTracker<Activity>,
    private val onNew: (id: String) -> Unit,
    private val onRecreated: (id: String) -> Unit,
    private val onSettled: (id: String) -> Unit,
    private val onPaused: () -> Unit,
    private val onDestroyed: (activity: Activity, id: String, finishing: Boolean) -> Unit,
) : Application.ActivityLifecycleCallbacks {

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        val savedId = savedInstanceState?.getString(KEY_ID)
        hosts.onCreated(activity, savedId)
        if (savedId != null) onRecreated(savedId) else onNew(hosts.idOf(activity))
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
        outState.putString(KEY_ID, hosts.idOf(activity))
    }

    override fun onActivityStarted(activity: Activity) = hosts.onStarted(activity)

    override fun onActivityResumed(activity: Activity) {
        hosts.onResumed(activity)
        // Posted, because fragments resume after this callback and dialogs need the window.
        MainThread.post {
            if (hosts.resumed === activity) onSettled(hosts.idOf(activity))
        }
    }

    override fun onActivityPaused(activity: Activity) {
        hosts.onPaused(activity)
        onPaused()
    }

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        val id = hosts.idOf(activity)
        // Not finishing means rotation, theme change or the system: the screen comes back.
        val finishing = activity.isFinishing
        hosts.onDestroyed(activity, finishing)
        onDestroyed(activity, id, finishing)
    }

    private companion object {
        const val KEY_ID = "com.pridefulapps.ads.screen_id"
    }
}
