package com.lagradost.cloudstream3.ui.player

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.airbnb.lottie.LottieAnimationView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.account.AccountSelectActivity2

/**
 * Launcher entry point for the Netflix app identity.
 *
 * Plays the Netflix "N" animation and then hands over to the normal entry point
 * ([AccountSelectActivity2]) so the setup flow, biometric lock and account selection
 * keep working exactly like they do from the default identity.
 */
class NetflixSplashActivity : AppCompatActivity() {

    private var navigated = false
    private val handler = Handler(Looper.getMainLooper())

    private fun goToNext() {
        if (navigated) return
        navigated = true
        startActivity(Intent(this, AccountSelectActivity2::class.java))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // A launcher tap may create another splash on top of an existing task. Return
        // directly to that task instead of replaying the intro or restarting its flow.
        val launcherIntent = intent?.action == Intent.ACTION_MAIN &&
            (intent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true ||
                intent?.hasCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) == true)
        if (launcherIntent && !isTaskRoot) {
            finish()
            return
        }

        /* Immersive splash: hide the status bar (clock, battery, network speed) and the
           navigation bar while the logo animates. Nothing is changed app-wide - the normal
           screens of the app keep their system bars exactly as before. */
        hideSystemBars()

        setContentView(R.layout.activity_netflix_splash)

        val lottie = findViewById<LottieAnimationView>(R.id.lottie_splash)
        lottie.speed = 1.3f
        lottie.addAnimatorUpdateListener { animation ->
            val progress = animation.animatedFraction
            if (progress > 0.55f) {
                val t = ((progress - 0.55f) / 0.45f).coerceIn(0f, 1f)
                lottie.speed = 1.3f - (0.9f * t)
            }
        }
        lottie.addAnimatorListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                goToNext()
            }
        })

        // Never keep the user stuck on the splash if the animation fails to load.
        handler.postDelayed({ goToNext() }, 2500)
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        try {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
            // Fallback for older devices / OEM skins that ignore the controller.
            window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        } catch (_: Throwable) {
            // Never let a cosmetic failure break the launcher entry point.
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
