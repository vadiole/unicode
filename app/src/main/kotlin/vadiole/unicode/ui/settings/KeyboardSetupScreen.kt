package vadiole.unicode.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import androidx.core.os.ConfigurationCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import vadiole.unicode.BuildConfig
import vadiole.unicode.R
import vadiole.unicode.UnicodeApp
import vadiole.unicode.data.config.Prototype
import vadiole.unicode.ui.UnicodeActivity
import vadiole.unicode.ui.common.ActionCell
import vadiole.unicode.ui.common.Screen
import vadiole.unicode.ui.common.SettingsGroup
import vadiole.unicode.ui.common.SettingsList
import vadiole.unicode.ui.common.SettingsTopBar
import vadiole.unicode.ui.common.SliderCell
import vadiole.unicode.ui.common.ToggleCell
import vadiole.unicode.ui.common.dp
import vadiole.unicode.ui.common.frameParams
import vadiole.unicode.ui.common.hideKeyboard
import vadiole.unicode.ui.common.linearParams
import vadiole.unicode.ui.common.matchParent
import vadiole.unicode.ui.common.onClick
import vadiole.unicode.ui.common.wrapContent
import vadiole.unicode.ui.keyboard.KeyFeedback
import vadiole.unicode.ui.keyboard.KeyVariants
import vadiole.unicode.ui.keyboard.KeyboardVibration
import vadiole.unicode.ui.keyboard.UnicodeKeyboardService
import java.text.NumberFormat
import java.util.Locale

class KeyboardSetupScreen(context: Context, onBack: () -> Unit) : Screen(context) {
    private val inputMethodManager = context.getSystemService(InputMethodManager::class.java)
    private var enableWatch: Job? = null
    private val enableCell = ActionCell(context, context.getString(R.string.keyboard_setup_enable)).apply {
        setChevron()
        onClick = {
            val wasEnabled = KeyboardStatus.isEnabled(context)
            UnicodeKeyboardService.openSetup(context)
            if (!wasEnabled) returnWhenEnabled()
        }
    }
    private val switchCell = ActionCell(context, context.getString(R.string.keyboard_setup_switch)).apply {
        setChevron()
        onClick = {
            if (isEnabled) {
                tryField.requestFocus()
                showKeyboard()
                inputMethodManager.showInputMethodPicker()
            }
        }
    }
    private val tryField = KeyboardTryField(context).apply {
        addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top > oldBottom - oldTop || top != oldTop) list.revealFocused()
        }
    }
    private val userConfig = UnicodeApp.userConfig.also(KeyVariants::load)
    private var isAdjustingStrength = false
    private val percent = NumberFormat.getPercentInstance(
        Locale.Builder().setLocale(ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()).setUnicodeLocaleKeyword("nu", "latn").build(),
    )
    private val strengthCell = SliderCell(
        context,
        context.getString(R.string.keyboard_vibration_strength),
        KeyboardVibration.MIN_STRENGTH..KeyboardVibration.MAX_STRENGTH,
        KeyFeedback.strength(userConfig),
        formatValue = { percent.format(it) },
    ).apply {
        slider.onValueChanged = { value ->
            setValue(value)
            if (!isAdjustingStrength) saveStrength(value)
        }
        slider.onInteractionChanged = { active ->
            isAdjustingStrength = active
            if (!active) saveStrength(slider.value)
        }
    }
    private val vibrationCell = ToggleCell(context, context.getString(R.string.keyboard_vibration), userConfig.keyboardVibration) { checked ->
        userConfig.keyboardVibration = checked
        KeyFeedback.load(context, userConfig)
        updateStrength()
    }
    private val vibrationGroup = SettingsGroup(context, listOfNotNull(vibrationCell, strengthCell.takeIf { KeyFeedback.canScale(context) }))
    private val list: SettingsList = SettingsList(context).apply {
        add(SettingsGroup(context, listOf(enableCell, switchCell)))
        addFootnote(context.getString(R.string.keyboard_setup_note))
        if (BuildConfig.PROTOTYPES) {
            add(KeyboardVariantsGroup(context, UnicodeApp.userConfig) { prototype ->
                if (prototype == Prototype.VibrationDefault) resetStrength()
                if (tryField.hasFocus()) inputMethodManager.restartInput(tryField)
            })
        }
        add(tryField)
        addFootnote(context.getString(R.string.keyboard_setup_tips))
        addFootnote(context.getString(R.string.keyboard_setup_styles))
        addFootnote(context.getString(R.string.keyboard_setup_return))
        addFootnote(context.getString(R.string.keyboard_setup_come_back))
        add(vibrationGroup, marginTop = 24.dp(context))
    }
    private val vibrationNote = list.addFootnote(context.getString(R.string.keyboard_vibration_note))
    private val selectionObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = updateState()
    }

    init {
        setBackgroundColor(context.getColor(R.color.layer0))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(SettingsTopBar(context, context.getString(R.string.settings_keyboard)) {
                tryField.hideKeyboard()
                onBack()
            }, linearParams(matchParent, wrapContent))
            addView(list, linearParams(matchParent, 0, weight = 1f))
        }, frameParams(matchParent, matchParent))
        updateState()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val uri = Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD)
        context.contentResolver.registerContentObserver(uri, false, selectionObserver)
        updateState()
    }

    override fun onDetachedFromWindow() {
        context.contentResolver.unregisterContentObserver(selectionObserver)
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            enableWatch?.cancel()
            updateState()
        }
    }

    private fun returnWhenEnabled() {
        enableWatch?.cancel()
        enableWatch = launch {
            val enabled = withTimeoutOrNull(ENABLE_WATCH_TIMEOUT) {
                while (!KeyboardStatus.isEnabled(context)) delay(ENABLE_POLL_INTERVAL)
            }
            if (enabled == null || hasWindowFocus()) return@launch
            updateState()
            val intent = Intent(context, UnicodeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            context.startActivity(intent)
        }
    }

    private fun showKeyboard() {
        val activity = context as? Activity
        if (activity != null) {
            WindowCompat.getInsetsController(activity.window, tryField).show(WindowInsetsCompat.Type.ime())
        } else {
            inputMethodManager.showSoftInput(tryField, 0)
        }
    }

    private fun updateState() {
        val isOn = KeyboardStatus.isEnabled(context)
        val isSelected = isOn && KeyboardStatus.isSelected(context)
        enableCell.text = context.getString(if (isOn) R.string.keyboard_setup_manage else R.string.keyboard_setup_enable)
        enableCell.value = if (isOn) context.getString(R.string.keyboard_setup_on) else null
        switchCell.value = if (isSelected) context.getString(R.string.keyboard_setup_selected) else null
        switchCell.isEnabled = isOn
        switchCell.alpha = if (isOn) 1f else DISABLED_ALPHA
        vibrationGroup.visibility = if (isOn) VISIBLE else GONE
        vibrationNote.visibility = if (isOn) VISIBLE else GONE
        updateStrength()
    }

    private fun updateStrength() {
        val isOn = userConfig.keyboardVibration && !KeyVariants.vibrationSystem
        strengthCell.slider.isEnabled = isOn
        strengthCell.alpha = if (isOn) 1f else DISABLED_ALPHA
    }

    private fun resetStrength() {
        KeyVariants.load(userConfig)
        userConfig.keyboardVibrationStrength = -1f
        KeyFeedback.load(context, userConfig)
        val strength = KeyFeedback.strength(userConfig)
        strengthCell.slider.value = strength
        strengthCell.setValue(strength)
        updateStrength()
    }

    private fun saveStrength(value: Float) {
        if (value == KeyFeedback.strength(userConfig)) return
        userConfig.keyboardVibrationStrength = value
        KeyFeedback.load(context, userConfig)
        KeyFeedback.press(strengthCell.slider)
    }

    private companion object {
        const val DISABLED_ALPHA = 0.4f
        const val ENABLE_POLL_INTERVAL = 200L
        const val ENABLE_WATCH_TIMEOUT = 180_000L
    }
}
