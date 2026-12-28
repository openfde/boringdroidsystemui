package com.boringdroid.systemui.view

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import android.view.Menu
import android.view.MotionEvent
import android.view.SubMenu
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu

/**
 * Binds to FDE-Wayland's TrayService (com.fde.wayland/.TrayService) and renders Linux
 * StatusNotifierItem tray icons inside OpenFDE's TopBarLayout R.id.system_tray container.
 */
class WaylandTrayClient(
    private val bindContext: Context,
    private val uiContext: Context,
    private val container: LinearLayout,
    private val hoverListener: View.OnHoverListener? = null,
) {
    companion object {
        private const val TAG = "WaylandTrayClient"
        private const val TRAY_PKG = "com.fde.wayland"
        private const val TRAY_SERVICE = "com.fde.wayland.TrayService"
        private const val ACTION_TRAY_SERVICE = "com.fde.wayland.action.TRAY_SERVICE"
        private const val ACTION_TRAY_AVAILABLE = "com.fde.wayland.action.TRAY_AVAILABLE"

        private const val MSG_REGISTER = 1
        private const val MSG_UNREGISTER = 2
        private const val MSG_ACTION = 3
        private const val MSG_ITEMS = 100

        private const val ACTION_ACTIVATE = 1
        private const val ACTION_SECONDARY_ACTIVATE = 2
        private const val ACTION_CONTEXT_MENU = 3
        private const val ACTION_SCROLL_VERTICAL = 4
        private const val ACTION_SCROLL_HORIZONTAL = 5
        private const val ACTION_MENU_OPENED = 6
        private const val ACTION_MENU_CLICKED = 7

        private const val STATUS_PASSIVE = 0
        private const val MENU_DISABLED = 1 shl 0
        private const val MENU_SEPARATOR = 1 shl 1
        private const val MENU_CHECKBOX = 1 shl 2
        private const val MENU_RADIO = 1 shl 3
        private const val MENU_CHECKED = 1 shl 4

        private const val KEY_ITEMS = "items"
        private const val KEY_ID = "id"
        private const val KEY_TITLE = "title"
        private const val KEY_TOOLTIP = "tooltip"
        private const val KEY_STATUS = "status"
        private const val KEY_IS_MENU = "isMenu"
        private const val KEY_ICON = "icon"
        private const val KEY_MENU = "menu"
        private const val KEY_LABEL = "label"
        private const val KEY_FLAGS = "flags"
        private const val KEY_CHILDREN = "children"
        private const val KEY_ARGUMENT = "argument"
    }

    private val itemViews = ArrayList<View>()
    private var serviceMessenger: Messenger? = null
    private var started = false
    private var bound = false
    private var activePopup: PopupMenu? = null

    private val incomingMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (msg.what == MSG_ITEMS) {
                val bundle = msg.data
                bundle.classLoader = Bitmap::class.java.classLoader
                @Suppress("DEPRECATION")
                val items = bundle.getParcelableArrayList<Bundle>(KEY_ITEMS) ?: ArrayList()
                renderItems(items)
            }
        }
    })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            serviceMessenger = Messenger(service)
            Log.i(TAG, "Connected to FDE-Wayland TrayService")
            sendRegister(MSG_REGISTER)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceMessenger = null
            clearViews()
            Log.i(TAG, "Disconnected from FDE-Wayland TrayService")
        }

        override fun onBindingDied(name: ComponentName?) {
            serviceMessenger = null
            clearViews()
            unbindSafe()
        }
    }

    private val availableReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_TRAY_AVAILABLE && started && serviceMessenger == null) {
                unbindSafe()
                bindServiceIfInstalled()
            }
        }
    }

    fun start() {
        if (started) return
        started = true
        try {
            bindContext.registerReceiver(
                availableReceiver,
                IntentFilter(ACTION_TRAY_AVAILABLE),
                Context.RECEIVER_EXPORTED,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed registering TRAY_AVAILABLE receiver: ${t.message}")
        }
        bindServiceIfInstalled()
    }

    fun stop() {
        if (!started) return
        started = false
        activePopup?.dismiss()
        activePopup = null
        sendRegister(MSG_UNREGISTER)
        serviceMessenger = null
        unbindSafe()
        try {
            bindContext.unregisterReceiver(availableReceiver)
        } catch (_: Throwable) {
        }
        clearViews()
    }

    private fun bindServiceIfInstalled() {
        if (!started || bound) return
        val intent = Intent(ACTION_TRAY_SERVICE).apply {
            component = ComponentName(TRAY_PKG, TRAY_SERVICE)
        }
        val resolved = try {
            bindContext.packageManager?.resolveService(intent, 0)
        } catch (_: Throwable) {
            null
        }
        if (resolved == null) {
            // FDE-Wayland is not installed; stay completely idle until ACTION_TRAY_AVAILABLE.
            return
        }
        try {
            // Pass flags=0 (no BIND_AUTO_CREATE) so FdeSystemUI never wakes com.fde.wayland
            // when FDE-Wayland is not running. Android connects automatically once
            // WaylandService starts TrayService.
            bound = bindContext.bindService(intent, connection, 0)
        } catch (t: Throwable) {
            Log.d(TAG, "TrayService bind skipped: ${t.message}")
            bound = false
        }
    }

    private fun unbindSafe() {
        if (!bound) return
        bound = false
        try {
            bindContext.unbindService(connection)
        } catch (_: Throwable) {
        }
    }

    private fun sendRegister(what: Int) {
        val remote = serviceMessenger ?: return
        val msg = Message.obtain(null, what).apply {
            replyTo = incomingMessenger
        }
        try {
            remote.send(msg)
        } catch (e: RemoteException) {
            Log.w(TAG, "Failed sending msg=$what: ${e.message}")
        }
    }

    private fun sendAction(itemId: Int, action: Int, argument: Int = 0) {
        val remote = serviceMessenger ?: return
        val msg = Message.obtain(null, MSG_ACTION, itemId, action).apply {
            data = Bundle().apply { putInt(KEY_ARGUMENT, argument) }
        }
        try {
            remote.send(msg)
        } catch (e: RemoteException) {
            Log.w(TAG, "Failed sending tray action=$action id=$itemId: ${e.message}")
        }
    }

    private fun clearViews() {
        for (v in itemViews) {
            container.removeView(v)
        }
        itemViews.clear()
    }

    fun refreshIconSizes() {
        val iconSize = uiContext.resources.getDimensionPixelSize(
            com.boringdroid.systemui.R.dimen.topbar_icon_size
        )
        val iconPad = uiContext.resources.getDimensionPixelSize(
            com.boringdroid.systemui.R.dimen.topbar_icon_padding
        )
        for (v in itemViews) {
            val lp = v.layoutParams
            if (lp != null) {
                lp.width = iconSize
                lp.height = iconSize
                v.layoutParams = lp
            }
            v.setPadding(iconPad, iconPad, iconPad, iconPad)
        }
    }

    private fun renderItems(items: List<Bundle>) {
        clearViews()
        container.gravity = android.view.Gravity.CENTER_VERTICAL
        val sizePx = uiContext.resources.getDimensionPixelSize(
            com.boringdroid.systemui.R.dimen.topbar_icon_size
        )
        val padPx = uiContext.resources.getDimensionPixelSize(
            com.boringdroid.systemui.R.dimen.topbar_icon_padding
        )

        for (item in items) {
            val status = item.getInt(KEY_STATUS, 1)
            if (status == STATUS_PASSIVE) continue

            val id = item.getInt(KEY_ID, 0)
            val title = item.getString(KEY_TITLE, "") ?: ""
            val tooltip = item.getString(KEY_TOOLTIP, "") ?: ""
            val isMenu = item.getBoolean(KEY_IS_MENU, false)
            @Suppress("DEPRECATION")
            val icon = item.getParcelable<Bitmap>(KEY_ICON)
            @Suppress("DEPRECATION")
            val menuEntries = item.getParcelableArrayList<Bundle>(KEY_MENU) ?: ArrayList()

            val iv = ImageView(uiContext).apply {
                if (icon != null) setImageBitmap(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(padPx, padPx, padPx, padPx)
                tooltipText = if (tooltip.isNotEmpty()) tooltip else title
                contentDescription = if (title.isNotEmpty()) title else "Linux tray icon"
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
            }
            if (hoverListener != null) {
                iv.setOnHoverListener(hoverListener)
            }

            iv.setOnClickListener {
                if (isMenu && menuEntries.isNotEmpty()) {
                    showItemMenu(iv, id, menuEntries)
                } else {
                    sendAction(id, ACTION_ACTIVATE)
                }
            }

            iv.setOnGenericMotionListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_BUTTON_PRESS -> {
                        when (event.actionButton) {
                            MotionEvent.BUTTON_SECONDARY -> {
                                if (menuEntries.isNotEmpty()) {
                                    showItemMenu(iv, id, menuEntries)
                                } else {
                                    sendAction(id, ACTION_CONTEXT_MENU)
                                }
                                true
                            }
                            MotionEvent.BUTTON_TERTIARY -> {
                                sendAction(id, ACTION_SECONDARY_ACTIVATE)
                                true
                            }
                            else -> false
                        }
                    }
                    MotionEvent.ACTION_SCROLL -> {
                        val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                        val hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
                        if (vScroll != 0f) {
                            sendAction(id, ACTION_SCROLL_VERTICAL, (vScroll * 120f).toInt())
                            true
                        } else if (hScroll != 0f) {
                            sendAction(id, ACTION_SCROLL_HORIZONTAL, (hScroll * 120f).toInt())
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }

            container.addView(iv, 0)
            itemViews.add(iv)
        }
    }

    private fun showItemMenu(anchor: View, itemId: Int, entries: List<Bundle>) {
        activePopup?.dismiss()
        sendAction(itemId, ACTION_MENU_OPENED)
        val popup = PopupMenu(uiContext, anchor)
        populateMenu(popup.menu, entries)
        popup.setOnMenuItemClickListener { menuItem ->
            val entryId = menuItem.itemId
            if (entryId != 0) {
                sendAction(itemId, ACTION_MENU_CLICKED, entryId)
                true
            } else {
                false
            }
        }
        activePopup = popup
        popup.show()
    }

    private fun populateMenu(target: Menu, entries: List<Bundle>) {
        var groupId = 1
        var order = 0
        for (entry in entries) {
            val id = entry.getInt(KEY_ID, 0)
            val label = entry.getString(KEY_LABEL, "") ?: ""
            val flags = entry.getInt(KEY_FLAGS, 0)
            if ((flags and MENU_SEPARATOR) != 0) {
                groupId++
                continue
            }
            @Suppress("DEPRECATION")
            val children = entry.getParcelableArrayList<Bundle>(KEY_CHILDREN) ?: ArrayList()
            val enabled = (flags and MENU_DISABLED) == 0
            val prefix = when {
                (flags and MENU_CHECKED) != 0 && (flags and (MENU_CHECKBOX or MENU_RADIO)) != 0 -> "✓ "
                else -> ""
            }
            if (children.isNotEmpty()) {
                val sub: SubMenu = target.addSubMenu(groupId, id, order++, prefix + label)
                sub.item.isEnabled = enabled
                populateMenu(sub, children)
            } else {
                val item = target.add(groupId, id, order++, prefix + label)
                item.isEnabled = enabled
            }
        }
    }
}
