package com.water.widget.official.xiqueer

import com.water.widget.ConfigActivity
import com.water.widget.flutter.*

internal class Entry : OfficialEntry {
    override fun create(activity: ConfigActivity, screens: ModuleSystemScreens): ModuleBackend =
        AcademicModule(activity.applicationContext, screens)
}
