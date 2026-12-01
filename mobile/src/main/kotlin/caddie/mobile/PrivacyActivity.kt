package caddie.mobile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/** Opens the privacy policy, which says what is written to Health Connect and why. */
class PrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(POLICY_URL)))
        } catch (_: ActivityNotFoundException) {
        }
        finish()
    }

    private companion object {
        const val POLICY_URL = "https://github.com/imdaddymc/round-caddie-wearos/blob/main/docs/PRIVACY.md"
    }
}
