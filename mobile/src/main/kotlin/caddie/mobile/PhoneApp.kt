package caddie.mobile

import android.app.Application

class PhoneApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RoundStore.init(this)
    }
}
