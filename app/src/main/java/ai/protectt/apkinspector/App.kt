package ai.protectt.apkinspector

import ai.protectt.apkinspector.util.Prefs
import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(Prefs.themeMode(this))
        if (Prefs.dynamicColor(this)) {
            DynamicColors.applyToActivitiesIfAvailable(this)
        }
    }
}
