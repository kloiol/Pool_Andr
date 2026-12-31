package com.minimalpool

import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.minimalpool.ui.PoolTableView
import com.minimalpool.updater.GitHubUpdater

class MainActivity : AppCompatActivity() {

    private lateinit var poolView: PoolTableView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        poolView = PoolTableView(this) {
            finishAffinity()
        }
        setContentView(poolView)
        hideSystemUI()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (GameSession.currentScreen) {
                    ScreenMode.GAME -> {
                        if (GameSession.isPauseMenuOpen) {
                            GameSession.isPauseMenuOpen = false
                            poolView.invalidate()
                        } else if (!GameSession.isViewingBetterMove) {
                            GameSession.isPauseMenuOpen = true
                            poolView.invalidate()
                        }
                    }
                    ScreenMode.SUMMARY -> {
                        GameSession.currentScreen = ScreenMode.MENU
                        poolView.invalidate()
                    }
                    ScreenMode.BOT_DIFFICULTY -> {
                        GameSession.currentScreen = ScreenMode.MODE_SELECT
                        poolView.invalidate()
                    }
                    ScreenMode.MODE_SELECT -> {
                        GameSession.currentScreen = ScreenMode.MENU
                        poolView.invalidate()
                    }
                    ScreenMode.MENU -> finishAffinity()
                }
            }
        })

        GitHubUpdater.checkForUpdate(this)
    }

    override fun onPause() {
        super.onPause()
        poolView.onHostPause()
    }

    override fun onResume() {
        super.onResume()
        hideSystemUI()
        poolView.onHostResume()
    }

    private fun hideSystemUI() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }
}
