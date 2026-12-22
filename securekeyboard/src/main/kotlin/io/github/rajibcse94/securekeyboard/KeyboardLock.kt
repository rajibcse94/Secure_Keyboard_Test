package io.github.rajibcse94.securekeyboard

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.inspector.WindowInspector
import java.util.Collections
import java.util.WeakHashMap

/**
 * Stops every other on-screen keyboard from opening in this app, for all text and not only for PINs.
 *
 * Call [lock] with your Application in its onCreate. From then on, use [SecureKeyboardView] for secrets and
 * [TextKeyboardView] for ordinary text, because a normal text field no longer opens a keyboard.
 */
object KeyboardLock {
    /** Android's own switch for a window that has nothing to do with the phone's keyboard. */
    private const val NO_OTHER_KEYBOARD = WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM

    private val watched: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())

    /** Locks every screen of the app, and on Android 10 and newer every dialog too. */
    fun lock(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = lock(activity.window)

        /** Again, in case the screen changed its window flags while it was being made. */
        override fun onActivityResumed(activity: Activity) {
            lock(activity.window)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) watchForDialogs(activity.window.decorView)
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })

    /** For a dialog on Android 7 to 9: call this before showing it. */
    fun lock(window: Window) = window.addFlags(NO_OTHER_KEYBOARD)

    /** A dialog has its own window. When one opens, the window below it loses focus. */
    private fun watchForDialogs(root: View) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !watched.add(root)) return
        root.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) return@addOnWindowFocusChangeListener
            for (other in WindowInspector.getGlobalWindowViews()) {
                addWindowFlags(other, NO_OTHER_KEYBOARD)
                watchForDialogs(other)
            }
        }
    }
}
