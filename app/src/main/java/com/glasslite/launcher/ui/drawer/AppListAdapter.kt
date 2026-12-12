package com.glasslite.launcher.ui.drawer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.glasslite.launcher.R
import com.glasslite.launcher.data.AppRepository
import com.glasslite.launcher.data.PrefsManager
import com.glasslite.launcher.data.model.AppInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class AppListAdapter(
    private val scope: CoroutineScope,
    private val repository: AppRepository,
    initialMode: String = PrefsManager.DRAWER_MODE_GRID,
    private val onAppClick: (AppInfo) -> Unit,
    private val onAppLongClick: ((View, AppInfo) -> Unit)? = null
) : ListAdapter<AppInfo, AppListAdapter.AppViewHolder>(AppDiffCallback) {

    private var currentMode: String = initialMode

    fun setDisplayMode(mode: String): Boolean {
        if (currentMode == mode) return false
        currentMode = mode
        return true
    }

    override fun getItemViewType(position: Int): Int {
        return if (currentMode == PrefsManager.DRAWER_MODE_LIST) {
            VIEW_TYPE_LIST
        } else {
            VIEW_TYPE_GRID
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val layoutRes = if (viewType == VIEW_TYPE_LIST) {
            R.layout.item_app_list
        } else {
            R.layout.item_app_grid
        }
        val view = LayoutInflater.from(parent.context).inflate(layoutRes, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    override fun onViewRecycled(holder: AppViewHolder) {
        super.onViewRecycled(holder)
        holder.clear()
    }

    inner class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.iv_app_icon)
        private val tvLabel: TextView = itemView.findViewById(R.id.tv_app_label)

        private var iconJob: Job? = null
        private var boundKey: String? = null

        fun bind(app: AppInfo) {
            iconJob?.cancel()
            boundKey = app.componentKey

            tvLabel.text = app.label
            itemView.contentDescription = app.label
            itemView.setOnClickListener { onAppClick(app) }
            if (onAppLongClick != null) {
                itemView.setOnLongClickListener {
                    onAppLongClick.invoke(it, app)
                    true
                }
            } else {
                itemView.setOnLongClickListener(null)
            }

            val cached = repository.getCachedIcon(app.componentKey)
            if (cached != null) {
                ivIcon.setImageBitmap(cached)
                return
            }

            ivIcon.setImageDrawable(null)
            iconJob = scope.launch {
                val bitmap = repository.loadIcon(app)
                if (boundKey == app.componentKey) {
                    ivIcon.setImageBitmap(bitmap)
                }
            }
        }

        fun clear() {
            iconJob?.cancel()
            iconJob = null
            boundKey = null
        }
    }

    private object AppDiffCallback : DiffUtil.ItemCallback<AppInfo>() {
        override fun areItemsTheSame(oldItem: AppInfo, newItem: AppInfo): Boolean {
            return oldItem.componentKey == newItem.componentKey
        }

        override fun areContentsTheSame(oldItem: AppInfo, newItem: AppInfo): Boolean {
            return oldItem == newItem
        }
    }

    companion object {
        private const val VIEW_TYPE_GRID = 0
        private const val VIEW_TYPE_LIST = 1
    }
}
