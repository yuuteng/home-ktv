package homektv.app

import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import homektv.core.Phase
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The one screen of the TV app. It draws the engine's state and turns remote-control keys into
 * engine calls. Keys that would interrupt the singer (skip, restart, leaving the app) must be
 * pressed twice, because a remote lying on the sofa gets sat on.
 */
class MainActivity : ComponentActivity() {
    private val app get() = application as KtvApp

    private var hint by mutableStateOf<String?>(null)
    private var showQueue by mutableStateOf(false)
    private var hintJob: Job? = null
    private var queueJob: Job? = null
    private var armedKey = 0
    private var armedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { KtvScreen(app, hint, showQueue) }
    }

    override fun onStop() {
        super.onStop()
        // Leaving for the home screen must not keep the song playing unseen.
        lifecycleScope.launch { app.engine.pause() }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (event.repeatCount > 0) return true
        val engine = app.engine
        val now = engine.state.value.now
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ->
                lifecycleScope.launch { if (now?.paused == true) engine.resume() else engine.pause() }
            KeyEvent.KEYCODE_MEDIA_PLAY -> lifecycleScope.launch { engine.resume() }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> lifecycleScope.launch { engine.pause() }

            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_NEXT ->
                if (now != null && confirmed(keyCode, "再按一次右键切歌")) lifecycleScope.launch { engine.skip() }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_PREVIOUS ->
                if (now?.phase == Phase.PLAYING && confirmed(keyCode, "再按一次左键重唱")) lifecycleScope.launch { engine.restart() }

            KeyEvent.KEYCODE_DPAD_UP -> shiftPitch(+1)
            KeyEvent.KEYCODE_DPAD_DOWN -> shiftPitch(-1)

            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_GUIDE -> toggleQueue()

            KeyEvent.KEYCODE_BACK ->
                if (showQueue) toggleQueue()
                else if (now == null || confirmed(keyCode, "再按一次返回键退出")) finish()

            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** True on the second press of the same key within three seconds; the first press only shows [prompt]. */
    private fun confirmed(keyCode: Int, prompt: String): Boolean {
        val t = SystemClock.elapsedRealtime()
        if (armedKey == keyCode && t - armedAt < 3000) {
            armedKey = 0
            showHint(null)
            return true
        }
        armedKey = keyCode
        armedAt = t
        showHint(prompt)
        return false
    }

    private fun shiftPitch(delta: Int) {
        val state = app.engine.state.value
        if (state.now?.phase != Phase.PLAYING) return
        lifecycleScope.launch {
            app.engine.setPitch(state.pitch + delta)
            val pitch = app.engine.state.value.pitch
            showHint(if (pitch == 0) "原调" else if (pitch > 0) "升调 +$pitch" else "降调 $pitch")
        }
    }

    private fun showHint(text: String?) {
        hintJob?.cancel()
        hint = text
        if (text != null) hintJob = lifecycleScope.launch {
            delay(3000)
            hint = null
        }
    }

    private fun toggleQueue() {
        queueJob?.cancel()
        showQueue = !showQueue
        if (showQueue) queueJob = lifecycleScope.launch {
            delay(12_000)
            showQueue = false
        }
    }
}
