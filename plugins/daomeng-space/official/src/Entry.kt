package com.water.widget.official.daomeng

import com.water.widget.ConfigActivity
import com.water.widget.flutter.*

internal class Entry : OfficialEntry {
    override fun create(activity: ConfigActivity, screens: ModuleSystemScreens): ModuleBackend =
        DreamModule(activity.applicationContext)
}
