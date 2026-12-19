package com.passport.wubi86

import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Paint
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.passport.quickcore.Candidate
import com.passport.quickcore.CompositionEngine
import com.passport.quickcore.QuickEngine
import com.passport.quickcore.QuickLearning
import com.passport.quickcore.UserModel
import com.passport.quickcore.QuickVariant
import com.passport.quickcore.StaticModel
import java.util.concurrent.Executors

/** Android lifecycle, the view and dictionary loading. Key semantics live in [InputSession]. */
class WubiImeService : InputMethodService() {
    private lateinit var dictionary: DictionaryRepository
    private lateinit var inputPreferences: InputPreferences
    private lateinit var session: InputSession
    private val mainHandler = Handler(Looper.getMainLooper())
    private val languageRepositories = mutableMapOf<DictionaryKind, DictionaryRepository>()
    private val loadedDictionaries = mutableMapOf<DictionaryKind, Pair<Long, ParsedDictionary>>()
    private var candidateView: KeyboardBarView? = null
    private var wubiLoaded = false

    /** Loads the 速成 data and, later, writes what is learned. One thread, so work stays in order. */
    private val background = Executors.newSingleThreadExecutor()
    private var quickModel: StaticModel? = null
    private var quickModelRequested = false
    private var quickEngine: CompositionEngine? = null
    private var userModel: UserModel? = null
    private var userStore: QuickUserStore? = null
    private val glyphPaint = Paint()
    private val glyphKnown = HashMap<Int, Boolean>()
    private var dictionaryVersion: Long = 0L
    private var customSwitcherVisible = false

    private val sessionDictionaries = object : SessionDictionaries {
        override fun wubiCandidates(code: String): List<Candidate> {
            ensureWubiLoaded()
            return dictionary.candidates(code)
        }

        override fun languageDictionary(kind: DictionaryKind): ParsedDictionary? {
            val repository = languageRepositories.getOrPut(kind) { DictionaryRepository(applicationContext, kind) }
            val cached = loadedDictionaries[kind]
            if (cached != null && cached.first == repository.changeVersion()) return cached.second
            return runCatching { repository.initialize() }.getOrNull()?.also {
                loadedDictionaries[kind] = repository.changeVersion() to it
            } ?: cached?.second
        }

        override fun quickEngine(): CompositionEngine? = quickEngine
    }

    private val sessionView = object : SessionView {
        override val currentPageFirst: String? get() = candidateView?.currentPageFirst
        override fun indexOnPage(position: Int): Int? = candidateView?.indexOnPage(position)
        override fun showNextPage() { candidateView?.showNextPage() }
        override fun showPreviousPage() { candidateView?.showPreviousPage() }
        override fun update(state: StripState) { candidateView?.update(state) }
        override fun showFnHint(text: String?) { candidateView?.showFnHint(text) }
        override fun showXHint(visible: Boolean) { candidateView?.showXHint(visible) }
        override fun updateToolbar(state: ToolbarState) { candidateView?.updateToolbar(state) }
    }

    /** Touches on the button row and the symbol panel. What they type is decided in [InputSession]. */
    private val toolbarListener = object : KeyboardBarView.Listener {
        override fun onShift() = session.onShiftTap(SystemClock.uptimeMillis())
        override fun onShiftPress() = session.onShiftPress()
        override fun onShiftRelease() = session.onShiftRelease()
        override fun onPunctuation(text: String) = session.onToolbarText(text)
        override fun onModeSwitch() = session.onToolbarModeSwitch()
        override fun onSymbolsKey() = session.onSymbolPanelToggle()
        override fun onPanelPage() = session.onSymbolPanelPage()
        override fun onPanelKey(keyCode: Int) = session.onPanelKey(keyCode)
        override fun onEmojiKey() = session.onEmojiToggle()
        override fun onEmoji(text: String) {
            session.onEmoji(text)
            inputPreferences.emojiRecents = EmojiRecents.add(inputPreferences.emojiRecents, text)
        }
        override fun emojiRecents(): List<String> = inputPreferences.emojiRecents
    }

    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            InputPreferences.KEY_THEME -> candidateView?.setDarkMode(
                inputPreferences.themeMode.isDark(resources.configuration),
            )
            InputPreferences.KEY_PROFILE -> {
                applyProfileStrings()
                loadProfileData()
                session.onProfileChanged()
            }
            InputPreferences.KEY_QUICK_VARIANT, InputPreferences.KEY_QUICK_LEARNING -> {
                rebuildQuickEngine()
                session.onQuickEngineChanged()
            }
            InputPreferences.KEY_QUICK_LEARNING_CLEARED -> {
                // Settings already deleted the stored rows.
                userModel?.load(emptyList(), emptyList())
                userStore?.dropPending()
                session.onQuickEngineChanged()
            }
            InputPreferences.KEY_DEVICE_MODE -> session.onDeviceModeChanged()
            InputPreferences.KEY_ENGLISH_SUGGESTIONS, InputPreferences.KEY_ENGLISH_NEXT_WORD ->
                session.onEnglishSettingsChanged()
            else -> Unit
        }
    }

    override fun onCreate() {
        super.onCreate()
        dictionary = DictionaryRepository(applicationContext)
        inputPreferences = InputPreferences(applicationContext)
        loadProfileData()
        session = InputSession(
            editor = EditorBridge({ currentInputConnection }, { currentInputEditorInfo }),
            preferences = inputPreferences,
            dictionaries = sessionDictionaries,
            scheduler = { delayMs, task -> mainHandler.postDelayed(task, delayMs) },
            view = sessionView,
        )
        inputPreferences.registerListener(preferenceListener)
    }

    override fun onCreateInputView(): View {
        return KeyboardBarView(this, inputPreferences.themeMode.isDark(resources.configuration)).also { view ->
            candidateView = view
            applyProfileStrings()
            configureInputMethodPicker()
            view.setCandidateListener(session::onPick)
            view.setListener(toolbarListener)
            view.updateToolbar(session.toolbar)
            session.render()
        }
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return session.hasTextInput
    }

    /**
     * The stock rule turns down an implicit show (an app focusing its box in code, as Telegram does
     * when you come back to a chat) whenever a hardware keyboard is attached, unless "show virtual
     * keyboard" is on. The bar is made for the hardware keyboard, so any text box may show it.
     */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean = session.hasTextInput

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // A restart is the same text box; anything else is a new one, where the row starts hidden.
        if (!restarting) candidateView?.resetCandidateRow()
        traced("onStartInput restarting=$restarting") { startInput(attribute) }
    }

    private fun startInput(attribute: EditorInfo?) {
        session.onStartInput(
            hasTextInput = attribute != null &&
                attribute.inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_NULL,
            policy = EditorBridge.fieldPolicy(attribute?.inputType, attribute?.imeOptions ?: 0),
            cursor = attribute?.initialSelEnd?.takeIf { it >= 0 && it == attribute.initialSelStart },
        )
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        candidateView?.setDarkMode(inputPreferences.themeMode.isDark(resources.configuration))
        if (Build.VERSION.SDK_INT >= 36) {
            // In an IME window, captionBar is the IME navigation bar, not the system gesture area.
            window?.window?.insetsController?.hide(WindowInsets.Type.captionBar())
        }
        session.render()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        candidateView?.setDarkMode(inputPreferences.themeMode.isDark(newConfig))
    }

    override fun onCustomImeSwitcherButtonRequestedVisible(visible: Boolean) {
        customSwitcherVisible = visible
        configureInputMethodPicker()
    }

    private fun applyProfileStrings() {
        candidateView?.setXHintText(inputPreferences.profile.localized(this).getString(R.string.x_layer_hint))
    }

    private fun configureInputMethodPicker() {
        val openPicker: (() -> Unit)? = if (customSwitcherVisible) {
            { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        } else null
        candidateView?.setInputMethodPicker(openPicker)
    }

    override fun onFinishInput() {
        traced("onFinishInput") { session.onFinishInput() }
        saveLearning()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        session.onFinishInputView()
        super.onFinishInputView(finishingInput)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        traced("onUpdateSelection $oldSelStart,$oldSelEnd -> $newSelStart,$newSelEnd composing $candidatesStart,$candidatesEnd") {
            session.onSelectionChanged(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        syncDictionaryIfChanged()
        val consumed = traced({ "down ${describe(event)} consumed=$it" }) { session.onKeyDown(keyInput(keyCode, event)) }
        // Typing into a box whose app never asked for the keyboard: show the bar now.
        if (consumed) showBarIfHidden()
        return consumed || super.onKeyDown(keyCode, event)
    }

    private fun showBarIfHidden() {
        if (Build.VERSION.SDK_INT >= 28 && session.hasTextInput && !isInputViewShown) requestShowSelf(0)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val consumed = traced({ "up ${describe(event)} consumed=$it" }) { session.onKeyUp(keyInput(keyCode, event)) }
        return consumed || super.onKeyUp(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (BuildConfig.DEBUG) Log.d(KEY_TAG, "generic motion ${describe(event)}")
        return super.onGenericMotionEvent(event)
    }

    override fun onTrackballEvent(event: MotionEvent): Boolean {
        if (BuildConfig.DEBUG) Log.d(KEY_TAG, "trackball ${describe(event)}")
        return super.onTrackballEvent(event)
    }

    // ---- debug trace for device checks: key codes, sources and positions only, never text ----

    private fun <T> traced(label: String, block: () -> T): T = traced({ label }, block)

    /** Debug builds: logs the event and whether it ended a 速成 composition. */
    private inline fun <T> traced(label: (T) -> String, block: () -> T): T {
        if (!BuildConfig.DEBUG) return block()
        val before = session.quickComposing
        val result = block()
        val ended = if (before && !session.quickComposing) "  ** ended the composition **" else ""
        Log.d(KEY_TAG, label(result) + ended)
        return result
    }

    private fun describe(event: KeyEvent): String {
        // Letters are not named, so the log never shows what was typed.
        val name = if (event.keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) "LETTER"
        else KeyEvent.keyCodeToString(event.keyCode)
        return "$name scan=${event.scanCode} source=0x${Integer.toHexString(event.source)} " +
            "device=${event.deviceId}(${event.device?.name}) flags=0x${Integer.toHexString(event.flags)} " +
            "meta=0x${Integer.toHexString(event.metaState)} repeat=${event.repeatCount}"
    }

    private fun describe(event: MotionEvent): String =
        "action=${MotionEvent.actionToString(event.action)} source=0x${Integer.toHexString(event.source)} " +
            "device=${event.deviceId}(${event.device?.name}) " +
            "vscroll=${event.getAxisValue(MotionEvent.AXIS_VSCROLL) != 0f} " +
            "hscroll=${event.getAxisValue(MotionEvent.AXIS_HSCROLL) != 0f} " +
            "moved=${event.getAxisValue(MotionEvent.AXIS_X) != 0f || event.getAxisValue(MotionEvent.AXIS_Y) != 0f}"

    private fun keyInput(keyCode: Int, event: KeyEvent) = KeyInput(
        keyCode = KeyMapper.logicalKey(event),
        eventTime = event.eventTime,
        downTime = event.downTime,
        repeatCount = event.repeatCount,
        canceled = event.isCanceled,
        shift = event.isShiftPressed,
        unicodeChar = event.unicodeChar,
        deviceKeyCode = keyCode,
        surface = KeyMapper.isSurfaceGesture(event),
        alt = event.isAltPressed,
        altChar = event.getUnicodeChar(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON),
    )

    /** Loads only what the current profile types with. */
    private fun loadProfileData() {
        when (inputPreferences.profile.mainMode) {
            WubiEngine.Mode.WUBI -> ensureWubiLoaded()
            WubiEngine.Mode.QUICK -> requestQuickModel()
            else -> Unit
        }
    }

    private fun ensureWubiLoaded() {
        if (wubiLoaded) return
        wubiLoaded = true
        runCatching { dictionary.initialize() }
        dictionaryVersion = dictionary.changeVersion()
    }

    private fun requestQuickModel() {
        if (quickModelRequested) return
        quickModelRequested = true
        val loader = QuickModelLoader(applicationContext)
        val store = QuickUserStore(applicationContext)
        background.execute {
            val loaded = runCatching { loader.load() }
            val learned = runCatching { store.load() }.getOrNull()
            mainHandler.post {
                quickModel = loaded.getOrNull()
                quickModel?.let { model ->
                    userStore = store
                    store.onPending = { mainHandler.postDelayed(::saveLearning, SAVE_DELAY_MS) }
                    userModel = UserModel(
                        today = { (System.currentTimeMillis() / DAY_MS).toInt() },
                        isKnownEnglish = { model.englishIndex(it) >= 0 },
                        sink = store,
                    ).also { if (learned != null) it.load(learned.first, learned.second) }
                }
                // After a failure the next profile change tries again; letters still type as English.
                if (quickModel == null) quickModelRequested = false
                rebuildQuickEngine()
                session.onQuickEngineChanged()
            }
        }
    }

    private fun rebuildQuickEngine() {
        val model = quickModel
        val variant = QuickVariant.fromId(inputPreferences.quickVariant) ?: QuickVariant.CJ3
        quickEngine = if (model == null || !model.hasVariant(variant)) null else {
            // With learning switched off the learned data is not read either.
            val learning = userModel?.takeIf { inputPreferences.quickLearning }?.learning(variant)
            val engine = QuickEngine(model, variant, learning ?: QuickLearning.None)
            object : CompositionEngine by engine {
                override fun candidates(raw: String, leftContext: String?): List<Candidate> {
                    val started = System.nanoTime()
                    return engine.candidates(raw, leftContext).filter { canDraw(it.text) }
                        .also { if (BuildConfig.DEBUG) logDecode(raw.length, System.nanoTime() - started) }
                }
            }
        }
    }

    private var decodeCount = 0
    private var decodeTotalNs = 0L
    private var decodeMaxNs = 0L

    /** Debug builds only: decode timing for the device checks. Lengths and times, never text. */
    private fun logDecode(letters: Int, nanos: Long) {
        decodeCount++
        decodeTotalNs += nanos
        decodeMaxNs = maxOf(decodeMaxNs, nanos)
        if (decodeCount == 1 || decodeCount % 50 == 0) {
            val runtime = Runtime.getRuntime()
            Log.d(
                "P26Quick",
                "decode #$decodeCount letters=$letters last=${nanos / 1000}us " +
                    "avg=${decodeTotalNs / decodeCount / 1000}us max=${decodeMaxNs / 1000}us " +
                    "heap=${(runtime.totalMemory() - runtime.freeMemory()) / 1024}KB",
            )
        }
    }

    /** Applies the last pick and writes what was learned since the last save. */
    private fun saveLearning() {
        userModel?.flush()
        val store = userStore ?: return
        val changes = store.drain()
        background.execute { runCatching { store.write(changes) } }
    }

    /** False when the device font lacks a character, as old systems do for some HKSCS characters. */
    private fun canDraw(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            index += Character.charCount(codePoint)
            if (codePoint < 0x3400) continue
            val known = glyphKnown.getOrPut(codePoint) { glyphPaint.hasGlyph(String(Character.toChars(codePoint))) }
            if (!known) return false
        }
        return true
    }

    private fun syncDictionaryIfChanged() {
        if (!wubiLoaded) return
        val latest = dictionary.changeVersion()
        if (latest == dictionaryVersion) return
        runCatching { dictionary.reloadSilently() }.onSuccess {
            dictionaryVersion = latest
            session.onDictionaryReloaded()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        inputPreferences.unregisterListener(preferenceListener)
        // super.onDestroy() can call onFinishInput, which saves on the background
        // executor, so it must run before that executor shuts down.
        super.onDestroy()
        saveLearning()
        userStore?.let { store -> background.execute(store::close) }
        background.shutdown()
        session.onDestroy()
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val SAVE_DELAY_MS = 3_000L
        const val KEY_TAG = "PassportKey"
    }
}
