package tw.nekomimi.nekogram.ui.icons

import app.exteraless.icons.BaseIconPacks

class SolarIcons {
    companion object {
        fun getConversion(icon: Int): Int {
            return BaseIconPacks.getSolar().get(icon, icon)
        }
    }
}
