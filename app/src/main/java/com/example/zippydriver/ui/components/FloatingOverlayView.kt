package com.example.zippydriver.ui.components

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.toColorInt
import com.example.zippydriver.R
import kotlin.math.abs

class FloatingOverlayView(context: Context) : FrameLayout(context) {

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isMoving = false

    var onTap: (() -> Unit)? = null
    var onShow: (() -> Unit)? = null
    var onHide: (() -> Unit)? = null

    private val connectionDot: ImageView
    private val statusText: TextView
    private var isConnected = false
    private var pulseAnimator: ObjectAnimator? = null

    init {
        setBackgroundResource(R.drawable.floating_overlay_background)
        elevation = dpToPx(12).toFloat()
        clipToOutline = true
        
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val horizontalPadding = dpToPx(16)
            val verticalPadding = dpToPx(10)
            setPadding(horizontalPadding, verticalPadding, horizontalPadding + dpToPx(4), verticalPadding)
        }

        connectionDot = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dpToPx(8), dpToPx(8)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        container.addView(connectionDot)

        statusText = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, 
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginStart = dpToPx(10)
            }
            text = "Zippy Captain"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            letterSpacing = 0.01f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        container.addView(statusText)

        addView(container)
        setupTouchListener()
        
        // Initial state
        setConnectionStatus(false)
    }

    private fun createDotDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
        }
    }

    private var windowParams: WindowManager.LayoutParams? = null

    private fun setupTouchListener(): Boolean {
        setOnTouchListener { view, event ->
            val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val params = windowParams ?: return@setOnTouchListener false

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isMoving = false
                    animate().scaleX(0.96f).scaleY(0.96f).alpha(0.9f).setDuration(100).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        isMoving = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        windowManager.updateViewLayout(view, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    animate().scaleX(1.0f).scaleY(1.0f).alpha(1.0f).setDuration(100).start()
                    if (!isMoving) {
                        onTap?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
        return true
    }

    fun setConnectionStatus(connected: Boolean) {
        isConnected = connected
        val color = if (connected) "#4CAF50".toColorInt() else "#F44336".toColorInt()
        connectionDot.setImageDrawable(createDotDrawable(color))
        
        if (connected) {
            stopPulse()
        } else {
            startPulse()
        }
    }

    private fun startPulse() {
        if (pulseAnimator != null) return
        pulseAnimator = ObjectAnimator.ofFloat(connectionDot, "alpha", 1f, 0.3f).apply {
            duration = 800
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        connectionDot.alpha = 1f
    }

    fun updateStatus(status: String) {
        statusText.text = status
        
        // Highlight if it's a new request
        if (status.contains("New Ride Request", ignoreCase = true)) {
            animateStatusHighlight()
        }
    }
    
    private fun animateStatusHighlight() {
        val originalColor = Color.WHITE
        val highlightColor = "#FFEB3B".toColorInt() // Yellow
        
        ValueAnimator.ofArgb(originalColor, highlightColor, originalColor).apply {
            duration = 1500
            addUpdateListener { animator ->
                statusText.setTextColor(animator.animatedValue as Int)
            }
            start()
        }
    }

    fun show(windowManager: WindowManager) {
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or 
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dpToPx(20)
            y = dpToPx(100)
            windowAnimations = android.R.style.Animation_InputMethod
        }
        windowParams = params
        layoutParams = params
        try {
            windowManager.addView(this, params)
            onShow?.invoke()
            
            // Entrance animation
            alpha = 0f
            scaleX = 0.8f
            scaleY = 0.8f
            animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(AccelerateDecelerateInterpolator()).start()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun hide(windowManager: WindowManager) {
        try {
            animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(200).withEndAction {
                try {
                    windowManager.removeView(this)
                } catch (e: Exception) {}
                onHide?.invoke()
            }.start()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * context.resources.displayMetrics.density).toInt()
    }
}
