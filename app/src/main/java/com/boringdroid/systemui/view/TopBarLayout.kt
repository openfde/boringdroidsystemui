package com.boringdroid.systemui.view

import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS
import android.app.ActivityManager
import android.app.PendingIntent
import android.app.RemoteAction
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Context.RECEIVER_EXPORTED
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.Outline
import android.graphics.Point
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.util.AttributeSet
import android.util.DisplayMetrics
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.MotionEvent.BUTTON_PRIMARY
import android.view.MotionEvent.BUTTON_SECONDARY
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextClock
import com.boringdroid.systemui.AppLoaderTask
import com.boringdroid.systemui.GlobalSystemUIContext
import com.boringdroid.systemui.R
import com.boringdroid.systemui.SystemUIOverlay
import com.boringdroid.systemui.SystemUIOverlay.Companion
import com.boringdroid.systemui.data.AppListResult
import com.boringdroid.systemui.data.DesktopNotification
import com.boringdroid.systemui.data.FdeModeResult
import com.boringdroid.systemui.data.WindowAttr
import com.boringdroid.systemui.provider.AllAppsProvider
import com.boringdroid.systemui.provider.VolumeProvider
import com.boringdroid.systemui.receiver.BatteryReceiver
import com.boringdroid.systemui.receiver.DynamicReceiver.NotificationListener
import com.boringdroid.systemui.receiver.NotificationReceiver
import com.boringdroid.systemui.receiver.NotificationReceiver.Companion.NOTIFI_ACTION
import com.boringdroid.systemui.receiver.NotificationReceiver.Companion.NOTIFI_AQUIRE_ACTION
import com.boringdroid.systemui.receiver.NotificationUpdater
import com.boringdroid.systemui.receiver.XserverHelper
import com.boringdroid.systemui.receiver.XserverHelper.SYSTEM_TRAY_REQUEST_DOCK
import com.boringdroid.systemui.receiver.XserverHelper.SYSTEM_TRAY_UNDOCK
import com.boringdroid.systemui.receiver.XserverHelper.SYSTEM_TRAY_UNDOCK_ALL
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.plugins.Plugin
import com.android.systemui.plugins.PluginDependency
import com.boringdroid.systemui.utils.AppUtils
import com.boringdroid.systemui.utils.AudioHelper
import com.boringdroid.systemui.utils.DeviceUtils
import com.boringdroid.systemui.utils.DeviceUtils.BASEURL
import com.boringdroid.systemui.utils.DeviceUtils.URL_FDEMODE
import com.boringdroid.systemui.utils.ExternalDisplayHelper
import com.boringdroid.systemui.utils.ExternalDisplayStatus
import com.boringdroid.systemui.utils.ScreenSizeUtils
import com.boringdroid.systemui.utils.TopBarContrastIcons
import com.boringdroid.systemui.utils.Utils
import com.boringdroid.systemui.view.AbsTopPopWindow.WindowDismissListener
import com.boringdroid.systemui.view.SingleNotificationWindow.Companion.SINGLE_NOTIFICATION_WINDOW_PADDING
import com.boringdroid.systemui.view.TopBarControlWindow.Companion.CONTROL_WINDOW_RADIUS
import com.boringdroid.systemui.view.TopBarControlWindow.Companion.CONTROL_WINDOW_SHADOW
import com.boringdroid.systemui.view.TopBarDisplayWindow.Companion.DISPLAY_WINDOW_RADIUS
import com.boringdroid.systemui.view.TopBarDisplayWindow.Companion.DISPLAY_WINDOW_SHADOW
import com.boringdroid.systemui.view.TopBarPowerWindow.Companion.POWER_OUTLINE_RADIUS
import com.boringdroid.systemui.view.TopBarPowerWindow.Companion.POWER_OUTLINE_SHADOW
import com.xwdz.http.QuietOkHttp
import com.xwdz.http.callback.JsonCallBack
import okhttp3.Call

class TopBarLayout(context: Context?, attrs: AttributeSet?) :
    RelativeLayout(context, attrs), View.OnClickListener, NotificationUpdater,
    TopBarControlWindow.TopbarLayoutController, NotificationListener, BatteryReceiver.BatteryListener,
    AudioHelper.OnAudioChangeListener, ExternalDisplayHelper.OnExternalDisplayEventListener {

    companion object {
        var inited: Boolean = false
        private const val EXTERNAL_DISPLAY_POLL_INTERVAL_MS = 5000L
        // 与 layout_topbar.xml 中 date_btn 的 autoSize* 属性保持一致；
        // 配置变化后按新的 scaledDensity 重新换算成 px。
        private const val CLOCK_AUTO_SIZE_MIN_SP = 10
        private const val CLOCK_AUTO_SIZE_MAX_SP = 16
        private const val CLOCK_AUTO_SIZE_STEP_SP = 1
        private const val ASSISTANT_PACKAGE = "com.fde.assistant"
        private const val ASSISTANT_SERVICE = "com.fde.assistant.service.AssistantService"
        private const val ACTION_ASSISTANT_TOGGLE = "com.fde.assistant.action.TOGGLE_PANEL"
        private const val ACTION_ASSISTANT_STATE = "com.fde.assistant.action.STATE"
        private const val EXTRA_ASSISTANT_STATE = "state"
        private const val EXTRA_ASSISTANT_DISPLAY_ID = "display_id"
    }

    var aboutWindow: AboutWindow ?= null
    private var needUpdateBattery: Boolean = false
    private var plugged: Int = 0
    private var status: Int = 0
    private var percentage: Float = 0f
    private var windowAttr: WindowAttr? = null
    private val TAG: String = "TopBarLayout"
    val SYSTEM_ALL_APP_ACTION = "system_all_app_action"
    val NET_RESTRICTED_CONNECTED = "60"
    val NETCONNECTED = "70"
    val NETLIMIT = "99"
    var systemUIContext: Context ? = null
    var notificationListener : TopBarNotificationWindow.WindowListener? = null
    var accessibilityManager: AccessibilityManager? = null
    private var imeBtn: ImageView? = null
    private var wifiBtn: ImageView? = null
    private var volumeBtn: ImageView? = null
    private var batteryBtn: ImageView? = null
    private var controlBtn: ImageView? = null
    private var displayStatusContainer: FrameLayout? = null
    private var displayStatusBtn: ImageView? = null
    private var displayStatusDot: View? = null
    private var lastExternalDisplayStatus: ExternalDisplayStatus? = null
    private var searchBtn: ImageView? = null
    private var assistantBtn: ImageView? = null
    private var homeBtn: LinearLayout? = null
    private var powerBtn: ImageView? = null
    private var desktopBtn: LinearLayout? = null
    private var systemTray: LinearLayout?= null
    private var notificationBtn: ImageView? = null
    private var dateBtn: TextClock? = null
    private var topbarScrim: View? = null
    private var topbarDivider: View? = null
    private var contrastPlugin: Plugin? = null
    private var darkDispatcher: DarkIconDispatcher? = null
    private var darkReceiverRegistered = false
    /** 还没收到 DarkIconDispatcher 时为 null，先用壁纸明暗。 */
    private var trackedDarkIntensity: Float? = null
    /** 顶栏是深色蒙层时，单色图标改成浅色；通知红点保留。 */
    private var lightGlyphs = false
    private var iconColor = 0xFF3F4650.toInt()
    private val statusIconRes = HashMap<ImageView, Int>()
    private var wallpaperListener: WallpaperManager.OnColorsChangedListener? = null
    private val darkReceiver = object : DarkIconDispatcher.DarkReceiver {
        override fun onDarkChanged(areas: ArrayList<Rect>?, darkIntensity: Float, tint: Int) {
            // tint 会被 isInArea 判成白色（视图宽度还是 0，或区域 top 不贴着屏幕顶）。
            // darkIntensity 才是 LightBarController 的结果：1 表示背后是浅色。
            Log.i(TAG, "onDarkChanged intensity=$darkIntensity tint=${Integer.toHexString(tint)} areas=${areas?.size}")
            trackedDarkIntensity = darkIntensity
            publishContrast()
        }
    }
    private var windowManager: WindowManager? = null
    private var activityManager: ActivityManager? = null
    private var notificationWindow:SingleNotificationWindow ? = null
    private var notificationsWindow:TopBarNotificationWindow? = null
    private var imeSwitchWindow:TopBarImeSwitchWindow? = null
    private var globalSearchWindow: TopBarGlobalSearchWindow? = null
    private var imm: InputMethodManager
    private val inputMethodList: MutableList<InputMethodInfo> = ArrayList()
    var overviewProvider: AllAppsProvider?= null
    var  xserverEventInputer: XserverHelper.XserverEventInputer ?= null
    var  xserverWindowInjector: XserverHelper.XserverWindowInjector ?= null
    var fdeModeResult: FdeModeResult ?= null
    private var powerWindow:TopBarPowerWindow? = null
    var controlWindow:TopBarControlWindow? = null
    private var displayWindow:TopBarDisplayWindow? = null
    private var notificationReceiver: NotificationReceiver? = null
    private var notifications: Array<DesktopNotification>? = null
    private var launcherResumeFlag: Boolean ?= false
    private var currentInputMethod :String ?= null
    val windowList: MutableList<AbsTopPopWindow> by lazy {
        mutableListOf()
    }
    private var volumeWindow:TopBarVolumeWindow? = null
    private val x11TrayImageViesList: MutableList<ImageView> = ArrayList()
    private val externalDisplayPollRunnable = object : Runnable {
        override fun run() {
            refreshExternalDisplayStatus()
//            postDelayed(this, EXTERNAL_DISPLAY_POLL_INTERVAL_MS)
        }
    }


    private var btnList: MutableList<ImageView?> ?= null

    // --- 无障碍 / 自动化状态 ---
    // contentDescription 在 layout_topbar.xml 里静态配置；
    // 这里只维护会变化的状态，由 delegate 在生成节点时读取。
    private var wifiConnected = false
    private var hasUnreadNotification = false
    private var batteryPercent = -1
    private var volumePercent = -1
    private var currentImeLabel: String? = null

    init {
        windowManager = context!!.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        activityManager = context!!.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    }

    /**
     * 给状态栏控件补机器可读的状态。
     *
     * - contentDescription：静态标识，在 layout_topbar.xml 里配置（走 strings.xml，多语言）
     * - checkable/checked：二态（Wi-Fi 是否连通、是否有未读通知），Appium 读 checked
     * - stateDescription：文本状态（电量 / 音量 / 当前输入法），TalkBack 会念出来
     */
    private fun View.bindA11yState(
        checkable: Boolean = false,
        checkedProvider: (() -> Boolean)? = null,
        stateProvider: (() -> CharSequence?)? = null,
    ) {
        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (checkable) {
                    info.isCheckable = true
                    info.isChecked = checkedProvider?.invoke() == true
                }
                stateProvider?.invoke()?.let { info.stateDescription = it }
            }
        }
    }

    fun initState() {
        imeBtn = findViewById(R.id.imeswitch_btn)
        imeBtn?.tooltipText = context.resources.getString(R.string.top_ime)
        wifiBtn = findViewById(R.id.wifi_btn)
        wifiBtn?.tooltipText = context.resources.getString(R.string.top_wifi)
        homeBtn = findViewById(R.id.desktop_btn)
        homeBtn?.tooltipText = context.resources.getString(R.string.top_home)
        dateBtn = findViewById(R.id.date_btn)
        volumeBtn = findViewById(R.id.volume_btn)
        volumeBtn?.tooltipText = context.resources.getString(R.string.top_volume)
        batteryBtn = findViewById(R.id.battery_btn)
        controlBtn = findViewById(R.id.control_btn)
        controlBtn?.tooltipText = context.resources.getString(R.string.top_control)
        displayStatusContainer = findViewById(R.id.display_status_container)
        displayStatusBtn = findViewById(R.id.display_status_btn)
        displayStatusDot = findViewById(R.id.display_status_dot)
        notificationBtn = findViewById(R.id.notifications_btn)
        notificationBtn?.tooltipText = context.resources.getString(R.string.top_message)
        powerBtn = findViewById(R.id.about_btn)
        powerBtn?.tooltipText = context.resources.getString(R.string.top_power)
        desktopBtn = findViewById(R.id.desktop_btn)
        desktopBtn?.setOnClickListener(this)
        searchBtn = findViewById(R.id.search_btn)
        searchBtn?.tooltipText = context.resources.getString(R.string.top_search)
        assistantBtn = findViewById(R.id.assistant_btn)
        assistantBtn?.tooltipText = context.resources.getString(R.string.top_assistant)
        assistantBtn?.bindA11yState(stateProvider = { assistantStateLabel })
        systemTray = findViewById(R.id.system_tray)
        btnList = mutableListOf(displayStatusBtn, imeBtn, wifiBtn, volumeBtn, batteryBtn, assistantBtn, controlBtn, powerBtn, searchBtn, notificationBtn)

        // 自动化 / 无障碍语义：二态用 checked，数值状态用 stateDescription
        wifiBtn?.bindA11yState(checkable = true, checkedProvider = { wifiConnected })
        notificationBtn?.bindA11yState(checkable = true, checkedProvider = { hasUnreadNotification })
        batteryBtn?.bindA11yState(stateProvider = { if (batteryPercent >= 0) "$batteryPercent%" else null })
        volumeBtn?.bindA11yState(stateProvider = { if (volumePercent >= 0) "$volumePercent%" else null })
        imeBtn?.bindA11yState(stateProvider = { currentImeLabel })

        registerNotification()
        registInputMethodChange()
        registerAssistantStateReceiver()
        makePowerWindow(powerBtn)
        makeControlWindow(controlBtn)
        makeDisplayWindow()
        makeNotificationWindow(notificationBtn)
        makeImeSwitchWindow(imeBtn)
        makeSingleNotiWinodw()
        makeGlobalSearchWindow(searchBtn)
        makeVolumeWindow(volumeBtn)
        btnList?.forEach{ imageView ->
            imageView?.setOnTouchListener(touchListener)
            imageView?.setOnHoverListener(hoverListener)
            imageView?.setOnClickListener(this)
        }
        inited = true
        context.sendBroadcast(Intent(NOTIFI_AQUIRE_ACTION))
//        val globalSearchRecevier = GlobalSearchRecevier()
//        val filter = IntentFilter()
//        filter.addAction(SYSTEM_ALL_APP_ACTION)
//        context.registerReceiver(globalSearchRecevier, filter, RECEIVER_EXPORTED)
//        val broadcast = PendingIntent.getBroadcast(
//            context,
//            0,
//            Intent(SYSTEM_ALL_APP_ACTION),
//            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
//        )
//        accessibilityManager =  GlobalSystemUIContext.getGlobalSystemuiContext()?.getSystemService(AccessibilityManager::class.java)
//        accessibilityManager!!.registerSystemAction(
//            RemoteAction(
//                Icon.createWithResource(context, R.drawable.icon_menu),
//                context.getString(R.string.search),
//                context.getString(R.string.search),
//                broadcast
//            ),
//            GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS)

        if(needUpdateBattery){
            onBatteryChanged(percentage, status, plugged)
        }
        initVolume()
        getFdeMode()

        wifiStatusListen();
        refreshExternalDisplayStatus()
        ExternalDisplayHelper.addListener(this)
        // Callback events are the primary update path. Poll as a safety net for HAL
        // builds that do not emit the supported/unsupported events on hotplug.
        removeCallbacks(externalDisplayPollRunnable)
        postDelayed(externalDisplayPollRunnable, EXTERNAL_DISPLAY_POLL_INTERVAL_MS)
        rememberStaticIcons()
        publishContrast()
    }

    fun getFdeMode(){
        QuietOkHttp.get(BASEURL + URL_FDEMODE)
            .setCallbackToMainUIThread(true)
            .execute(object : JsonCallBack<FdeModeResult>() {
                override fun onFailure(call: Call?, e: Exception?) {
                }

                override fun onSuccess(call: Call?, response: FdeModeResult?) {
                    fdeModeResult = response
                    Log.d(TAG, "onSuccess() called with: call = $call, response = $response")
                    makePowerWindow(powerBtn)
                }
            })
    }

    /**
     * 系统 size / density / 字体缩放变化后重建所有弹窗，
     * 让窗口尺寸与 dp/sp 按新配置重新解析；顶栏宽度已随父容器 match_parent 自适应。
     */
    fun onConfigChanged() {
        Log.d(TAG, "onConfigChanged: recreate popup windows")
        windowList.forEach { window ->
            try {
                window.dismiss()
            } catch (e: Exception) {
                Log.w(TAG, "dismiss window failed: ${e.message}")
            }
        }
        windowList.clear()
        try {
            notificationWindow?.dismiss()
        } catch (e: Exception) {
            Log.w(TAG, "dismiss notificationWindow failed: ${e.message}")
        }
        makePowerWindow(powerBtn)
        makeControlWindow(controlBtn)
        makeDisplayWindow()
        makeNotificationWindow(notificationBtn)
        makeImeSwitchWindow(imeBtn)
        makeSingleNotiWinodw()
        makeGlobalSearchWindow(searchBtn)
        makeVolumeWindow(volumeBtn)
        refreshExternalDisplayStatus()
    }

    /**
     * 系统“显示大小”（density）或“字体大小”（fontScale）变化后，按新配置重新解析顶栏自身、
     * 图标和时钟的尺寸。顶栏 View 是一次性 inflate 的，XML 里的 dp/sp 值不会自动跟随新配置，
     * 这里原地刷新，避免整体重建导致 X11 托盘等状态丢失。
     */
    fun refreshDensityDependentSizes() {
        // 注意：R.dimen 是插件包自己的资源，必须用插件 context 解析，
        // 用 systemUIContext 会抛 Resources$NotFoundException。
        val res = context?.resources ?: return
        try {
            val density = res.displayMetrics.density
            val iconSize = res.getDimension(R.dimen.topbar_icon_size).toInt()
            val iconPadding = res.getDimension(R.dimen.topbar_icon_padding).toInt()
            btnList?.forEach { iv ->
                if (iv != null) {
                    val lp = iv.layoutParams
                    lp.width = iconSize
                    lp.height = iconSize
                    iv.layoutParams = lp
                    iv.setPadding(iconPadding, iconPadding, iconPadding, iconPadding)
                }
            }
            displayStatusContainer?.layoutParams?.let { lp ->
                lp.width = iconSize
                lp.height = iconSize
                displayStatusContainer?.layoutParams = lp
            }
            displayStatusDot?.layoutParams?.let { lp ->
                val dotSize = (7 * density).toInt()
                lp.width = dotSize
                lp.height = dotSize
                if (lp is FrameLayout.LayoutParams) {
                    val margin = (3 * density).toInt()
                    lp.topMargin = margin
                    lp.marginEnd = margin
                }
                displayStatusDot?.layoutParams = lp
            }
            // 顶栏整体高度
            layoutParams?.let { lp ->
                lp.height = res.getDimension(R.dimen.top_bar_layout_height).toInt()
                layoutParams = lp
            }
            // 桌面按钮（XML 中固定 14dp x 24dp）
            desktopBtn?.layoutParams?.let { lp ->
                lp.width = (14 * density).toInt()
                lp.height = (24 * density).toInt()
                desktopBtn?.layoutParams = lp
            }
            // X11 系统托盘图标（添加时按 30dp 计算，density 变化后同步刷新）
            val traySize = (30 * density).toInt()
            x11TrayImageViesList.forEach { iv ->
                iv.layoutParams?.let { lp ->
                    lp.width = traySize
                    lp.height = traySize
                    iv.layoutParams = lp
                }
            }
            // 时钟开了 autoSizeTextType="uniform" 时，TextView.setTextSize() 是空实现；
            // 而且 autoSize 的 min/max 是 inflate 时按当时的 scaledDensity 换算成 px 缓存的，
            // 不随 Configuration 更新。必须按当前密度重新下发 sp 配置，否则字号会一直
            // 停留在启动时的值，只有重启（重新 inflate）才生效。
            dateBtn?.setAutoSizeTextTypeUniformWithConfiguration(
                CLOCK_AUTO_SIZE_MIN_SP,
                CLOCK_AUTO_SIZE_MAX_SP,
                CLOCK_AUTO_SIZE_STEP_SP,
                TypedValue.COMPLEX_UNIT_SP
            )
            dateBtn?.requestLayout()
            requestLayout()
            Log.d(TAG, "refreshDensityDependentSizes: density=$density iconSize=$iconSize")
        } catch (e: Exception) {
            Log.e(TAG, "refreshDensityDependentSizes failed", e)
        }
    }

    private fun initVolume() {
        val volume = VolumeProvider().getVolume()
        volumePercent = volume
        if (volume == 0) {
            volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_mute)
        } else if (volume < 100.div(3)) {
            volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_min)
        } else if (volume < (100.div(3) * 2)) {
            volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_middle)
        } else {
            volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_max)
        }
    }

    internal inner class GlobalSearchRecevier : BroadcastReceiver(){
        override fun onReceive(context: Context?, intent: Intent?) {
            Log.d(TAG, "onReceive() called with: context = ${context?.packageName}, intent = $intent")

            if(SYSTEM_ALL_APP_ACTION != intent?.action){
                return
            }
            Log.d(TAG, "onReceive isShowing: $globalSearchWindow ${globalSearchWindow?.isShowing()}")
            if(globalSearchWindow?.isShowing() == true){
                globalSearchWindow?.dismiss()
            } else {
                globalSearchWindow?.showPopupWindow()
            }
        }
    }

    fun netStatusLister(netState : String , dnsInfo:String){
        try {
            Log.d(TAG, "onChange() fde_bella called with netState = $netState")
            wifiConnected = netState == NETCONNECTED || netState == NET_RESTRICTED_CONNECTED
            wifiBtn?.setStatusIcon(
                when {
                    netState == NET_RESTRICTED_CONNECTED || netState == NETCONNECTED ->
                        if (dnsInfo.isEmpty()) R.drawable.icon_wifi_limit
                        else R.drawable.icon_wifi
                    else -> R.drawable.icon_wifi_un
                }
            )
            controlWindow?.wifiStatusListen()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun wifiStatusListen(){
        controlWindow?.wifiStatusListen()
        val netStatus = Utils.isNetworkAvailable(getContext());
        Log.d(TAG, "wifiStatusListen() called with: netStatus = $netStatus")
        wifiConnected = netStatus
        wifiBtn?.setStatusIcon(if (netStatus) R.drawable.icon_wifi else R.drawable.icon_wifi_un)
    }

    private fun makeVolumeWindow(imageView: ImageView?) {
        getInputMethods()
        val width = resources.getDimension(R.dimen.volume_window_width_expand).toInt()
        val height = scaledWindowHeight(R.dimen.volume_window_height_expand)
        volumeWindow = AbsTopPopWindow.Builder(context, width, height, R.layout.window_topbar_volume)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .locate(0 , 0)
            .build(AbsTopPopWindow.WindowType.Volume) as TopBarVolumeWindow
        volumeWindow?.dismissListener = object  : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.volumeBtn?.background = null
            }
        }
        volumeWindow?.enterView = imageView
        volumeWindow?.topBarVolumeImage = volumeBtn
        windowList.add(volumeWindow!!)

    }

    private fun makeGlobalSearchWindow(imageView: ImageView?) {
        getInputMethods()
        val width = resources.getDimension(R.dimen.top_bar_search_width_expand).toInt()
//        val height = resources.getDimension(R.dimen.top_bar_search_height).toInt()
        globalSearchWindow = AbsTopPopWindow.Builder(context, width, WRAP_CONTENT, R.layout.window_topbar_search)
            .gravity(Gravity.CENTER_HORIZONTAL or Gravity.TOP)
            .locate(TopBarGlobalSearchWindow.WINDOW_PADDING_LEFT , TopBarGlobalSearchWindow.WINDOW_PADDING_TOP)
            .build(AbsTopPopWindow.WindowType.Search) as TopBarGlobalSearchWindow
//        Log.d(TAG, "makeGlobalSearchWindow() $this and globalSearchWindow = $globalSearchWindow")
        globalSearchWindow?.dismissListener = object  : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.searchBtn?.background = null
                launcherResumeFlag = false
            }
        }
        globalSearchWindow?.overviewProvider = overviewProvider
        globalSearchWindow?.enterView = imageView
        windowList.add(globalSearchWindow!!)
    }

    private fun registerNotification() {
        notificationReceiver = NotificationReceiver(this)
        var intentFilter  = IntentFilter()
        intentFilter.addAction(NOTIFI_ACTION)
        context.registerReceiver(notificationReceiver, intentFilter, RECEIVER_EXPORTED)
    }

    public fun unregisterNotification() {
        removeCallbacks(externalDisplayPollRunnable)
        ExternalDisplayHelper.removeListener(this)
        try {
            context.unregisterReceiver(notificationReceiver)
        } catch (e: IllegalArgumentException) {
        }
        controlWindow?.destroy()
    }


    private fun makeNotificationWindow(imageView: ImageView?) {
        val width = context.resources.getDimension(R.dimen.top_bar_notification_width).toInt()
        val height = calculateNotificationHeight()
        notificationsWindow = AbsTopPopWindow.Builder(context, width, WRAP_CONTENT, R.layout.window_topbar_notification)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .locate(TopBarNotificationWindow.WINDOW_PADDING_RIGHT , TopBarNotificationWindow.WINDOW_PADDING_TOP)
            .provider(null)
            .build(AbsTopPopWindow.WindowType.Notification) as TopBarNotificationWindow
        notificationsWindow?.dismissListener = object  : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.notificationBtn?.background = null
            }
        }
        notificationsWindow?.systemUIContext = systemUIContext
        notificationsWindow?.enterView = imageView
        notificationsWindow?.topBarLayout = this
        notificationsWindow?.setNotifications(notifications)
        windowList.add(notificationsWindow!!)
    }

    private fun makeImeSwitchWindow(imageView: ImageView?) {
        getInputMethods()
        val width = context.resources.getDimension(R.dimen.ime_switch_window_width_expand).toInt()
        val height = (resources.getDimension(R.dimen.item_ime_height).toInt() * inputMethodList.size) + resources.getDimension(R.dimen.ime_margin_vert).toInt()
        imeSwitchWindow = AbsTopPopWindow.Builder(context, WRAP_CONTENT, WRAP_CONTENT, R.layout.window_topbar_ime)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .provider(null)
            .locate(TopBarImeSwitchWindow.WINDOW_PADDING_RIGHT , TopBarImeSwitchWindow.WINDOW_PADDING_TOP)
            .build(AbsTopPopWindow.WindowType.IME) as TopBarImeSwitchWindow
        imeSwitchWindow?.setInputMethodList(inputMethodList)
        imeSwitchWindow?.dismissListener = object  : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.imeBtn?.background = null
            }
        }
        imeSwitchWindow?.systemUIContext = systemUIContext
        imeSwitchWindow?.enterView = imageView
        windowList.add(imeSwitchWindow!!)
    }

    private fun getInputMethods() {
        inputMethodList.clear()
        inputMethodList.addAll(imm.enabledInputMethodList)
        currentInputMethod =
            Settings.Secure.getString(context!!.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        inputMethodList.forEach {
//            Log.d(TAG, "getInputMethods: ${it.packageName}")
            if (currentInputMethod == it.id) {
                imeBtn?.visibility = VISIBLE
                imeBtn?.setStatusIcon(R.drawable.icon_ime)
                currentImeLabel = it.loadLabel(context!!.packageManager).toString()
            }
        }
        imeSwitchWindow?.setInputMethodList(inputMethodList)
        imeSwitchWindow?.setSelect(currentInputMethod)
    }

    private fun registInputMethodChange() {
        val receiver = InputMethodChangeReceiver()
        val filter = IntentFilter()
        filter.addAction(Intent.ACTION_INPUT_METHOD_CHANGED)
        context!!.registerReceiver(receiver, filter)
    }

    inner class InputMethodChangeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_INPUT_METHOD_CHANGED) {
                this@TopBarLayout.getInputMethods()
            }
        }
    }

    /** 弹窗尺寸随系统字体缩放放大的系数（大字体下给文字留出空间，上限 1.8 倍）。 */
    private fun fontScaleFactor(): Float {
        val ctx = context ?: return 1f
        val screen = ScreenSizeUtils.getInstance(ctx)
        screen.refresh(ctx)
        return screen.fontScale.coerceIn(1f, 1.8f)
    }

    /** 按字体缩放放大后的窗口高度：base 维度 * fontScaleFactor，并限制在屏幕高度的 90% 以内。 */
    private fun scaledWindowHeight(dimenResId: Int): Int {
        val ctx = context ?: return 0
        val screen = ScreenSizeUtils.getInstance(ctx)
        screen.refresh(ctx)
        val base = ctx.resources.getDimension(dimenResId)
        val scaled = base * screen.fontScale.coerceIn(1f, 1.8f)
        val maxHeight = screen.screenHeight * 0.9f
        return minOf(scaled, maxHeight).toInt()
    }

    /** 通知窗口总高度：按字体缩放放大单条高度，避免大字体下通知被裁剪/重叠。 */
    fun calculateNotificationHeight(): Int {
        val displayMetrics = DisplayMetrics()
        windowManager?.defaultDisplay?.getMetrics(displayMetrics)
        val size = Point()
        windowManager?.defaultDisplay?.getRealSize(size)
        val fontFactor = fontScaleFactor()
        val height_reverse = ((48 + context.resources.getDimension(R.dimen.top_bar_notification_margin_vert).toInt()) * fontFactor).toInt()
        val height_item = (context.resources.getDimension(R.dimen.top_bar_notification_height_item) * fontFactor).toInt()
        val height_devide = context.resources.getDimension(R.dimen.top_bar_notification_height_devide).toInt()
        val notificationSize =  if (notifications.isNullOrEmpty()) 1 else notifications!!.size
        var height = notificationSize * height_item + (notificationSize - 1 ) * height_devide + height_reverse + height_reverse
        // 128 means navi + statusbr + space
        height = if (height >( size.y - context.resources.getDimension(R.dimen.top_bar_reverse_height).toInt()))
                (size.y - context.resources.getDimension(R.dimen.top_bar_reverse_height).toInt()) else height
        return height
    }

    private fun makePowerWindow(imageView: ImageView?) {
        val width = context.resources.getDimension(R.dimen.top_bar_power_width).toInt() + 32
        var height = scaledWindowHeight(R.dimen.top_bar_power_height) + 32
        if(!fdeModeResult?.data?.FDEMode.equals("environment")){
            height = scaledWindowHeight(R.dimen.top_bar_power_height_small) + 32
        }
        powerWindow = AbsTopPopWindow.Builder(context, width, height, R.layout.window_topbar_power)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .provider(object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, POWER_OUTLINE_RADIUS)
                }
            })
            .locate(0 , 0)
            .build(AbsTopPopWindow.WindowType.Power) as TopBarPowerWindow
        powerWindow?.dismissListener = object  : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.powerBtn?.background = null
            }
        }
        powerWindow?.fdeModeResult = fdeModeResult
        powerWindow?.enterView = imageView
        powerWindow?.topBarLayout = this
        windowList.add(powerWindow!!)
    }

    private fun makeControlWindow(imageView: ImageView?) {
        val width = context.resources.getDimension(R.dimen.top_bar_control_width_expand).toInt()
        val height = scaledWindowHeight(R.dimen.top_bar_control_height_expand)
        controlWindow = AbsTopPopWindow.Builder(context, width, height, R.layout.window_topbar_control)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .locate(0 , 0)
            .build(AbsTopPopWindow.WindowType.Control) as TopBarControlWindow
        controlWindow?.dismissListener = object  : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.controlBtn?.background = null
            }
        }
        controlWindow?.topBarVolumeImage = volumeBtn
        controlWindow?.enterView = imageView
        controlWindow?.topbarController = this
        windowList.add(controlWindow!!)
    }

    private fun makeDisplayWindow() {
        val width = context.resources.getDimension(R.dimen.top_bar_display_width_expand).toInt()
        val height = scaledWindowHeight(R.dimen.top_bar_display_height_expand)
        displayWindow = AbsTopPopWindow.Builder(context, width, height, R.layout.window_topbar_display)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .locate(0, 0)
            .build(AbsTopPopWindow.WindowType.Display) as TopBarDisplayWindow
        displayWindow?.dismissListener = object : WindowDismissListener {
            override fun onWindowDismiss() {
                this@TopBarLayout.controlBtn?.background = null
                this@TopBarLayout.displayStatusBtn?.background = null
                this@TopBarLayout.refreshExternalDisplayStatus()
            }
        }
        displayWindow?.onDisplayStatusChanged = {
            refreshExternalDisplayStatus()
        }
        displayWindow?.enterView = controlBtn
        windowList.add(displayWindow!!)
    }

    private val touchListener = OnTouchListener { v, event ->
        if (event?.getAction() == MotionEvent.ACTION_DOWN) {
            v?.setBackgroundResource(clickOvalRes())
        } else if (event?.getAction() == MotionEvent.ACTION_UP || event?.getAction() == MotionEvent.ACTION_CANCEL) {
            v?.background = null
        }
        false
    }

    val hoverListener = OnHoverListener { v, event ->
        val what = event?.action
        when (what) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                v?.setBackgroundResource(hoverOvalRes())
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                v?.background = null
            }
        }
        false
    }

    private fun powerBtnClick() {
        getFdeMode()
        powerWindow?.fdeModeResult = fdeModeResult
        powerWindow?.showPopupWindow()
        Utils.setBackgroundBlurRadius(powerWindow?.getContentView()?.findViewById(R.id.root_blur), POWER_OUTLINE_SHADOW, POWER_OUTLINE_RADIUS)
        powerBtn?.background  = clickOval()
    }

    private fun controlBtnClick() {
        refreshExternalDisplayStatus()
        controlWindow?.showPopupWindow()
        Utils.setBackgroundBlurRadius(controlWindow?.getContentView()?.findViewById(R.id.root_blur), CONTROL_WINDOW_SHADOW, CONTROL_WINDOW_RADIUS)
        controlBtn?.background  = clickOval()
    }

    private fun displayStatusBtnClick() {
        if (!refreshExternalDisplayStatus()) {
            return
        }
        showDisplayWindowInternal(displayStatusBtn)
    }

    private fun notificationBtnClick() {
        if(notifications?.size == 0){
            return
        }
        notificationWindow?.let { if (it.isShowing()) it.dismiss() }
        notificationBtn?.background  = clickOval()
        notificationsWindow?.showPopupWindow()
        context.sendBroadcast(Intent(NOTIFI_AQUIRE_ACTION))
    }


    private fun imeBtnClick() {
        getInputMethods()
        val height =
            (resources.getDimension(R.dimen.item_ime_height).toInt() * inputMethodList.size) + + resources.getDimension(R.dimen.ime_margin_vert).toInt()
        imeSwitchWindow?.updateLayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        imeSwitchWindow?.showPopupWindow()
        imeSwitchWindow?.setSelect(currentInputMethod)
        imeBtn?.background = clickOval()
        Utils.setBackgroundBlurRadius(imeSwitchWindow?.getContentView()?.findViewById(R.id.root_blur), 30, 8f)
    }

    private fun searchBtnClick() {
        searchBtn?.background  = clickOval()
        globalSearchWindow?.showPopupWindow()
        launcherResumeFlag = true
//        val runningTasks = activityManager?.getRunningTasks(MAX_RUNNING_TASKS)
//        if (runningTasks != null) {
//            for (runningTask in runningTasks){
//                if(Utils.isLauncher(context, runningTask.topActivity)){
//                    activityManager?.moveTaskToFront( runningTask.taskId, ActivityManager.MOVE_TASK_NO_USER_ACTION)
//                }
//            }
//        }
    }

    private var assistantState: String = "idle"
    private var assistantStateLabel: String = "空闲"

    private val assistantStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(EXTRA_ASSISTANT_STATE) ?: "idle"
            assistantState = state
            assistantStateLabel = when (state) {
                "running" -> "运行中"
                "waiting" -> "等待确认"
                else -> "空闲"
            }
            assistantBtn?.contentDescription = "FDE 助手（$assistantStateLabel）"
        }
    }

    private fun registerAssistantStateReceiver() {
        runCatching {
            context.registerReceiver(
                assistantStateReceiver,
                IntentFilter(ACTION_ASSISTANT_STATE),
                RECEIVER_EXPORTED,
            )
        }.onFailure { Log.w(TAG, "register assistant receiver failed", it) }
    }

    private fun assistantBtnClick() {
        // 面板要开在本顶栏所在的屏幕：把 displayId 带给助手服务（取不到时按主屏处理）
        val displayId = try {
            context.display?.displayId ?: Display.DEFAULT_DISPLAY
        } catch (t: Throwable) {
            Display.DEFAULT_DISPLAY
        }
        val intent = Intent().apply {
            setClassName(ASSISTANT_PACKAGE, ASSISTANT_SERVICE)
            action = ACTION_ASSISTANT_TOGGLE
            putExtra(EXTRA_ASSISTANT_DISPLAY_ID, displayId)
        }
        try {
            context.startForegroundService(intent)
        } catch (t: Throwable) {
            Log.w(TAG, "start FdeAssistant service failed", t)
            runCatching { context.startService(intent) }
                .onFailure { Log.w(TAG, "startService FdeAssistant failed", it) }
        }
    }

    private fun volumeBtnClick() {
        volumeWindow?.showPopupWindow()
//        Utils.setBackgroundBlurRadius(volumeWindow?.getContentView()?.findViewById(R.id.root_blur), CONTROL_WINDOW_SHADOW, CONTROL_WINDOW_RADIUS)
        volumeBtn?.background  = clickOval()
    }

    override fun onClick(v: View?) {
        windowList.forEach { window ->
            if(window.isShowing()){
                window.dismiss()
                return
            }
        }
        notificationWindow?.let { if (it.isShowing()) it.dismiss() }
        if(v == powerBtn){
            powerBtnClick()
        } else if( v == controlBtn){
            controlBtnClick()
        } else if( v == displayStatusBtn){
            displayStatusBtnClick()
        } else if( v == notificationBtn){
            notificationBtnClick()
        } else if( v == imeBtn){
            imeBtnClick()
        } else if( v == searchBtn){
            searchBtnClick()
        } else if (v == assistantBtn) {
            assistantBtnClick()
        } else if( v == volumeBtn){
            volumeBtnClick()
        } else if( v == desktopBtn){
            DeviceUtils.sendKeyCode(KeyEvent.KEYCODE_HOME)
        }else if(v == wifiBtn){
            AppUtils.toWifiPage(context)
        } else if(v == batteryBtn){
            AppUtils.toPowerPage(context)
        }
    }

    override fun updateState(type: NotificationReceiver.ACTIONTYPE, notifications: Array<DesktopNotification>?) {
        this.notifications = notifications
//        Log.d(TAG, "updateState: ${notifications?.size}")
        val width = notificationsWindow?.getWidth()
        if (width != null) {
            notificationsWindow?.updateLayoutParams(width,  calculateNotificationHeight())
        }
        notificationsWindow?.setNotifications(notifications)

    }

    override fun updateCount(type: NotificationReceiver.ACTIONTYPE, notifications: Array<DesktopNotification>?) {
        this.notifications = notifications
        val count =  if (notifications.isNullOrEmpty()) 0 else notifications!!.size
        hasUnreadNotification = count > 0
//        Log.d(TAG, "updateCount: $count")
        if(count > 0){
            notificationBtn?.setStatusIcon(R.drawable.icon_notification_red)
        } else {
            notificationBtn?.setStatusIcon(R.drawable.icon_notification)
        }
        val width = notificationsWindow?.getWidth()
        if (width != null) {
            notificationsWindow?.updateLayoutParams(width,  calculateNotificationHeight())
        }
        notificationsWindow?.setNotifications(notifications)
    }

    override fun updateClick(type: NotificationReceiver.ACTIONTYPE, notification: DesktopNotification?) {
    }

    override fun postNotification(sbn: DesktopNotification?) {
        if (sbn == null) return
        // 通知面板已经展开时，新通知直接更新面板列表，不再弹横幅遮挡
        if (notificationsWindow?.isShowing() == true) return
        notificationWindow?.postNotificaton(sbn)
    }


    fun makeSingleNotiWinodw() {
        val width = context.resources.getDimension(R.dimen.top_bar_single_notification_width).toInt()
        val height = scaledWindowHeight(R.dimen.top_bar_single_notification_height)
        notificationWindow = AbsTopPopWindow.Builder(context, width, height, R.layout.layout_notification_single)
            .gravity(Gravity.TOP or Gravity.RIGHT)
            .locate(
                SINGLE_NOTIFICATION_WINDOW_PADDING,
                SINGLE_NOTIFICATION_WINDOW_PADDING
            ).build(AbsTopPopWindow.WindowType.SingleNotification) as SingleNotificationWindow
        notificationWindow?.systemUIContext = systemUIContext
    }

    override fun showVolumeWindow() {
        volumeBtnClick()
    }

    override fun showDisplayWindow() {
        showDisplayWindowInternal(controlBtn)
    }

    private fun showDisplayWindowInternal(highlight: ImageView?) {
        displayWindow?.showPopupWindow()
        Utils.setBackgroundBlurRadius(
            displayWindow?.getContentView()?.findViewById(R.id.root_blur),
            DISPLAY_WINDOW_SHADOW,
            DISPLAY_WINDOW_RADIUS
        )
        highlight?.background = clickOval()
    }

    override fun onExternalDisplayEvent(event: Int) {
        Log.d(TAG, "onExternalDisplayEvent event=$event")
        refreshExternalDisplayStatus()
        controlWindow?.refreshDisplayTooltip()
    }

    /**
     * Refreshes the top-bar indicator from the current service state.
     */
    fun refreshExternalDisplayStatus(): Boolean {
        val container = displayStatusContainer ?: return false
        val button = displayStatusBtn ?: return false
        val ctx = context ?: return false
        val status = ExternalDisplayHelper.queryStatus()
        if (status != lastExternalDisplayStatus) {
            lastExternalDisplayStatus = status
            Log.d(
                TAG,
                "refreshExternalDisplayStatus serviceReady=${status.serviceReady} " +
                    "supported=${status.supported} enabled=${status.enabled}"
            )
        }
        if (!status.available) {
            container.visibility = View.GONE
            button.isClickable = false
            displayStatusDot?.visibility = View.GONE
            return false
        }

        val stateRes = if (status.enabled) {
            R.string.external_display_status_enabled
        } else {
            R.string.external_display_status_connected
        }
        val tooltip = ctx.getString(
            R.string.external_display_topbar_tooltip,
            ctx.getString(stateRes)
        )
        container.visibility = View.VISIBLE
        button.apply {
            visibility = View.VISIBLE
            // 显示器图标跟其他状态图标一起反色；连接状态仍由蓝点表示。
            setStatusIcon(R.drawable.ic_external_display)
            isClickable = true
            alpha = 1f
            tooltipText = tooltip
            contentDescription = tooltip
        }
        displayStatusDot?.visibility = if (status.enabled) View.VISIBLE else View.GONE
        return true
    }

    override fun onNotifyCount(count: Int) {
        if(count > 0){
            notificationBtn?.setStatusIcon(R.drawable.icon_notification_red)
        } else {
            notificationBtn?.setStatusIcon(R.drawable.icon_notification)
        }
    }


    override fun onNotificationPanelVisibleChanged(boolean: Boolean) {

    }

    override fun onScreenRecordStateChange(state: Int, sbn: String?) {
        controlWindow?.onScreenRecordStateChange(state, sbn)
    }

    fun dimissWindow() {
        AbsTopPopWindow.dissmissWindow(notificationWindow)
        AbsTopPopWindow.dissmissWindow(notificationsWindow)
        AbsTopPopWindow.dissmissWindow(imeSwitchWindow)
        AbsTopPopWindow.dissmissWindow(globalSearchWindow)
        AbsTopPopWindow.dissmissWindow(powerWindow)
        AbsTopPopWindow.dissmissWindow(controlWindow)
        AbsTopPopWindow.dissmissWindow(displayWindow)
        AbsTopPopWindow.dissmissWindow(volumeWindow)
        AbsTopPopWindow.dissmissWindow(aboutWindow)
    }

    fun updateSystemTrayIcon(icon: Bitmap?, window: Long, action: Long, title: String?) {

        if(action == SYSTEM_TRAY_UNDOCK_ALL){
            x11TrayImageViesList.clear()
            systemTray?.removeAllViews()
            return
        }

        if(window.toInt() == -1){
            return
        }

        val imageView = x11TrayImageViesList.firstOrNull {
            it.tag == window
        }

        x11TrayImageViesList.forEach {
            Log.d(TAG, "updateSystemTrayIcon() tag: ${it.tag}")
        }

        Log.d(
            TAG,
            "updateSystemTrayIcon() called with: icon = $icon, window = $window, action = $action, title = $title, imageView = $imageView"
        )

        if(action == SYSTEM_TRAY_REQUEST_DOCK && imageView == null){
            val imageView = ImageView(context)
            imageView.setImageBitmap(icon)
            val sizeInPx = (30 * resources.displayMetrics.density).toInt()
            val params = LinearLayout.LayoutParams(sizeInPx, sizeInPx)
//            val paddingInPx = (7 * resources.displayMetrics.density).toInt()
//            imageView.setPadding(paddingInPx, paddingInPx, paddingInPx, paddingInPx)
//            params.setMargins(paddingInPx, paddingInPx, paddingInPx, paddingInPx)
            imageView.layoutParams = params
            imageView.scaleType = ImageView.ScaleType.FIT_CENTER
            systemTray?.addView(imageView, 0)
            imageView.tag = window
            x11TrayImageViesList.add(imageView)
            imageView.setOnTouchListener { v, event ->
                Log.d(TAG, "setOnTouchListener  event:${event}")
                var detail = BUTTON_PRIMARY
                var down = event.action == MotionEvent.ACTION_DOWN
                if(event.action == MotionEvent.ACTION_DOWN){
                    if(event.buttonState == BUTTON_SECONDARY){
                        detail = 3
                    }
                } else if(event.action == MotionEvent.ACTION_UP){
                    detail = BUTTON_PRIMARY
                    down = false
                } else if(event.action == MotionEvent.ACTION_CANCEL){
                    detail = 3
                    down = false
                }
//                xserverEventInputer?.mouseEvent(0,
//                    0, detail, down)
                false
            }
            imageView.setOnHoverListener(hoverListener)
            imageView.setOnGenericMotionListener { v, event ->
                Log.d(TAG, "setOnGenericMotionListener, event = $event")
                if(event.action == MotionEvent.ACTION_HOVER_MOVE){
                    xserverEventInputer?.mouseEvent(event.rawX.toInt(), event.rawY.toInt(), 0, false)
                } else if(event.action == MotionEvent.ACTION_BUTTON_PRESS){
                    var detail = BUTTON_PRIMARY
                    if(event.actionButton == BUTTON_SECONDARY){
                        detail = 3
                    }
                    xserverEventInputer?.mouseEvent(0, 0, detail, true)
                } else if(event.action == MotionEvent.ACTION_BUTTON_RELEASE){
                    var detail = BUTTON_PRIMARY
                    if(event.actionButton == BUTTON_SECONDARY){
                        detail = 3
                    }
                    xserverEventInputer?.mouseEvent(0, 0, detail, false)
                }
                true
            }
            imageView.tooltipText = title

        } else if(action == SYSTEM_TRAY_UNDOCK){
            systemTray?.removeView(imageView)
            x11TrayImageViesList.remove(imageView)
        }

    }

    fun startSystray(){
        startSystray(windowAttr)
    }

    fun startSystray(attr: WindowAttr?){
        if(attr == null){
            return
        }
        this.windowAttr = attr
        if(xserverWindowInjector == null){
            return
        }
        val rect  = attr.rect
        val window = attr.window
        val pwin = attr.pwin
        val index =  attr.index
        rect?.let { absoluteRect ->
            val surfaceView = SurfaceView(context).apply {
                id = generateViewId()
                layoutParams = LinearLayout.LayoutParams(
                    absoluteRect.width() ,
                    absoluteRect.height()
                )
            }
            systemTray?.addView(surfaceView)
            setupSurfaceView(surfaceView, window, pwin, index, rect)
        }
    }


    private fun setupSurfaceView(surfaceView: SurfaceView, window: Long, pwin: Long, index: Int, rect: Rect) {
        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                Log.d(TAG, "Surface created for index: $index, window: $window")
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                Log.d(TAG, "surfaceChanged for index: $index - $width x $height $xserverWindowInjector")
                xserverWindowInjector?.windowChanged(holder.surface, rect.left.toFloat(),
                    rect.top.toFloat(), (rect.right - rect.left).toFloat(), (rect.bottom - rect.top).toFloat(),
                    index, pwin, window)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                Log.d(TAG, "Surface destroyed for index: $index")
            }
        })
    }

    override fun onBatteryChanged(
        percentage: Float,
        status: Int,
        plugged: Int
    ) {
        this.percentage = percentage
        this.status = status
        this.plugged = plugged
        batteryPercent = percentage.toInt()

        if(batteryBtn == null){
            needUpdateBattery = true
            return
        }
        var statusText = ""
        var pluggedText = ""

        // 电池状态
        when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> statusText = "充电中"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> statusText = "放电中"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> statusText = "未充电"
            BatteryManager.BATTERY_STATUS_FULL -> statusText = "已充满"
            BatteryManager.BATTERY_STATUS_UNKNOWN -> statusText = "未知状态"
            else -> statusText = "未知状态"
        }

        // 充电方式
        when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> pluggedText = "AC充电"
            BatteryManager.BATTERY_PLUGGED_USB -> pluggedText = "USB充电"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> pluggedText = "无线充电"
            0 -> pluggedText = "未充电"
            else -> pluggedText = "未充电"
        }

        Log.d("BatteryAnalysis",
            "电量: " + percentage + "%\n" + batteryBtn + " $batteryBtn " +
                    "状态: " + statusText + " (代码:" + status + ")\n" +
                    "充电方式: " + pluggedText + " (代码:" + plugged + ")")

        // 更准确的充电状态判断
        val charging = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> true
            BatteryManager.BATTERY_STATUS_FULL -> true  // 已充满也算充电状态
            else -> false
        }

        // 如果是未知状态，可以根据 plugged 来判断是否在充电
        val isActuallyCharging = if (status == BatteryManager.BATTERY_STATUS_UNKNOWN) {
            // 未知状态时，通过 plugged 判断
            val isPlugged = plugged == BatteryManager.BATTERY_PLUGGED_AC ||
                    plugged == BatteryManager.BATTERY_PLUGGED_USB ||
                    plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS
//            Log.d(TAG, "onBatteryChanged: 未知状态，通过充电方式判断: $isPlugged")
            isPlugged
        } else {
            charging
        }

        val iconRes = when {
            isActuallyCharging -> {
                when {
                    percentage == 0.0f -> R.drawable.icon_battery_chargeing_0
                    percentage <= 10.0f -> R.drawable.icon_battery_chargeing_10
                    percentage <= 20.0f -> R.drawable.icon_battery_chargeing_20
                    percentage <= 30.0f -> R.drawable.icon_battery_chargeing_30
                    percentage <= 40.0f -> R.drawable.icon_battery_chargeing_40
                    percentage <= 50.0f -> R.drawable.icon_battery_chargeing_50
                    percentage <= 60.0f -> R.drawable.icon_battery_chargeing_60
                    percentage <= 70.0f -> R.drawable.icon_battery_chargeing_70
                    percentage <= 80.0f -> R.drawable.icon_battery_chargeing_80
                    percentage <= 90.0f -> R.drawable.icon_battery_chargeing_90
                    else -> R.drawable.icon_battery_chargeing_100
                }
            }
            else -> {
                when {
                    percentage == 0.0f -> R.drawable.icon_battery_0
                    percentage <= 10.0f -> R.drawable.icon_battery_10
                    percentage <= 20.0f -> R.drawable.icon_battery_20
                    percentage <= 30.0f -> R.drawable.icon_battery_30
                    percentage <= 40.0f -> R.drawable.icon_battery_40
                    percentage <= 50.0f -> R.drawable.icon_battery_50
                    percentage <= 60.0f -> R.drawable.icon_battery_60
                    percentage <= 70.0f -> R.drawable.icon_battery_70
                    percentage <= 80.0f -> R.drawable.icon_battery_80
                    percentage <= 90.0f -> R.drawable.icon_battery_90
                    else -> R.drawable.icon_battery_100
                }
            }
        }
        batteryBtn?.setStatusIcon(iconRes)
//        var p = 80.0f
        var tips: CharSequence = "%.0f%%".format(percentage)
                if(plugged == 0 && status == BatteryManager.BATTERY_STATUS_UNKNOWN){
            tips = "AC"
            batteryBtn?.setStatusIcon(R.drawable.icon_battery_chargeing_100)
        }
        batteryBtn?.tooltipText = tips
    }

    override fun onVolumeChanged(streamType: Int, newVolume: Int) {
        if (streamType == AudioManager.STREAM_MUSIC) {
            if (newVolume == 0) {
                volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_mute)
            } else if (newVolume < 100.div(3)) {
                volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_min)
            } else if (newVolume < (100.div(3) * 2)) {
                volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_middle)
            } else {
                volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_max)
            }
        }
    }

    override fun onMuteChanged(streamType: Int, isMuted: Boolean) {
        if (streamType == AudioManager.STREAM_MUSIC) {
            if (isMuted) {
                volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_mute)
            } else {
                var volume = AudioHelper.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (volume == 0) {
                    volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_mute)
                } else if (volume < 100.div(3)) {
                    volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_min)
                } else if (volume < (100.div(3) * 2)) {
                    volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_middle)
                } else {
                    volumeBtn?.setStatusIcon(R.drawable.icon_volume_top_max)
                }
            }
        }
    }

    fun registerAudioListener() {
        AudioHelper.registerListener(this)
    }

    fun unregisterAudioListener() {
        AudioHelper.unregisterListener(this)
    }

    /**
     * 状态栏窗口盖在顶栏上面，截图最上面那一条是栏自己，不能拿来取样。
     * 明暗用 SystemUI 已经算好的 [DarkIconDispatcher]：它看的是状态栏后面的窗口。
     * systemTint 偏白表示背后偏暗，顶栏改成浅色、图标保持深色；反过来则深色栏配浅色图标。
     */
    fun bindContrastPlugin(plugin: Plugin) {
        contrastPlugin = plugin
        registerDarkReceiver()
    }

    fun releaseContrast() {
        val dispatcher = darkDispatcher
        darkDispatcher = null
        darkReceiverRegistered = false
        if (dispatcher != null) {
            try {
                dispatcher.removeDarkReceiver(darkReceiver)
            } catch (t: Throwable) {
                Log.w(TAG, "removeDarkReceiver failed: ${t.message}")
            }
        }
        wallpaperListener?.let { listener ->
            try {
                WallpaperManager.getInstance(context).removeOnColorsChangedListener(listener)
            } catch (t: Throwable) {
                Log.w(TAG, "remove wallpaper listener failed: ${t.message}")
            }
        }
        wallpaperListener = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registerDarkReceiver()
    }

    override fun onDetachedFromWindow() {
        // 顶栏会在状态栏重建时被摘下再挂上。这里不退订，避免漏掉随后的明暗变化。
        super.onDetachedFromWindow()
    }

    private fun registerDarkReceiver() {
        val plugin = contrastPlugin ?: return
        if (darkReceiverRegistered) {
            darkDispatcher?.applyDark(darkReceiver)
            return
        }
        try {
            val dispatcher = PluginDependency.get(plugin, DarkIconDispatcher::class.java)
            dispatcher.addDarkReceiver(darkReceiver)
            dispatcher.applyDark(darkReceiver)
            darkDispatcher = dispatcher
            darkReceiverRegistered = true
            Log.i(TAG, "DarkIconDispatcher registered")
        } catch (t: Throwable) {
            Log.e(TAG, "DarkIconDispatcher unavailable, using wallpaper fallback", t)
            publishContrast()
        }
        ensureWallpaperListener()
    }

    private fun ensureWallpaperListener() {
        if (wallpaperListener != null) return
        val listener = WallpaperManager.OnColorsChangedListener { _, _ ->
            post { publishContrast() }
        }
        wallpaperListener = listener
        try {
            WallpaperManager.getInstance(context).addOnColorsChangedListener(
                listener,
                handler ?: Handler(Looper.getMainLooper()),
            )
        } catch (t: Throwable) {
            Log.w(TAG, "add wallpaper listener failed: ${t.message}")
        }
    }

    /**
     * 背后偏亮时用深色栏和浅色图标。优先用 DarkIconDispatcher 的 darkIntensity；
     * 还没收到回调时，用壁纸顶部的实际亮度。
     */
    private fun publishContrast() {
        val intensity = trackedDarkIntensity
        val lightBackdrop = if (intensity != null) {
            intensity >= 0.5f
        } else {
            wallpaperLooksLight()
        }
        Log.i(TAG, "publishContrast intensity=$intensity lightBackdrop=$lightBackdrop")
        applyLightBackdrop(lightBackdrop)
    }

    private fun wallpaperLooksLight(): Boolean {
        return try {
            val manager = WallpaperManager.getInstance(context)
            val colors = manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            if (colors != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val hints = colors.colorHints
                if (hints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0) return true
                if (hints and WallpaperColors.HINT_SUPPORTS_DARK_THEME != 0) return false
                return Color.luminance(colors.primaryColor.toArgb()) >= 0.5f
            }
            sampleWallpaperTop(manager)
        } catch (t: Throwable) {
            Log.w(TAG, "wallpaper contrast failed: ${t.message}")
            false
        }
    }

    private fun sampleWallpaperTop(manager: WallpaperManager): Boolean {
        val drawable = manager.drawable ?: return false
        val bitmap = if (drawable is android.graphics.drawable.BitmapDrawable && drawable.bitmap != null) {
            drawable.bitmap
        } else {
            val width = drawable.intrinsicWidth.coerceAtLeast(1)
            val height = drawable.intrinsicHeight.coerceAtLeast(1)
            val raster = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(raster)
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
            raster
        }
        if (bitmap.width <= 0 || bitmap.height <= 0) return false
        val y = (bitmap.height * 0.02f).toInt().coerceIn(0, bitmap.height - 1)
        val step = (bitmap.width / 12).coerceAtLeast(1)
        var sum = 0.0
        var count = 0
        var x = 0
        while (x < bitmap.width) {
            sum += Color.luminance(bitmap.getPixel(x, y))
            count++
            x += step
        }
        return count > 0 && sum / count >= 0.5
    }

    private fun applyLightBackdrop(lightBackdrop: Boolean) {
        val ctx = context ?: return
        val scrim = ctx.getColor(if (lightBackdrop) R.color.topbar_scrim_dark else R.color.topbar_scrim_light)
        val glyph = ctx.getColor(if (lightBackdrop) R.color.topbar_icon_on_dark else R.color.topbar_icon_on_light)
        val divider = ctx.getColor(if (lightBackdrop) R.color.topbar_divider_on_dark else R.color.topbar_divider_on_light)
        if (topbarScrim == null) topbarScrim = findViewById(R.id.topbar_scrim)
        if (dateBtn == null) dateBtn = findViewById(R.id.date_btn)
        if (topbarDivider == null) topbarDivider = findViewById(R.id.topbar_divider)
        topbarScrim?.setBackgroundColor(scrim)
        dateBtn?.setTextColor(glyph)
        topbarDivider?.setBackgroundColor(divider)

        lightGlyphs = lightBackdrop
        iconColor = glyph
        // 搜索、控制、电源是在第一次反色之后才登记的，每次都要按当前明暗重画。
        reapplyStatusIcons()
    }

    private fun rememberStaticIcons() {
        imeBtn?.let { if (!statusIconRes.containsKey(it)) it.setStatusIcon(R.drawable.icon_ime) }
        assistantBtn?.setStatusIcon(R.drawable.icon_assistant)
        batteryBtn?.let { if (!statusIconRes.containsKey(it)) it.setStatusIcon(R.drawable.icon_battery_chargeing_100) }
        searchBtn?.setStatusIcon(R.drawable.icon_search)
        controlBtn?.setStatusIcon(R.drawable.icon_control)
        powerBtn?.setStatusIcon(R.drawable.icon_power)
        displayStatusBtn?.setStatusIcon(R.drawable.ic_external_display)
        notificationBtn?.let { if (!statusIconRes.containsKey(it)) it.setStatusIcon(R.drawable.icon_notification_red) }
        volumeBtn?.let { if (!statusIconRes.containsKey(it)) it.setStatusIcon(R.drawable.icon_volume_top_max) }
        wifiBtn?.let { if (!statusIconRes.containsKey(it)) it.setStatusIcon(R.drawable.icon_wifi_un) }
    }

    private fun ImageView.setStatusIcon(resId: Int) {
        statusIconRes[this] = resId
        imageTintList = null
        colorFilter = null
        if (resId == R.drawable.icon_notification_red) {
            // 铃铛笔画跟其他图标一起着色，只保留未读红点。
            setImageDrawable(TopBarContrastIcons.recolorDarkGlyphs(context, resId, iconColor))
        } else {
            setImageResource(resId)
            imageTintList = ColorStateList.valueOf(iconColor)
        }
    }

    private fun reapplyStatusIcons() {
        statusIconRes.forEach { (view, resId) ->
            view.setStatusIcon(resId)
        }
    }

    private fun clickOvalRes(): Int {
        return if (lightGlyphs) R.drawable.top_oval_click_ondark else R.drawable.top_oval_click
    }

    private fun hoverOvalRes(): Int {
        return if (lightGlyphs) R.drawable.top_oval_hover_ondark else R.drawable.top_oval_hover
    }

    private fun clickOval(): Drawable? {
        return context?.getDrawable(clickOvalRes())
    }
}