package caddie.wear

import android.app.Application

class CaddieApp : Application() {
    lateinit var controller: RoundController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = RoundController(this)
    }
}
