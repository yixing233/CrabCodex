package dev.codex.android

import android.view.View
import android.view.ViewTreeObserver
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import com.termux.view.TerminalView

internal class TerminalImeResize(private val view: TerminalView) {
    private val animations = mutableSetOf<WindowInsetsAnimationCompat>()
    private var settled: ViewTreeObserver.OnPreDrawListener? = null
    private var observer: ViewTreeObserver? = null
    private val attachment = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(attached: View) { }
        override fun onViewDetachedFromWindow(detached: View) { clearPending() }
    }

    init {
        view.addOnAttachStateChangeListener(attachment)
        ViewCompat.setWindowInsetsAnimationCallback(view, object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            override fun onPrepare(animation: WindowInsetsAnimationCompat) {
                if (animation.typeMask and WindowInsetsCompat.Type.ime() == 0) return
                clearPending()
                animations.add(animation)
                view.setTerminalResizeSuspended(true)
            }

            override fun onProgress(insets: WindowInsetsCompat, runningAnimations: MutableList<WindowInsetsAnimationCompat>) = insets

            override fun onEnd(animation: WindowInsetsAnimationCompat) {
                if (!animations.remove(animation) || animations.isNotEmpty()) return
                clearPending()
                settled = ViewTreeObserver.OnPreDrawListener {
                    clearPending()
                    if (animations.isEmpty()) view.setTerminalResizeSuspended(false)
                    true
                }
                observer = view.viewTreeObserver
                observer?.addOnPreDrawListener(settled)
                view.postInvalidateOnAnimation()
            }
        })
    }

    fun dispose() {
        clearPending()
        animations.clear()
        view.removeOnAttachStateChangeListener(attachment)
        ViewCompat.setWindowInsetsAnimationCallback(view, null)
    }

    private fun clearPending() {
        if (observer?.isAlive == true) settled?.let { observer?.removeOnPreDrawListener(it) }
        settled = null
        observer = null
    }
}
