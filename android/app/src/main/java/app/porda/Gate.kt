package app.porda

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** App lock: asks for the fingerprint, face or screen lock of the phone. The app never sees or keeps any of them. */
class Gate(private val app: App) : Application.ActivityLifecycleCallbacks {
    companion object { const val ASK = 20 }
    private var started = 0; private var open = false; private var left = 0L; private var asking = false; private var said = false     // "no" was the answer: the button asks again, not the app
    private var cover: LinearLayout? = null; private var then: (() -> Unit)? = null
    init { app.registerActivityLifecycleCallbacks(this) }
    val possible: Boolean get() = (app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure

    override fun onActivityStarted(a: Activity) {
        if (started++ == 0 && !asking && left > 0 && SystemClock.elapsedRealtime() - left > 60_000) open = false   // a minute away is still the same visit
        if (!app.settings.on("lock") || !possible) { open = true; return }
        if (!open && !asking) hide(a)
    }
    override fun onActivityStopped(a: Activity) { if (--started <= 0) { started = 0; left = SystemClock.elapsedRealtime() } }
    override fun onActivityResumed(a: Activity) { if (cover?.context === a && !asking && !said) ask(a, null) }
    override fun onActivityDestroyed(a: Activity) { if (cover?.context === a) { cover = null; asking = false } }
    override fun onActivityCreated(a: Activity, b: Bundle?) { }
    override fun onActivityPaused(a: Activity) { }
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) { }

    private fun hide(a: Activity) {
        said = false; if (cover?.context === a) return
        val d = a.resources.displayMetrics.density
        cover = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(Color.parseColor("#0C0F14")); isClickable = true; elevation = 100 * d
            addView(TextView(a).apply { this.text = a.getString(R.string.app_name) + " is locked"; textSize = 22f; setTextColor(Color.WHITE); setPadding(0, 0, 0, (20 * d).toInt()) })
            addView(Button(a).apply { this.text = "Unlock"; isAllCaps = false; textSize = 16f; setOnClickListener { ask(a, null) } }, LinearLayout.LayoutParams((180 * d).toInt(), -2))
        }
        a.addContentView(cover, ViewGroup.LayoutParams(-1, -1))
    }
    private fun passed() { asking = false; open = true; cover?.let { (it.parent as? ViewGroup)?.removeView(it) }; cover = null; val t = then; then = null; t?.invoke() }
    private fun refused() { asking = false; then = null; said = true }

    /** Asks the owner of the phone; [ok] runs only when it was them. */
    @Suppress("DEPRECATION") fun ask(a: Activity, ok: (() -> Unit)?) {
        if (asking) return; asking = true; then = ok
        try {
            if (Build.VERSION.SDK_INT >= 30) BiometricPrompt.Builder(a).setTitle(a.getString(R.string.app_name)).setSubtitle("Unlock with your fingerprint or screen lock").setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL).build()
                .authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = passed(); override fun onAuthenticationError(c: Int, m: CharSequence) = refused() })
            else { val i = (a.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).createConfirmDeviceCredentialIntent(a.getString(R.string.app_name), "Unlock to go on"); if (i == null) passed() else a.startActivityForResult(i, ASK) }
        } catch (e: Exception) { refused() }
    }
    fun result(ok: Boolean) { if (ok) passed() else refused() }
}
