package com.boringdroid.systemui.view

import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.ImageView
import android.widget.TextView
import com.boringdroid.systemui.GlobalSystemUIContext
import com.boringdroid.systemui.R
import com.boringdroid.systemui.data.DesktopNotification
import com.boringdroid.systemui.receiver.NotificationReceiver.Companion.NOTIFICATION_SBN_KEY
import com.boringdroid.systemui.receiver.NotificationReceiver.Companion.NOTIFI_CANCEL_ACTION
import com.boringdroid.systemui.utils.AppUtils
import com.boringdroid.systemui.utils.IconParserUtilities
import com.boringdroid.systemui.utils.Utils

class SingleNotificationWindow(
    context: Context,
    width: Int,
    height: Int,
    gravity: Int,
    layoutResId: Int,
    typeParam: Int
)
    : AbsTopPopWindow(context, width, height, gravity, layoutResId, typeParam) {

    companion object {
        const val SINGLE_NOTIFICATION_WINDOW_PADDING = 0
        const val TAG:String = "SingleNotificationWindow"
        const val FADE_AUTO_DELAY = 8000
        private const val FADE_OUT_DURATION = 300L
    }

    override fun isWindowFocusable(): Boolean = false

    var systemUIContext: Context? = null
    private var nm: NotificationManager? = null
    private var notification: DesktopNotification? = null
    private var iconIv: ImageView? = null
    private var nameTv: TextView? = null
    private var titleTv: TextView? = null
    private var contentTv: TextView? = null
    private var closeIv: ImageView? = null
    private var closing = false

    private val autoDismissRunnable = Runnable {
        if (!isShowing()) {
            return@Runnable
        }
        fadeOutAndDismiss()
    }

    override fun showPopupWindow() {
        super.showPopupWindow()
        initViews()
        val systemService = (systemUIContext
            ?: runCatching { GlobalSystemUIContext.getContext() }.getOrNull())
            ?.getSystemService(Context.NOTIFICATION_SERVICE)
        if (systemService is NotificationManager) {
            nm = systemService
        }
    }

    private fun initViews() {
        iconIv = mContentView?.findViewById(R.id.image_icon)
        nameTv = mContentView?.findViewById(R.id.tv_name)
        titleTv = mContentView?.findViewById(R.id.tv_title)
        contentTv = mContentView?.findViewById(R.id.tv_content)
        closeIv = mContentView?.findViewById(R.id.iv_close)
        mContentView?.findViewById<View>(R.id.root)?.setOnClickListener {
            onNotificationClick()
        }
        closeIv?.setOnClickListener {
            onCloseClick()
        }
        Utils.setBackgroundBlurRadius(mContentView?.findViewById(R.id.root_blur), 80, 10f)
    }

    fun postNotificaton(sbn: DesktopNotification?) {
        if (sbn == null) {
            return
        }
        notification = sbn
        val content = getContentView()
        if (!isShowing() || content == null || !content.isAttachedToWindow) {
            // 上次淡出还没结束时旧视图还在，先彻底移除再重新显示
            if (isShowing()) {
                dismissImmediately()
            }
            closing = false
            showPopupWindow()
            runWindowAnim(WindowGravity.right, true)
        } else {
            // 横幅还在显示（或正在淡出）时又来了新通知：复用窗口并重置自动消失计时
            if (closing) {
                content.animate().cancel()
                closing = false
            }
            content.alpha = 1f
        }
        bindNotification(sbn)
        handler.removeCallbacks(autoDismissRunnable)
        handler.postDelayed(autoDismissRunnable, FADE_AUTO_DELAY.toLong())
    }

    private fun bindNotification(sbn: DesktopNotification) {
        val context = getContext()
        val packageName = sbn.packageName.orEmpty()
        val label = sbn.name?.takeIf { it.isNotEmpty() }
            ?: AppUtils.getPackageLabel(context, packageName)
        val icon = IconParserUtilities(context).getPackageThemedIcon(packageName)
            ?: AppUtils.getAppIcon(context, packageName)
        iconIv?.setImageDrawable(icon)
        nameTv?.text = label
        titleTv?.text = sbn.title?.takeIf { it.isNotEmpty() } ?: label
        contentTv?.text = sbn.notificationText?.takeIf { it.isNotEmpty() } ?: sbn.content.orEmpty()
        // 只有可清除通知才展示关闭按钮，避免常驻通知看起来可被关闭
        closeIv?.visibility = if (sbn.isClearable) View.VISIBLE else View.GONE
    }

    private fun onNotificationClick() {
        val current = notification ?: return
        val contentIntent = current.contentIntent ?: run {
            dismiss()
            return
        }
        if (sendPendingIntent(contentIntent) && current.isClearable) {
            cancelNotification(current)
        }
        dismiss()
    }

    private fun onCloseClick() {
        val current = notification
        dismiss()
        if (current?.isClearable == true) {
            cancelNotification(current)
        }
    }

    private fun sendPendingIntent(pendingIntent: PendingIntent): Boolean {
        return try {
            val options = ActivityOptions.makeBasic()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                options.setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                )
            }
            val displayId = getContext().display?.displayId
            if (displayId != null && displayId != Display.INVALID_DISPLAY) {
                options.launchDisplayId = displayId
            }
            val sendContext = systemUIContext
                ?: runCatching { GlobalSystemUIContext.getContext() }.getOrNull()
                ?: getContext()
            pendingIntent.send(sendContext, 0, null, null, null, null, options.toBundle())
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "PendingIntent was canceled", e)
            false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send PendingIntent", e)
            false
        }
    }

    private fun cancelNotification(sbn: DesktopNotification) {
        // 按 key 交给 NotificationListenerService 取消，和通知面板保持一致
        val key = sbn.key
        if (!key.isNullOrEmpty()) {
            getContext().sendBroadcast(Intent(NOTIFI_CANCEL_ACTION).putExtra(NOTIFICATION_SBN_KEY, key))
        } else {
            nm?.cancel(sbn.id)
        }
    }

    private fun fadeOutAndDismiss() {
        handler.removeCallbacks(autoDismissRunnable)
        if (!isShowing()) {
            closing = false
            return
        }
        val content = getContentView()
        if (content == null || !content.isAttachedToWindow) {
            dismissImmediately()
            return
        }
        if (closing) {
            return
        }
        closing = true
        content.animate().cancel()
        content.animate()
            .alpha(0f)
            .setDuration(FADE_OUT_DURATION)
            .setInterpolator(AccelerateDecelerateInterpolator())
            .withEndAction {
                if (closing) {
                    dismissImmediately()
                    closing = false
                }
            }
            .start()
    }

    override fun dismiss() {
        fadeOutAndDismiss()
    }
}
