package app.rei.smartreply

import android.app.Application

class SmartReplyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppSettings.init(this)
        Store.init(this)
        ModelManager.init(this)
        Presenter.init(this)
        Coordinator.init(this)
        AppLog.line("APP-START model=${ModelManager.state}")
    }
}
