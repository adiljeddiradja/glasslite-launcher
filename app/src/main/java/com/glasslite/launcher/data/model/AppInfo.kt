package com.glasslite.launcher.data.model

data class AppInfo(
    val label: String,
    val packageName: String,
    val activityName: String,
    val isHidden: Boolean = false,
    val isPinned: Boolean = false
) {
    val componentKey: String
        get() = "$packageName/$activityName"
}
