package com.water.widget.flutter

import com.water.widget.ConfigActivity

/** Binary interface shared with the five publisher-signed packages. */
internal interface OfficialEntry {
    fun create(activity: ConfigActivity, screens: ModuleSystemScreens): ModuleBackend
}
