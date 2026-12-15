package com.boringdroid.systemui.adapter

import android.app.ActivityOptions
import android.app.PendingIntent.CanceledException
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Display
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.boringdroid.systemui.NotificationService
import com.boringdroid.systemui.R
import com.boringdroid.systemui.data.DesktopNotification
import com.boringdroid.systemui.utils.IconParserUtilities
import com.boringdroid.systemui.utils.Utils


class SlideNotificationAdapter(
    private val context: Context,
    private val notifications: Array<DesktopNotification>?,
    private val listener: NotificationService?,
) : RecyclerView.Adapter<SlideNotificationAdapter.ViewHolder>(){
    var notificationList: ArrayList<DesktopNotification> ? = null
    var itemClickListener: OnNotificationItemClickListener ? = null
    private val actionsHeight = Utils.dpToPx(context, 20)


    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val controlInfoLayout = LayoutInflater.from(context)
            .inflate(R.layout.layout_notification_item, parent, false) as ViewGroup
        return ViewHolder(controlInfoLayout)
    }

    override fun getItemCount(): Int {
        if(notificationList.isNullOrEmpty()){
            return 0
        }
        return notificationList!!.size
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val sbn = notificationList?.get(position)
//        Log.d(TAG, "onBindViewHolder() called with: sbn = $sbn, position = $position")
        holder.iconIv.setImageDrawable(
            IconParserUtilities(context)!!.getPackageThemedIcon(
                sbn?.packageName
            )
        )
        holder.nameTv.text = sbn?.name
        holder.titleTv.text = sbn?.title //notificationTitle.toString() + p
        holder.titleTv.setSingleLine()
        holder.contentTv.text  =  sbn?.notificationText
        holder.elapsedTv.text = sbn?.computeElapsedTime
//        val actions = notification?.actions
        holder.elapsedTv.visibility = View.VISIBLE
        Utils.setBackgroundBlurRadius(holder.root as View, 70)
        holder.root.setOnClickListener{
            if (sbn != null) {
                itemClickListener?.onItemClick(sbn, holder.root)
            }
        }
        holder.closeIv.setOnClickListener{
            if (sbn != null) {
                itemClickListener?.onItemCancelClick(sbn, holder.closeIv)
            }
        }
        // 只有可清除的通知才展示关闭按钮，且仅在鼠标悬停选中时显示
        val clearable = sbn?.isClearable == true
        holder.closeIv.tag = clearable
        if (holder.root.isHovered || holder.closeIv.isHovered) {
            hoverEnter(holder.root)
        } else {
            hoverExit(holder.root)
        }
        holder.root.setOnGenericMotionListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_MOVE -> {
                    hoverEnter(view)
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    if (!isTouchInsideView(event, holder.closeIv)) {
                        hoverExit(view)
                    }
                }
            }
            false
        }
        holder.closeIv.setOnHoverListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_HOVER_ENTER,
                MotionEvent.ACTION_HOVER_MOVE -> {
                    hoverEnter(holder.root)
                }
                MotionEvent.ACTION_HOVER_EXIT -> {
                    val rootX = event.x + v.left
                    val rootY = event.y + v.top
                    val insideRoot = rootX >= 0f && rootX < holder.root.width &&
                        rootY >= 0f && rootY < holder.root.height
                    if (!insideRoot) {
                        hoverExit(holder.root)
                    }
                }
            }
            false
        }

        val actions = sbn?.actions
        holder.actions.removeAllViews()

        if (actions != null) {
            val actionLayoutParams = LinearLayout.LayoutParams(
                WRAP_CONTENT,
                WRAP_CONTENT,
            )
            actionLayoutParams.marginStart = Utils.dpToPx(context, 10)
            actionLayoutParams.weight = 1f
//            if (isMediaNotification(sbn)) {
//                for (action in actions) {
//                    val actionIv = ImageView(context)
//                    val resources = context.packageManager
//                        .getResourcesForApplication(sbn.packageName)
//                    val drawable = resources.getDrawable(
//                        resources.getIdentifier(
//                            action.icon.toString() + "",
//                            "drawable",
//                            sbn.packageName
//                        )
//                    )
//                    drawable.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_ATOP)
//                    actionIv.setImageDrawable(drawable)
//                    actionIv.setOnClickListener {
//                        try {
//                            action.actionIntent.send()
//                            itemClickListener?.onItemClick(sbn, holder.root)
//                        } catch (_: CanceledException) {
//                        }
//                    }
//                    holder.actions.addView(actionIv, actionLayoutParams)
//                }
//            } else {
            for (action in actions) {
                val actionTv = TextView(context)
                actionTv.setTextColor(context.getColor(R.color.notification_text_color))
                actionTv.isSingleLine = true
                actionTv.text = action.title

                val params = ViewGroup.LayoutParams(
                    WRAP_CONTENT,
                    WRAP_CONTENT
                )
                actionTv.layoutParams = params
                actionTv.setTypeface(Typeface.DEFAULT_BOLD); // 使用系统默认加粗字体
                actionTv.setOnClickListener {
                    try {
                        val options = ActivityOptions.makeBasic()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                            options.setPendingIntentBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                            )
                        }
                        val displayId = context.display?.displayId
                        if (displayId != null && displayId != Display.INVALID_DISPLAY) {
                            options.launchDisplayId = displayId
                        }
                        action.actionIntent.send(
                            context, 0, null, null, null, null, options.toBundle()
                        )
//                        itemClickListener?.onItemClick(sbn, holder.root)
                        itemClickListener?.onItemClick(sbn, holder.root, action.title.toString())
                    } catch (_: CanceledException) {
                    }
                }
                holder.actions.addView(actionTv, actionLayoutParams)
            }
//            }
        }
    }


    override fun onViewAttachedToWindow(holder: ViewHolder) {
        super.onViewAttachedToWindow(holder)
        Utils.setBackgroundBlurRadius(holder.rootBlur, 70, 10f)
    }

    private fun isTouchInsideView(event: MotionEvent, view: View): Boolean {
        if (view.visibility != View.VISIBLE) return false
        val x = event.x
        val y = event.y
        return x >= view.left && x <= view.right && y >= view.top && y <= view.bottom
    }

    val hoverListener = View.OnHoverListener { v, event ->
        val what = event?.action
        Log.d(TAG, "null() called with: v = $v, event = $event")
        when (what) {
            MotionEvent.ACTION_HOVER_ENTER -> {
                hoverEnter(v)
            }

            MotionEvent.ACTION_HOVER_EXIT -> {
                event.x < v.x + v.width - 5
                hoverExit(v)
            }
        }
        false
    }
    val closeHoverListener = View.OnHoverListener { v, event ->
        val viewGroup = v.parent as ViewGroup
        hoverEnter(viewGroup)
        false
    }


    private fun hoverExit(v: View?) {
        v?.setBackgroundResource(R.drawable.round_rect_10dp_bf)
        val close = v?.findViewById<ImageView>(R.id.iv_close)
        val elapsed = v?.findViewById<View>(R.id.tv_elapsed)
        close?.visibility = View.GONE
        elapsed?.visibility = View.VISIBLE
    }

    private fun hoverEnter(v: View?) {
        v?.setBackgroundResource(R.drawable.round_rect_10dp_fa)
        val close = v?.findViewById<ImageView>(R.id.iv_close)
        val elapsed = v?.findViewById<View>(R.id.tv_elapsed)
        // 不可清除的通知即使 hover 也不展示关闭按钮，并保留时间显示
        val clearable = close?.tag == true
        close?.visibility = if (clearable) View.VISIBLE else View.GONE
        elapsed?.visibility = if (clearable) View.GONE else View.VISIBLE
    }

    interface OnNotificationClickListener {
        fun onNotificationClicked(notification: StatusBarNotification, item: View?)
        fun onNotificationLongClicked(notification: StatusBarNotification?, item: View?)
        fun onNotificationCancelClicked(notification: StatusBarNotification, item: View?)
    }

    class ViewHolder( appInfoLayout: ViewGroup)  : RecyclerView.ViewHolder(appInfoLayout){

        val iconIv: ImageView = appInfoLayout.findViewById(R.id.image_icon)!!
        val nameTv: TextView = appInfoLayout.findViewById(R.id.tv_name)!!
        val elapsedTv: TextView = appInfoLayout.findViewById(R.id.tv_elapsed)!!
        val titleTv: TextView = appInfoLayout.findViewById(R.id.tv_title)!!
        val contentTv: TextView = appInfoLayout.findViewById(R.id.tv_content)!!
        val closeIv: ImageView = appInfoLayout.findViewById(R.id.iv_close)!!
        val root: RelativeLayout = appInfoLayout.findViewById(R.id.root)!!
        val rootBlur: ViewGroup = appInfoLayout.findViewById(R.id.root_blur)!!
        val actions: ViewGroup = appInfoLayout.findViewById(R.id.notification_actions_layout)!!


        fun bind(notification: StatusBarNotification,
                 listener: NotificationService) {
            itemView.setOnClickListener { v: View? ->
                listener.onNotificationClicked(
                    notification,
                    v
                )
            }
            itemView.setOnLongClickListener { v: View? ->
                listener.onNotificationLongClicked(notification, v)
                true
            }

            val closeHoverListener = object :View.OnHoverListener {
                override fun onHover(v: View?, event: MotionEvent?): Boolean {
                    val what = event?.action
                    when (what) {
                        MotionEvent.ACTION_HOVER_ENTER -> {
                            closeIv.background = itemView.context.resources.getDrawable(R.drawable.gray_circle)
                        }

                        MotionEvent.ACTION_HOVER_EXIT -> {
                            closeIv.background = null
                        }
                    }
                    return false
                }
            }
//            closeIv.setOnHoverListener(closeHoverListener)
            closeIv.setOnClickListener {
                listener.cancelNotification(notification.key)
            }
            if(notification.isClearable){
                closeIv.visibility = View.VISIBLE
            }else{
                closeIv.visibility = View.GONE
            }
        }
    }

    fun notifyData(notifications: Array<DesktopNotification>?) {
        if(notifications.isNullOrEmpty()){
            // 通知被全部清空时必须同时清空列表并刷新，否则会残留已删除的行
            notificationList?.clear()
            notifyDataSetChanged()
            return
        }
        if(!notifications.isNullOrEmpty()){
            val toMutableList = notifications?.toMutableList()
            notificationList?.clear()
            if (toMutableList != null) {
                notificationList?.addAll(toMutableList)
//                for(i in 1..5){
//                    notificationList?.addAll(toMutableList)
//                }
            }
            notificationList?.stream()?.sorted { o1, o2 ->
                (o1?.postTime ?: 0L).compareTo(o2?.postTime ?: 0L)
            }
            notifyDataSetChanged()
        }
    }

    companion object {
        private const val TAG = "SlideNotificationAdapter"
    }

    init {
        val toMutableList = notifications?.toMutableList()
        notificationList = toMutableList as ArrayList<DesktopNotification>?
    }
}

interface OnNotificationItemClickListener {
    fun onItemClick(sbn: DesktopNotification, item: View?)

    fun onItemClick(sbn: DesktopNotification, item: View?, action:String)

    fun onItemCancelClick(sbn: DesktopNotification, item: View?)
}
