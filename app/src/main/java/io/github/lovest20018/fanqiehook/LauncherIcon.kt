package io.github.lovest20018.fanqiehook

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

internal object LauncherIcon {
    private fun alias(context: Context) = ComponentName(context, "${context.packageName}.LauncherAlias")

    fun isHidden(context: Context) =
        context.packageManager.getComponentEnabledSetting(alias(context)) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    fun setHidden(context: Context, hidden: Boolean) {
        if (isHidden(context) == hidden) return
        val state = if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        context.packageManager.setComponentEnabledSetting(alias(context), state, PackageManager.DONT_KILL_APP)
        check(isHidden(context) == hidden)
    }
}
