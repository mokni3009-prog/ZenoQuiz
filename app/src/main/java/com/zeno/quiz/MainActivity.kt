package com.zeno.quiz

import android.app.Activity
import android.app.AlertDialog
import android.app.AlarmManager
import android.app.DownloadManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class MainActivity : Activity() {

    // ---------- data ----------
    data class Q(val text: Map<String, String>, val options: List<Map<String, String>>,
                 val answer: Int, val explanation: Map<String, String>, val qid: String = "")
    data class Category(val id: String, val names: Map<String, String>, val musicRes: Int,
                        val questions: List<Q>)

    private lateinit var prefs: SharedPreferences
    private var lang = "ar"
    private var soundOn = true
    private var themeMode = "system" // system | light | dark
    private var screen = "home" // splash | home | settings | quiz | result
    private lateinit var rootView: LinearLayout
    private lateinit var frameRoot: FrameLayout
    private var splashRunnable: Runnable? = null
    private var celebrationView: View? = null
    private val categories = mutableListOf<Category>()

    // ---------- ui ----------
    private lateinit var content: LinearLayout
    private lateinit var creditView: TextView

    // ---------- game state ----------
    private var current: Category? = null
    private var index = 0
    private var score = 0
    private var correctCount = 0
    private var wrongCount = 0
    private var fiftyUsed = false
    private var extraUsed = false
    private var shuffled: List<Int> = listOf(0, 1, 2, 3) // display position -> original option index
    private var answered = false
    private var timer: CountDownTimer? = null
    private var remainingMs = 30_000L
    private var timerView: TextView? = null
    private var timerBar: ProgressBar? = null
    private var scoreView: TextView? = null
    private val optionButtons = mutableListOf<Button>()
    private var explanationView: TextView? = null
    // auto-advance after answering / timeout (no next button)
    private val advanceHandler = Handler(Looper.getMainLooper())
    private var advanceRunnable: Runnable? = null
    private var mode = "category" // category | daily | rapid
    private var playQuestions: List<Q> = emptyList()
    private var playTitle: Map<String, String> = emptyMap()
    private var questionShownAt = 0L
    private var rapidRemainingMs = 60_000L
    private var rapidSeed = 0L
    private var rapidFinished = false
    private var fiftyButton: Button? = null
    private var quitButton: Button? = null
    private var extraButton: Button? = null
    private var inQuiz = false

    // ---------- audio ----------
    private var music: MediaPlayer? = null
    private var musicRes = 0
    private var tone: MediaPlayer? = null

    // ---------- update ----------
    private var downloadId = -1L
    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
            if (id == downloadId && id != -1L) installDownloaded(id)
        }
    }

    companion object {
        const val NAVY = 0xFF0D1B34.toInt()
        const val SURFACE = 0xFF1B2B47.toInt()
        const val SURFACE2 = 0xFF24365A.toInt()
        const val GOLD = 0xFFF6C453.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val MUTED = 0xFFB9C4D8.toInt()
        const val GREEN = 0xFF1E9E4A.toInt()
        const val RED = 0xFFD93A3A.toInt()
        const val XP_PER_LEVEL = 200
        const val DEVELOPER = "mouhamed belhaj Hammouda"
        const val UPDATE_URL = "https://api.github.com/repos/mokni3009-prog/ZenoQuiz/releases/latest"
    }


    // ---------- theme palette (white light / navy dark, gold identity) ----------
    private val isDark: Boolean get() = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }
    private val surfaceColor get() = if (isDark) SURFACE else 0xFFF4F7FC.toInt()
    private val surface2Color get() = if (isDark) SURFACE2 else WHITE
    private val textColor get() = if (isDark) WHITE else NAVY
    private val mutedColor get() = if (isDark) MUTED else 0xFF5A6B84.toInt()
    private val borderColor get() = if (isDark) 0xFF33497A.toInt() else 0xFFC9D6EA.toInt()
    private val goldText get() = if (isDark) GOLD else 0xFF9A6B00.toInt()

    /**
     * App background (all screens): soft gradient — white melting into a
     * light navy tint in light mode, deep navy gradient in dark mode —
     * with faint gold glows in the corners and large, very transparent
     * question marks for the quiz identity. Drawn, not an image, so it
     * stays light and responsive in portrait; alphas are kept tiny so
     * questions, buttons and the gold header text stay perfectly readable.
     */
    private inner class QuizBackgroundDrawable(private val dark: Boolean) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        // x, y (fractions of size), size (fraction of width), rotation, gold?
        private val marks = arrayOf(
            floatArrayOf(0.88f, 0.10f, 0.62f, 14f, 0f),
            floatArrayOf(0.08f, 0.34f, 0.42f, -12f, 1f),
            floatArrayOf(0.92f, 0.58f, 0.48f, -8f, 1f),
            floatArrayOf(0.14f, 0.82f, 0.58f, 10f, 0f),
            floatArrayOf(0.70f, 0.94f, 0.36f, -16f, 0f)
        )

        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().toFloat(); val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) return
            // base gradient
            paint.shader = LinearGradient(0f, 0f, 0f, h,
                if (dark) intArrayOf(0xFF16294E.toInt(), NAVY, 0xFF081226.toInt())
                else intArrayOf(WHITE, 0xFFEEF3FB.toInt(), 0xFFDFEAF9.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(b, paint)
            // faint gold glows in opposite corners
            val glowAlpha = if (dark) 46 else 34
            for ((cx, cy) in arrayOf(1f to 0f, 0f to 1f)) {
                paint.shader = RadialGradient(w * cx, h * cy, w * 0.85f,
                    Color.argb(glowAlpha, 246, 196, 83), Color.argb(0, 246, 196, 83),
                    Shader.TileMode.CLAMP)
                canvas.drawRect(b, paint)
            }
            paint.shader = null
            // large, very transparent question marks
            for (m in marks) {
                val gold = m[4] > 0.5f
                glyphPaint.color = when {
                    dark && gold -> Color.argb(20, 246, 196, 83)
                    dark -> Color.argb(13, 255, 255, 255)
                    gold -> Color.argb(26, 214, 160, 32)
                    else -> Color.argb(15, 13, 27, 52)
                }
                glyphPaint.textSize = w * m[2]
                canvas.save()
                canvas.rotate(m[3], w * m[0], h * m[1])
                canvas.drawText("?", w * m[0], h * m[1], glyphPaint)
                canvas.restore()
            }
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            paint.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    private fun applyBackground() {
        rootView.background = QuizBackgroundDrawable(isDark)
    }

    /**
     * Golden stars celebration overlay (3-star result only): light drawn
     * particles falling and fading for about 2.6 s, never blocks touches.
     */
    private data class CelebrationStar(val x: Float, val delay: Long, val size: Float,
                                       val drift: Float, val spin: Float, val gold: Boolean)

    private inner class StarsCelebrationView : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val starPath = Path()
        private val stars = List(42) {
            CelebrationStar(Random.nextFloat(), Random.nextLong(0, 700),
                0.5f + Random.nextFloat(), (Random.nextFloat() - 0.5f) * 0.16f,
                (Random.nextFloat() - 0.5f) * 260f, Random.nextFloat() < 0.8f)
        }
        private val startAt = SystemClock.uptimeMillis()
        private val durationMs = 2600L

        init { isClickable = false; isFocusable = false }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val elapsed = SystemClock.uptimeMillis() - startAt
            if (elapsed >= durationMs) {
                (parent as? FrameLayout)?.removeView(this)
                if (celebrationView === this) celebrationView = null
                return
            }
            val w = width.toFloat(); val h = height.toFloat()
            for (star in stars) {
                val t = ((elapsed - star.delay).toFloat() / (durationMs - 500)).coerceIn(0f, 1f)
                if (t <= 0f) continue
                val x = (star.x + star.drift * t) * w
                val y = -0.05f * h + t * 1.1f * h
                val r = dp(11) * star.size
                val fade = when {
                    t < 0.12f -> t / 0.12f
                    t > 0.75f -> (1f - t) / 0.25f
                    else -> 1f
                }
                paint.color = if (star.gold) GOLD else WHITE
                paint.alpha = (225 * fade).toInt()
                starPath.reset()
                for (i in 0 until 10) {
                    val rad = if (i % 2 == 0) r else r * 0.45f
                    val ang = Math.toRadians(-90.0 + i * 36.0 + star.spin * t)
                    val px = (cos(ang) * rad).toFloat()
                    val py = (sin(ang) * rad).toFloat()
                    if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
                }
                starPath.close()
                canvas.save()
                canvas.translate(x, y)
                canvas.drawPath(starPath, paint)
                canvas.restore()
            }
            postInvalidateOnAnimation()
        }
    }

    /**
     * Small elegant burst of golden sparkles around the correct answer.
     * Light, about 750 ms, never blocks touches, explanation or auto-advance.
     */
    private data class BurstSpark(val angle: Double, val dist: Float,
                                  val size: Float, val delay: Long, val gold: Boolean)

    private inner class SparkleBurstView(
        private val cx: Float, private val cy: Float
    ) : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val starPath = Path()
        private val sparks = List(18) {
            BurstSpark(Random.nextDouble(0.0, Math.PI * 2), 0.55f + Random.nextFloat() * 0.75f,
                0.45f + Random.nextFloat() * 0.75f, Random.nextLong(0, 120),
                Random.nextFloat() < 0.85f)
        }
        private val startAt = SystemClock.uptimeMillis()
        private val durationMs = 750L

        init { isClickable = false; isFocusable = false }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val elapsed = SystemClock.uptimeMillis() - startAt
            if (elapsed >= durationMs) {
                (parent as? FrameLayout)?.removeView(this)
                return
            }
            for (spark in sparks) {
                val t = ((elapsed - spark.delay).toFloat() / (durationMs - 120)).coerceIn(0f, 1f)
                if (t <= 0f) continue
                val ease = 1f - (1f - t) * (1f - t)
                val dist = dp(86) * spark.dist * ease
                val x = cx + (cos(spark.angle) * dist).toFloat()
                val y = cy + (sin(spark.angle) * dist * 0.62).toFloat() - dp(14) * t
                val r = dp(8) * spark.size * (1f - t * 0.45f)
                paint.color = if (spark.gold) GOLD else WHITE
                paint.alpha = (235 * (1f - t)).toInt()
                starPath.reset()
                for (i in 0 until 10) {
                    val rad = if (i % 2 == 0) r else r * 0.45f
                    val ang = Math.toRadians(-90.0 + i * 36.0) + spark.angle * t
                    val px = (cos(ang) * rad).toFloat()
                    val py = (sin(ang) * rad).toFloat()
                    if (i == 0) starPath.moveTo(px, py) else starPath.lineTo(px, py)
                }
                starPath.close()
                canvas.save()
                canvas.translate(x, y)
                canvas.drawPath(starPath, paint)
                canvas.restore()
            }
            postInvalidateOnAnimation()
        }
    }

    private fun celebrateCorrect(button: Button) {
        val btnLoc = IntArray(2); button.getLocationOnScreen(btnLoc)
        val frameLoc = IntArray(2); frameRoot.getLocationOnScreen(frameLoc)
        val cx = btnLoc[0] - frameLoc[0] + button.width / 2f
        val cy = btnLoc[1] - frameLoc[1] + button.height / 2f
        frameRoot.addView(SparkleBurstView(cx, cy), FrameLayout.LayoutParams(-1, -1))
    }

    private fun stopCelebration() {
        celebrationView?.let { (it.parent as? FrameLayout)?.removeView(it) }
        celebrationView = null
    }

    /** Short entrance: fade + gentle rise, staggered, never blocks input. */
    private fun animateIn(view: View, delayMs: Long = 0) {
        view.alpha = 0f
        view.translationY = dp(22).toFloat()
        view.animate().alpha(1f).translationY(0f)
            .setStartDelay(delayMs).setDuration(280).start()
    }

    /** Correct answer: brief green pulse. */
    private fun pulse(view: View) {
        view.animate().scaleX(1.05f).scaleY(1.05f).setDuration(140)
            .withEndAction {
                view.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }.start()
    }

    /** Wrong answer: short shake. */
    private fun shake(view: View) {
        val d = dp(9).toFloat()
        view.animate().translationX(-d).setDuration(55).withEndAction {
            view.animate().translationX(d).setDuration(70).withEndAction {
                view.animate().translationX(-d / 2).setDuration(60).withEndAction {
                    view.animate().translationX(0f).setDuration(55).start()
                }.start()
            }.start()
        }.start()
    }

    /** Soft shadow: clear on white, toned down in dark mode. */
    private fun applyShadow(view: View, radiusDp: Int) {
        view.elevation = dp(if (isDark) 2 else 3).toFloat()
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, dp(radiusDp).toFloat())
            }
        }
        view.clipToOutline = false
        if (view is Button) {
            view.stateListAnimator = null
            view.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> v.translationZ = dp(3).toFloat()
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL -> v.translationZ = 0f
                }
                false
            }
        }
    }

    private fun s(ar: String, fr: String, en: String) = when (lang) { "fr" -> fr; "en" -> en; else -> ar }
    private fun credit() = s("طوّر التطبيق: $DEVELOPER",
        "Application développée par : $DEVELOPER",
        "App developed by: $DEVELOPER")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        prefs = getSharedPreferences("zeno_quiz", MODE_PRIVATE)
        lang = prefs.getString("lang", "ar") ?: "ar"
        soundOn = prefs.getBoolean("sound", true)
        themeMode = prefs.getString("theme", "system") ?: "system"
        loadQuestions()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = QuizBackgroundDrawable(isDark)
            clipChildren = false; clipToPadding = false
            // targetSdk 36 draws edge-to-edge: keep every screen (home, quiz,
            // result, settings) below the status bar and above the navigation
            // bar using the real system insets, plus a comfortable extra gap.
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(
                        WindowInsets.Type.statusBars() or
                            WindowInsets.Type.navigationBars() or
                            WindowInsets.Type.displayCutout())
                    v.setPadding(bars.left, bars.top + dp(10), bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(insets.systemWindowInsetLeft,
                        insets.systemWindowInsetTop + dp(10),
                        insets.systemWindowInsetRight,
                        insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        rootView = root
        val scroll = ScrollView(this).apply {
            isFillViewport = false; clipChildren = true; clipToPadding = true
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = true; clipToPadding = true
            val p = dp(18); setPadding(p, p, p, p)
        }
        scroll.addView(content, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        creditView = TextView(this).apply {
            text = credit(); setTextColor(mutedColor); textSize = 13f
            gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        root.addView(creditView, LinearLayout.LayoutParams(-1, -2))
        frameRoot = FrameLayout(this)
        frameRoot.addView(root, FrameLayout.LayoutParams(-1, -1))
        setContentView(frameRoot)
        root.requestApplyInsets()

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        }
        val savedCat = savedInstanceState?.getString("quiz_cat")
        val cat = categories.firstOrNull { it.id == savedCat }
        if (savedInstanceState?.getString("screen") == "quiz" &&
            savedInstanceState.getString("quiz_mode") in listOf("daily", "rapid")) {
            mode = savedInstanceState!!.getString("quiz_mode")!!
            rapidSeed = savedInstanceState.getLong("quiz_seed", 0L)
            rapidRemainingMs = savedInstanceState.getLong("quiz_rapid_ms", 60_000L)
            index = savedInstanceState.getInt("quiz_index", 0)
            score = savedInstanceState.getInt("quiz_score", 0)
            correctCount = savedInstanceState.getInt("quiz_correct", 0)
            wrongCount = savedInstanceState.getInt("quiz_wrong", 0)
            fiftyUsed = savedInstanceState.getBoolean("quiz_fifty", false)
            extraUsed = savedInstanceState.getBoolean("quiz_extra", false)
            if (mode == "daily") buildDailySession() else buildRapidSession(rapidSeed)
            playMusic(R.raw.music_general)
            showQuestion()
            checkForUpdate(silent = true)
        } else if (cat != null && savedInstanceState!!.getString("screen") == "quiz") {
            current = cat
            mode = "category"
            playQuestions = cat.questions
            playTitle = cat.names
            index = savedInstanceState!!.getInt("quiz_index", 0)
            score = savedInstanceState!!.getInt("quiz_score", 0)
            correctCount = savedInstanceState!!.getInt("quiz_correct", 0)
            wrongCount = savedInstanceState!!.getInt("quiz_wrong", 0)
            fiftyUsed = savedInstanceState!!.getBoolean("quiz_fifty", false)
            extraUsed = savedInstanceState!!.getBoolean("quiz_extra", false)
            playMusic(cat.musicRes)
            showQuestion()
            checkForUpdate(silent = true)
        } else if (savedInstanceState == null) {
            showSplash()
        } else {
            showHome()
            checkForUpdate(silent = true)
        }
    }

    // ---------- questions ----------
    private fun loadQuestions() {
        categories.clear()
        val defs = listOf(
            Triple("general", mapOf("ar" to "ثقافة عامة", "fr" to "Culture générale", "en" to "General Knowledge"), R.raw.music_general),
            Triple("football", mapOf("ar" to "كرة القدم", "fr" to "Football", "en" to "Football"), R.raw.music_football),
            Triple("history", mapOf("ar" to "تاريخ وجغرافيا", "fr" to "Histoire et géographie", "en" to "History & Geography"), R.raw.music_history),
            Triple("science", mapOf("ar" to "علوم", "fr" to "Sciences", "en" to "Science"), R.raw.music_science),
            Triple("tunisia", mapOf("ar" to "تونس والعالم العربي", "fr" to "Tunisie et monde arabe", "en" to "Tunisia & Arab World"), R.raw.music_tunisia),
            Triple("cinema", mapOf("ar" to "سينما وفن", "fr" to "Cinéma et art", "en" to "Cinema & Art"), R.raw.music_cinema),
            Triple("technology", mapOf("ar" to "تكنولوجيا", "fr" to "Technologie", "en" to "Technology"), R.raw.music_technology),
            Triple("logic", mapOf("ar" to "ألغاز ومنطق", "fr" to "Énigmes et logique", "en" to "Puzzles & Logic"), R.raw.music_logic)
        )
        val raw = assets.open("questions.json").bufferedReader().use { it.readText() }
        val rootObj = JSONObject(raw)
        for ((id, names, music) in defs) {
            val arr = rootObj.getJSONArray(id)
            val qs = mutableListOf<Q>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                fun loc(obj: JSONObject) = mapOf(
                    "ar" to obj.getString("ar"), "fr" to obj.getString("fr"), "en" to obj.getString("en"))
                val opts = o.getJSONArray("options")
                qs.add(Q(loc(o.getJSONObject("q")),
                    (0 until opts.length()).map { loc(opts.getJSONObject(it)) },
                    o.getInt("answer"), loc(o.getJSONObject("explanation")), "$id:$i"))
            }
            categories.add(Category(id, names, music, qs))
        }
    }

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    /** Rounded vertical gradient with optional stroke — base of every button/card. */
    private fun gradientBg(colors: IntArray, radiusDp: Int,
                           strokeColor: Int = 0, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
            cornerRadius = dp(radiusDp).toFloat()
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    /** Professional button surface: gradient, gold/navy stroke, clear pressed
     *  state and a soft ripple clipped to the rounded corners. */
    private fun buttonBg(normal: IntArray, pressed: IntArray, radiusDp: Int,
                         strokeColor: Int, rippleColor: Int): Drawable {
        val states = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),
                gradientBg(pressed, radiusDp, strokeColor, 1))
            addState(intArrayOf(), gradientBg(normal, radiusDp, strokeColor, 1))
        }
        val mask = GradientDrawable().apply {
            setColor(WHITE); cornerRadius = dp(radiusDp).toFloat()
        }
        return RippleDrawable(ColorStateList.valueOf(rippleColor), states, mask)
    }

    private fun goldBg(): Drawable = buttonBg(
        intArrayOf(0xFFFFE29A.toInt(), GOLD, 0xFFE8A93D.toInt()),
        intArrayOf(0xFFF6C453.toInt(), 0xFFE8A93D.toInt(), 0xFFD18F1F.toInt()),
        18, 0xFFD18F1F.toInt(), 0x55FFFFFF)

    private fun ghostBg(): Drawable = if (isDark) buttonBg(
        intArrayOf(0xFF2A4066.toInt(), SURFACE2, SURFACE),
        intArrayOf(SURFACE2, SURFACE, NAVY),
        18, GOLD, 0x44F6C453) else buttonBg(
        intArrayOf(WHITE, 0xFFF7FAFF.toInt(), 0xFFEDF2FA.toInt()),
        intArrayOf(0xFFEDF2FA.toInt(), 0xFFDFE9F6.toInt(), 0xFFD2E0F2.toInt()),
        18, 0xFFE8A93D.toInt(), 0x33E8A93D)

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = gradientBg(
            if (isDark) intArrayOf(0xFF22355A.toInt(), SURFACE, 0xFF16263F.toInt())
            else intArrayOf(WHITE, 0xFFF7FAFF.toInt(), 0xFFEDF2FA.toInt()),
            20, if (isDark) 0xFF3A5484.toInt() else 0xFFD8E3F2.toInt(), 1)
        val p = dp(16); setPadding(p, p, p, p)
        applyShadow(this, 20)
    }
    private fun label(text: String, size: Float, color: Int, bold: Boolean = false,
                      gravity: Int = Gravity.CENTER): TextView = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); this.gravity = gravity
        if (bold) setTypeface(typeface, Typeface.BOLD)
        layoutDirection = if (lang == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }
    private fun goldButton(text: String): Button = Button(this).apply {
        this.text = text; textSize = 17f; setTextColor(NAVY)
        setTypeface(typeface, Typeface.BOLD)
        letterSpacing = 0.01f
        background = goldBg()
        minHeight = dp(54)
        setPadding(dp(18), dp(13), dp(18), dp(13))
        isAllCaps = false
        applyShadow(this, 18)
    }
    private fun ghostButton(text: String): Button = Button(this).apply {
        this.text = text; textSize = 15f; setTextColor(goldText)
        setTypeface(typeface, Typeface.BOLD)
        background = ghostBg()
        minHeight = dp(50)
        setPadding(dp(14), dp(11), dp(14), dp(11))
        isAllCaps = false
        applyShadow(this, 18)
    }
    /** Premium vector icon at the start of a button, tinted to the palette. */
    private fun withIcon(button: Button, res: Int, tint: Int): Button {
        val icon = getDrawable(res)?.mutate()?.apply { setTint(tint) }
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
        button.compoundDrawablePadding = dp(9)
        return button
    }

    /** Professional vector volume icon (on/off), tinted to the palette. */
    private fun volumeIcon(): Drawable =
        getDrawable(if (soundOn) R.drawable.ic_volume_on else R.drawable.ic_volume_off)!!.apply {
            setTint(GOLD)
        }

    /** Round professional sound button with the vector volume icon. */
    private fun soundIconButton(onToggle: () -> Unit): ImageButton = ImageButton(this).apply {
        setImageDrawable(volumeIcon())
        contentDescription = s("الصوت", "Son", "Sound")
        background = buttonBg(
            intArrayOf(0xFF2A4066.toInt(), SURFACE2, NAVY),
            intArrayOf(SURFACE2, SURFACE, 0xFF081226.toInt()),
            24, GOLD, 0x44F6C453)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val p = dp(11); setPadding(p, p, p, p)
        applyShadow(this, 24)
        setOnClickListener {
            soundOn = !soundOn
            prefs.edit().putBoolean("sound", soundOn).apply()
            setImageDrawable(volumeIcon())
            onToggle()
        }
    }

    private fun spacer(h: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, dp(h))
    }
    private fun starsText(n: Int) = "★".repeat(n) + "☆".repeat(3 - n)

    // ---------- audio ----------
    private fun playMusic(res: Int) {
        if (!soundOn) return
        if (music != null && musicRes == res) { try { music?.start() } catch (_: Exception) {}; return }
        music?.release()
        musicRes = res
        music = MediaPlayer.create(this, res)?.apply {
            isLooping = true; setVolume(0.35f, 0.35f); start()
        }
    }
    private fun stopMusic() { music?.pause() }
    private fun playTone(res: Int) {
        if (!soundOn) return
        tone?.release()
        tone = MediaPlayer.create(this, res)?.apply { setVolume(0.9f, 0.9f); start() }
    }


    private fun refreshChrome() {
        applyBackground()
        creditView.text = credit()
        creditView.setTextColor(mutedColor)
        content.layoutDirection = if (lang == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }

    /** Splash with the logo for about a second; loading already happened in
     *  onCreate, so this adds no artificial startup delay beyond the show. */
    private fun showSplash() {
        screen = "splash"
        content.removeAllViews()
        refreshChrome()
        content.addView(spacer(90))
        val splashLogo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(dp(190), dp(190)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        content.addView(splashLogo)
        content.addView(spacer(14))
        content.addView(label("Zeno Quiz", 34f, goldText, bold = true))
        splashRunnable = Runnable {
            if (screen == "splash") {
                showHome()
                checkForUpdate(silent = true)
            }
        }
        advanceHandler.postDelayed(splashRunnable!!, 1000)
    }

    private fun showHome() {
        screen = "home"
        inQuiz = false
        stopCelebration()
        timer?.cancel()
        cancelAdvance()
        current = null
        content.removeAllViews()
        refreshChrome()
        // Luxury grid home: compact brand row, navy player card,
        // two large challenge buttons, then 8 categories in a 2x4 grid.
        // Fixed heights + explicit margins + clipped scroll content:
        // cards can never overlap while scrolling.
        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            clipChildren = true; clipToPadding = true
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }
        brandRow.addView(logo, LinearLayout.LayoutParams(dp(64), dp(64)))
        val brandText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brandText.addView(label("Zeno Quiz", 30f, goldText, bold = true,
            gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
        brandText.addView(label(
            s("800 سؤال • 8 أصناف", "800 questions • 8 catégories",
              "800 questions • 8 categories"), 14f, mutedColor,
            gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
        brandRow.addView(brandText, LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(10), 0, dp(10), 0)
        })
        // Small circular settings button: elegant gear, works light & dark
        val settingsBtn = ImageButton(this).apply {
            setImageDrawable(getDrawable(R.drawable.ic_settings)?.mutate()?.apply { setTint(GOLD) })
            contentDescription = s("الإعدادات", "Paramètres", "Settings")
            background = buttonBg(
                intArrayOf(0xFF2A4066.toInt(), SURFACE2, NAVY),
                intArrayOf(SURFACE2, SURFACE, 0xFF081226.toInt()),
                24, GOLD, 0x44F6C453)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            val pad = dp(11); setPadding(pad, pad, pad, pad)
            applyShadow(this, 24)
            setOnClickListener { showSettings() }
        }
        brandRow.addView(settingsBtn, LinearLayout.LayoutParams(dp(48), dp(48)))
        content.addView(brandRow)
        content.addView(spacer(12))

        // Navy player card: level, title, XP, streak
        val xp = prefs.getInt("xp", 0)
        val level = levelOf(xp)
        val streak = prefs.getInt("daily_streak", 0)
        val playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradientBg(
                intArrayOf(0xFF2A4066.toInt(), SURFACE2, NAVY), 22, GOLD, 1)
            val p = dp(16); setPadding(p, p, p, p)
            clipChildren = true; clipToPadding = true
            applyShadow(this, 22)
        }
        playerCard.addView(label(
            s("المستوى ", "Niveau ", "Level ") + level + "  •  " + levelTitle(level),
            21f, GOLD, bold = true,
            gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
        playerCard.addView(spacer(8))
        val xpBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = XP_PER_LEVEL; progress = xp % XP_PER_LEVEL
            progressDrawable?.setTint(GOLD)
            if (Build.VERSION.SDK_INT >= 21)
                progressBackgroundTintList = ColorStateList.valueOf(0xFF3A5484.toInt())
        }
        playerCard.addView(xpBar, LinearLayout.LayoutParams(-1, dp(10)))
        playerCard.addView(spacer(6))
        playerCard.addView(label(
            (xp % XP_PER_LEVEL).toString() + " / " + XP_PER_LEVEL + " XP" +
            s("  •  المجموع: ", "  •  Total : ", "  •  Total: ") + xp +
            s("  •  سلسلة التحدي: ", "  •  Série : ", "  •  Streak: ") + streak +
            s(" يوم", " jour(s)", " day(s)"),
            13f, 0xFFD8E3F2.toInt(),
            gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
        content.addView(playerCard)
        content.addView(spacer(12))

        // Two large challenge buttons side by side
        val todayDone = prefs.getString("daily_last_date", "") == todayKey()
        val challengeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true; clipToPadding = true
        }
        val dailyBtn = withIcon(goldButton(
            if (todayDone) s("التحدي اليومي ✓", "Défi du jour ✓", "Daily ✓")
            else s("التحدي اليومي", "Défi du jour", "Daily challenge")),
            R.drawable.ic_calendar, NAVY).apply { textSize = 16f; minHeight = dp(64) }
        dailyBtn.setOnClickListener { if (todayDone) showDailyResult() else startDaily() }
        challengeRow.addView(dailyBtn, LinearLayout.LayoutParams(0, dp(64), 1f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        val rapidBtn = withIcon(goldButton(
            s("التحدي السريع", "Défi rapide", "Rapid challenge")),
            R.drawable.ic_bolt, NAVY).apply { textSize = 16f; minHeight = dp(64) }
        rapidBtn.setOnClickListener { startRapid() }
        challengeRow.addView(rapidBtn, LinearLayout.LayoutParams(0, dp(64), 1f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        content.addView(challengeRow)
        content.addView(label(
            s("10 أسئلة كل يوم  •  60 ثانية للتحدي السريع",
              "10 questions par jour  •  60 secondes en défi rapide",
              "10 questions daily  •  60 seconds rapid"), 13f, mutedColor))
        content.addView(spacer(12))

        // Categories: 2 x 4 square luxury grid
        var row: LinearLayout? = null
        for ((idx, cat) in categories.withIndex()) {
            if (idx % 2 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    clipChildren = true; clipToPadding = true
                }
                content.addView(row)
            }
            val best = prefs.getInt("best_${cat.id}", Int.MIN_VALUE)
            val stars = prefs.getInt("stars_${cat.id}", 0)
            val catProgress = prefs.getInt("progress_${cat.id}", 0)
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = gradientBg(
                    if (isDark) intArrayOf(0xFF22355A.toInt(), SURFACE, 0xFF16263F.toInt())
                    else intArrayOf(WHITE, 0xFFF7FAFF.toInt(), 0xFFEDF2FA.toInt()),
                    20, if (isDark) 0xFF3A5484.toInt() else 0xFFD8E3F2.toInt(), 1)
                val p = dp(10); setPadding(p, p, p, p)
                clipChildren = true; clipToPadding = true
                isClickable = true; isFocusable = true
                applyShadow(this, 20)
                setOnClickListener {
                    startCategory(cat, resume = catProgress in 1 until cat.questions.size)
                }
            }
            val badge = FrameLayout(this).apply {
                background = gradientBg(
                    intArrayOf(0xFF2A4066.toInt(), SURFACE2, NAVY), 30, GOLD, 1)
                clipChildren = true; clipToPadding = true
            }
            val icon = ImageView(this).apply {
                setImageDrawable(getDrawable(categoryIconRes(cat.id))?.apply { setTint(GOLD) })
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val p = dp(13); setPadding(p, p, p, p)
                contentDescription = cat.names[lang] ?: cat.id
            }
            badge.addView(icon, FrameLayout.LayoutParams(-1, -1))
            tile.addView(badge, LinearLayout.LayoutParams(dp(60), dp(60)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            })
            tile.addView(spacer(6))
            tile.addView(label(cat.names[lang] ?: cat.id, 16f, textColor, bold = true))
            val info = when {
                catProgress in 1 until cat.questions.size ->
                    s("تابع: ", "Continuer : ", "Continue: ") + (catProgress + 1) + "/100"
                best != Int.MIN_VALUE ->
                    s("الأفضل: ", "Meilleur : ", "Best: ") + best + "  " + starsText(stars)
                else -> s("100 سؤال", "100 questions", "100 questions")
            }
            tile.addView(label(info, 13f, mutedColor))
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = when {
                    catProgress in 1 until cat.questions.size -> catProgress
                    best != Int.MIN_VALUE -> 100
                    else -> 0
                }
                progressDrawable?.setTint(GOLD)
                if (Build.VERSION.SDK_INT >= 21)
                    progressBackgroundTintList = ColorStateList.valueOf(borderColor)
            }
            tile.addView(spacer(6))
            tile.addView(bar, LinearLayout.LayoutParams(-1, dp(7)))
            row!!.addView(tile, LinearLayout.LayoutParams(0, dp(168), 1f).apply {
                setMargins(dp(5), dp(5), dp(5), dp(5))
            })
        }
        content.addView(spacer(12))

        // Secondary actions row
        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = true; clipToPadding = true
        }
        val achBtn = withIcon(ghostButton(s("الإنجازات", "Succès", "Badges")),
            R.drawable.ic_trophy, goldText).apply { textSize = 14f }
        achBtn.setOnClickListener { showAchievements() }
        actionsRow.addView(achBtn, LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        val mistakeCount = prefs.getStringSet("mistakes", emptySet())?.size ?: 0
        val mistakesBtn = withIcon(ghostButton(
            s("أخطائي", "Erreurs", "Mistakes") +
            if (mistakeCount > 0) " ($mistakeCount)" else ""),
            R.drawable.ic_mistakes, goldText).apply { textSize = 14f }
        mistakesBtn.setOnClickListener { showMistakes() }
        actionsRow.addView(mistakesBtn, LinearLayout.LayoutParams(0, -2, 1f).apply {
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
        content.addView(actionsRow)
        content.addView(spacer(10))

        val updateBtn = withIcon(ghostButton(s("تحقق من التحديثات", "Vérifier les mises à jour", "Check for updates")), R.drawable.ic_update, goldText)
        updateBtn.setOnClickListener { checkForUpdate(silent = false) }
        content.addView(updateBtn)
        content.addView(spacer(8))
        content.addView(label(
            s("النسخة ", "Version ", "Version ") + versionName(), 13f, mutedColor))
        playMusic(R.raw.music_general)
    }


    // ---------- settings ----------
    private fun showSettings() {
        screen = "settings"
        inQuiz = false
        timer?.cancel()
        cancelAdvance()
        content.removeAllViews()
        refreshChrome()
        content.addView(label(s("الإعدادات", "Paramètres", "Settings"), 28f, goldText, bold = true))
        content.addView(spacer(18))

        fun sectionTitle(text: String) {
            content.addView(label(text, 18f, textColor, bold = true,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            content.addView(spacer(8))
        }
        fun choiceRow(options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                clipChildren = false; clipToPadding = false
            }
            for ((code, name) in options) {
                val b = if (selected == code) goldButton(name) else ghostButton(name)
                b.textSize = 14f
                b.setOnClickListener { onPick(code) }
                row.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            content.addView(row)
            content.addView(spacer(18))
        }

        sectionTitle(s("اللغة", "Langue", "Language"))
        choiceRow(listOf("ar" to "العربية", "fr" to "Français", "en" to "English"), lang) { code ->
            lang = code
            prefs.edit().putString("lang", code).apply()
            showSettings() // applies immediately, RTL for Arabic
        }

        sectionTitle(s("الوضع الداكن", "Mode sombre", "Dark mode"))
        choiceRow(listOf(
            "light" to s("فاتح", "Clair", "Light"),
            "dark" to s("داكن", "Sombre", "Dark"),
            "system" to s("حسب النظام", "Système", "System")
        ), themeMode) { mode ->
            themeMode = mode
            prefs.edit().putString("theme", mode).apply()
            showSettings() // repaint with the new palette, no flicker
        }

        sectionTitle(s("الصوت", "Son", "Sound"))
        val soundBtn = ghostButton(
            if (soundOn) s("الصوت: مفعّل", "Son : activé", "Sound: on")
            else s("الصوت: مكتوم", "Son : coupé", "Sound: off"))
        withIcon(soundBtn, if (soundOn) R.drawable.ic_volume_on else R.drawable.ic_volume_off, goldText)
        soundBtn.compoundDrawablePadding = dp(10)
        soundBtn.setOnClickListener {
            soundOn = !soundOn
            prefs.edit().putBoolean("sound", soundOn).apply()
            if (soundOn) playMusic(R.raw.music_general) else stopMusic()
            showSettings()
        }
        content.addView(soundBtn)
        content.addView(spacer(18))

        sectionTitle(s("تنبيه التحدي اليومي", "Rappel du défi du jour", "Daily challenge reminder"))
        val reminderOn = prefs.getBoolean("reminder_on", false)
        val reminderBtn = withIcon(ghostButton(
            if (reminderOn) s("التنبيه اليومي: مفعّل", "Rappel quotidien : activé", "Daily reminder: on")
            else s("التنبيه اليومي: متوقف", "Rappel quotidien : arrêté", "Daily reminder: off")),
            R.drawable.ic_calendar, goldText)
        reminderBtn.setOnClickListener {
            if (reminderOn) {
                prefs.edit().putBoolean("reminder_on", false).apply()
                ReminderReceiver.cancel(this)
                showSettings()
            } else {
                // ask notification permission only now, when enabling
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 41)
                }
                prefs.edit().putBoolean("reminder_on", true).apply()
                ReminderReceiver.schedule(this)
                showSettings()
            }
        }
        content.addView(reminderBtn)
        content.addView(spacer(10))
        val rh = prefs.getInt("reminder_hour", 19); val rm = prefs.getInt("reminder_minute", 0)
        val timeBtn = ghostButton(
            s("وقت التنبيه: ", "Heure du rappel : ", "Reminder time: ") +
            String.format(Locale.US, "%02d:%02d", rh, rm))
        timeBtn.setOnClickListener {
            TimePickerDialog(this, { _, h, m ->
                prefs.edit().putInt("reminder_hour", h).putInt("reminder_minute", m).apply()
                if (prefs.getBoolean("reminder_on", false)) ReminderReceiver.schedule(this)
                showSettings()
            }, rh, rm, true).show()
        }
        content.addView(timeBtn)
        content.addView(spacer(22))

        val back = withIcon(goldButton(s("عودة", "Retour", "Back")), R.drawable.ic_back, NAVY)
        back.setOnClickListener { showHome() }
        content.addView(back)
    }

    /** Elegant line icon per category (book, ball, map, atom, crescent). */
    private fun categoryIconRes(id: String): Int = when (id) {
        "football" -> R.drawable.ic_cat_football
        "history" -> R.drawable.ic_cat_history
        "science" -> R.drawable.ic_cat_science
        "tunisia" -> R.drawable.ic_cat_tunisia
        "cinema" -> R.drawable.ic_cat_cinema
        "technology" -> R.drawable.ic_cat_technology
        "logic" -> R.drawable.ic_cat_logic
        else -> R.drawable.ic_cat_general
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
    } catch (_: Exception) { "1.0.0" }

    // ---------- quiz ----------
    private fun startCategory(cat: Category, resume: Boolean) {
        mode = "category"; rapidFinished = false
        current = cat
        playQuestions = cat.questions
        playTitle = cat.names
        if (resume) {
            index = prefs.getInt("progress_${cat.id}", 0)
            score = prefs.getInt("pscore_${cat.id}", 0)
            correctCount = prefs.getInt("pcorrect_${cat.id}", 0)
            wrongCount = prefs.getInt("pwrong_${cat.id}", 0)
            fiftyUsed = prefs.getBoolean("pfifty_${cat.id}", false)
            extraUsed = prefs.getBoolean("pextra_${cat.id}", false)
        } else {
            index = 0; score = 0; correctCount = 0; wrongCount = 0
            fiftyUsed = false; extraUsed = false
            clearProgress(cat.id)
        }
        playMusic(cat.musicRes)
        showQuestion()
    }

    private fun saveProgress() {
        if (mode != "category") return
        val cat = current ?: return
        prefs.edit()
            .putInt("progress_${cat.id}", index)
            .putInt("pscore_${cat.id}", score)
            .putInt("pcorrect_${cat.id}", correctCount)
            .putInt("pwrong_${cat.id}", wrongCount)
            .putBoolean("pfifty_${cat.id}", fiftyUsed)
            .putBoolean("pextra_${cat.id}", extraUsed)
            .apply()
    }

    /** After the colours/explanation show for a moment, go to the next
     *  question (or the result screen after the last one) automatically. */
    private fun scheduleAdvance() {
        cancelAdvance()
        val catAtSchedule = current
        if (playQuestions.isEmpty()) return
        val indexAtSchedule = index
        val r = Runnable {
            advanceRunnable = null
            if (!inQuiz || !answered || screen != "quiz") return@Runnable
            if (mode == "category" && current !== catAtSchedule) return@Runnable
            if (index != indexAtSchedule) return@Runnable
            if (mode == "rapid" && rapidFinished) return@Runnable
            index++
            saveProgress()
            showQuestion()
        }
        advanceRunnable = r
        advanceHandler.postDelayed(r, if (mode == "rapid") 900 else 2800)
    }

    private fun cancelAdvance() {
        advanceRunnable?.let { advanceHandler.removeCallbacks(it) }
        advanceRunnable = null
    }
    private fun clearProgress(id: String) {
        prefs.edit().remove("progress_$id").remove("pscore_$id").remove("pcorrect_$id")
            .remove("pwrong_$id").remove("pfifty_$id").remove("pextra_$id").apply()
    }

    private fun showQuestion() {
        if (playQuestions.isEmpty()) { showHome(); return }
        if (index >= playQuestions.size) { showResult(); return }
        if (mode == "rapid" && rapidFinished) { showResult(); return }
        inQuiz = true
        answered = false
        remainingMs = 30_000L
        questionShownAt = SystemClock.uptimeMillis()
        val q = playQuestions[index]
        shuffled = (0..3).shuffled()
        screen = "quiz"
        content.removeAllViews()
        refreshChrome()

        // one single row: category (start) • question number (centre) • score (end)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val headerFont = try {
            if (Build.VERSION.SDK_INT >= 26) resources.getFont(R.font.ibm_plex_sans_arabic_bold)
            else null
        } catch (_: Exception) { null }
        val catLabel = label(playTitle[lang] ?: "", 16f, goldText, bold = true,
            gravity = Gravity.START or Gravity.CENTER_VERTICAL).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        header.addView(catLabel, LinearLayout.LayoutParams(0, -2, 1.35f))
        val qLabel = label(
            s("السؤال ", "Question ", "Question ") + (index + 1) +
            if (mode == "rapid") "" else "/" + playQuestions.size,
            15f, goldText, bold = true, gravity = Gravity.CENTER).apply { maxLines = 1 }
        header.addView(qLabel, LinearLayout.LayoutParams(0, -2, 1f))
        scoreView = label(s("النقاط: ", "Score : ", "Score: ") + score, 16f, goldText, bold = true,
            gravity = Gravity.END or Gravity.CENTER_VERTICAL).apply { maxLines = 1 }
        header.addView(scoreView, LinearLayout.LayoutParams(0, -2, 1f))
        if (headerFont != null) {
            catLabel.typeface = headerFont
            qLabel.typeface = headerFont
            scoreView?.typeface = headerFont
        }
        content.addView(header)
        content.addView(spacer(8))

        // golden progress through the 100 questions, above the timer;
        // ProgressBar mirrors itself in RTL so direction stays correct
        val progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = playQuestions.size
            progress = index + 1
            progressDrawable?.setTint(GOLD)
            if (Build.VERSION.SDK_INT >= 21) {
                progressBackgroundTintList = ColorStateList.valueOf(borderColor)
            }
            contentDescription = s("التقدم", "Progression", "Progress")
        }
        content.addView(progressBar, LinearLayout.LayoutParams(-1, dp(8)))
        content.addView(spacer(4))

        // timer centred, professional sound button at the end side, clear of
        // the header row and the status bar
        val timerRow = FrameLayout(this)
        timerView = label(if (mode == "rapid") ((rapidRemainingMs + 999) / 1000).toString() else "30", 26f, textColor, bold = true)
        timerRow.addView(timerView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        val soundBtn = soundIconButton {
            if (soundOn) playMusic(current?.musicRes ?: R.raw.music_general) else stopMusic()
        }
        timerRow.addView(soundBtn, FrameLayout.LayoutParams(dp(48), dp(48),
            Gravity.END or Gravity.CENTER_VERTICAL))
        content.addView(timerRow, LinearLayout.LayoutParams(-1, dp(52)))
        timerBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = if (mode == "rapid") 60_000 else 30_000
            progress = if (mode == "rapid") rapidRemainingMs.toInt() else 30_000
            progressDrawable?.setTint(GOLD)
        }
        content.addView(timerBar, LinearLayout.LayoutParams(-1, dp(10)))
        content.addView(spacer(16))

        val qCard = card()
        qCard.addView(label(q.text[lang] ?: "", 21f, textColor, bold = true))
        content.addView(qCard)
        content.addView(spacer(16))

        optionButtons.clear()
        for (pos in 0..3) {
            val optIndex = shuffled[pos]
            val b = Button(this).apply {
                text = (if (lang == "ar") listOf("أ", "ب", "ج", "د")[pos] else listOf("A", "B", "C", "D")[pos]) +
                    ".  " + (q.options[optIndex][lang] ?: "")
                textSize = 17f; setTextColor(textColor); isAllCaps = false
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                background = ghostBg()
                minHeight = dp(58)
                setPadding(dp(16), dp(14), dp(16), dp(14))
                applyShadow(this, 18)
                setOnClickListener { answer(pos) }
            }
            optionButtons.add(b)
            content.addView(b, LinearLayout.LayoutParams(-1, -2))
            content.addView(spacer(10))
        }

        // lifelines
        val life = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fiftyButton = withIcon(ghostButton(s("حذف إجابتين", "50/50", "50/50")), R.drawable.ic_scissors, goldText)
        fiftyButton!!.isEnabled = !fiftyUsed
        fiftyButton!!.alpha = if (fiftyUsed) 0.4f else 1f
        fiftyButton!!.setOnClickListener { useFifty() }
        life.addView(fiftyButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, dp(6), 0) })
        extraButton = withIcon(ghostButton(s("+15 ثانية", "+15 s", "+15s")), R.drawable.ic_timer, goldText)
        extraButton!!.isEnabled = !extraUsed
        extraButton!!.alpha = if (extraUsed) 0.4f else 1f
        extraButton!!.setOnClickListener { useExtra() }
        life.addView(extraButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(6), 0, 0, 0) })
        if (mode != "rapid") content.addView(life)
        content.addView(spacer(14))

        explanationView = label("", 15f, mutedColor).apply {
            visibility = View.INVISIBLE; minHeight = dp(44)
        }
        content.addView(explanationView)
        content.addView(spacer(10))
        val quit = withIcon(ghostButton(
            if (mode == "category") s("العودة إلى الأصناف", "Retour aux catégories", "Back to categories")
            else s("العودة إلى الرئيسية", "Retour à l'accueil", "Back to home")), R.drawable.ic_back, goldText)
        quitButton = quit
        quit.setOnClickListener { if (!answered) { saveProgress(); showHome() } }
        content.addView(quit)

        // gentle entrance for the question and answers (short, staggered);
        // the timer starts immediately and is never delayed by animation
        animateIn(qCard, 0)
        optionButtons.forEachIndexed { i, b -> animateIn(b, 50L + i * 45L) }

        if (mode == "rapid") startRapidTimer() else startTimer(remainingMs)
    }

    private fun startRapidTimer() {
        timer?.cancel()
        if (rapidRemainingMs <= 0) { rapidFinished = true; showResult(); return }
        timer = object : CountDownTimer(rapidRemainingMs, 100) {
            override fun onTick(millisUntilFinished: Long) {
                rapidRemainingMs = millisUntilFinished
                val sec = (millisUntilFinished + 999) / 1000
                timerView?.text = sec.toString()
                timerView?.setTextColor(if (sec <= 10) RED else textColor)
                timerBar?.progress = millisUntilFinished.toInt()
            }
            override fun onFinish() {
                rapidRemainingMs = 0
                rapidFinished = true
                timerView?.text = "0"; timerBar?.progress = 0
                cancelAdvance()
                if (screen == "quiz") showResult()
            }
        }.start()
    }

    private fun startTimer(ms: Long) {
        timer?.cancel()
        remainingMs = ms
        timer = object : CountDownTimer(ms, 100) {
            override fun onTick(millisUntilFinished: Long) {
                remainingMs = millisUntilFinished
                val sec = (millisUntilFinished + 999) / 1000
                timerView?.text = sec.toString()
                timerView?.setTextColor(if (sec <= 5) RED else textColor)
                timerBar?.progress = millisUntilFinished.toInt()
            }
            override fun onFinish() {
                remainingMs = 0
                timerView?.text = "0"
                timerBar?.progress = 0
                if (!answered) answer(-1)
            }
        }.start()
    }

    private fun useFifty() {
        if (answered || fiftyUsed) return
        val q = playQuestions.getOrNull(index) ?: return
        fiftyUsed = true
        fiftyButton?.isEnabled = false; fiftyButton?.alpha = 0.4f
        val wrongPositions = (0..3).filter { shuffled[it] != q.answer }.shuffled().take(2)
        for (pos in wrongPositions) {
            optionButtons[pos].isEnabled = false
            optionButtons[pos].alpha = 0.25f
        }
        saveProgress()
    }

    private fun useExtra() {
        if (answered || extraUsed) return
        extraUsed = true
        extraButton?.isEnabled = false; extraButton?.alpha = 0.4f
        timerBar?.max = (remainingMs + 15_000).toInt()
        startTimer(remainingMs + 15_000)
        saveProgress()
    }

    private fun answer(pos: Int) {
        if (answered) return
        answered = true
        if (mode != "rapid") timer?.cancel()
        val q = playQuestions.getOrNull(index) ?: return
        val correctPos = shuffled.indexOf(q.answer)
        val isCorrect = pos == correctPos
        if (isCorrect) {
            correctCount++
            val elapsedSec = ((SystemClock.uptimeMillis() - questionShownAt) / 1000).toInt()
            score += if (mode == "rapid") 10 + maxOf(0, 10 - elapsedSec) else 1
            onCorrectAnswer(q)
        } else {
            wrongCount++
            if (mode != "rapid") score -= 1
            onWrongAnswer(q)
        }
        scoreView?.text = s("النقاط: ", "Score : ", "Score: ") + score
        playTone(if (isCorrect) R.raw.tone_correct else R.raw.tone_wrong)

        for (i in 0..3) {
            val b = optionButtons[i]
            b.isEnabled = false
            if (i == correctPos || i == pos) b.setTextColor(WHITE)
            b.background = when {
                i == correctPos -> gradientBg(
                    intArrayOf(0xFF2FBF63.toInt(), GREEN, 0xFF147A38.toInt()), 18, WHITE, 2)
                i == pos -> gradientBg(
                    intArrayOf(0xFFF0564F.toInt(), RED, 0xFFB71F1F.toInt()), 18, WHITE, 2)
                else -> gradientBg(
                    if (isDark) intArrayOf(SURFACE2, SURFACE)
                    else intArrayOf(WHITE, 0xFFEDF2FA.toInt()), 18, borderColor, 1)
            }
            applyShadow(b, 18)
            if (i != correctPos && i != pos) b.alpha = 0.55f
        }
        val head = when {
            pos == -1 -> s("انتهى الوقت! ", "Temps écoulé ! ", "Time's up! ")
            isCorrect -> s("إجابة صحيحة! ", "Correct ! ", "Correct! ")
            else -> s("إجابة خاطئة. ", "Faux. ", "Wrong. ")
        }
        // correct answer pulses green with a small golden sparkle burst
        // (only when the player actually picked it — not on timeout);
        // a wrong pick shakes briefly, with no celebration
        pulse(optionButtons[correctPos])
        if (isCorrect) celebrateCorrect(optionButtons[correctPos])
        if (!isCorrect && pos in 0..3) shake(optionButtons[pos])
        explanationView?.text = head + (q.explanation[lang] ?: "")
        explanationView?.visibility = View.VISIBLE
        explanationView?.alpha = 0f
        explanationView?.animate()?.alpha(1f)?.setDuration(260)?.start()
        fiftyButton?.isEnabled = false
        extraButton?.isEnabled = false
        quitButton?.isEnabled = false; quitButton?.alpha = 0.4f
        // progress points at next question once answered (category mode)
        if (mode == "category") current?.let { cat ->
            prefs.edit().putInt("progress_${cat.id}", index + 1)
                .putInt("pscore_${cat.id}", score)
                .putInt("pcorrect_${cat.id}", correctCount)
                .putInt("pwrong_${cat.id}", wrongCount)
                .putBoolean("pfifty_${cat.id}", fiftyUsed)
                .putBoolean("pextra_${cat.id}", extraUsed)
                .apply()
        }
        // no next button: brief feedback pause, then move on by itself
        scheduleAdvance()
    }


    // ---------- XP, levels, achievements, mistakes ----------
    private fun levelOf(xp: Int) = 1 + xp / XP_PER_LEVEL
    private fun levelTitle(level: Int): String = when {
        level >= 10 -> s("أسطورة المعرفة", "Légende du savoir", "Knowledge Legend")
        level >= 7 -> s("عبقري", "Génie", "Genius")
        level >= 5 -> s("خبير", "Expert", "Expert")
        level >= 3 -> s("ذكي", "Intelligent", "Smart")
        level >= 2 -> s("متعلم", "Apprenant", "Learner")
        else -> s("مبتدئ", "Débutant", "Beginner")
    }
    private fun addXp(amount: Int) {
        val before = levelOf(prefs.getInt("xp", 0))
        val xp = prefs.getInt("xp", 0) + amount
        prefs.edit().putInt("xp", xp).apply()
        val after = levelOf(xp)
        if (after > before) Toast.makeText(this,
            s("مستوى جديد: ", "Nouveau niveau : ", "New level: ") + after + " — " + levelTitle(after),
            Toast.LENGTH_LONG).show()
    }
    private fun onCorrectAnswer(q: Q) {
        val streak = prefs.getInt("correct_streak", 0) + 1
        val mistakes = (prefs.getStringSet("mistakes", emptySet()) ?: emptySet()).toMutableSet()
        mistakes.remove(q.qid)
        prefs.edit()
            .putInt("total_correct", prefs.getInt("total_correct", 0) + 1)
            .putInt("correct_streak", streak)
            .putInt("best_streak", maxOf(prefs.getInt("best_streak", 0), streak))
            .putStringSet("mistakes", mistakes)
            .apply()
        addXp(10)
        checkAchievements()
    }
    private fun onWrongAnswer(q: Q) {
        val mistakes = (prefs.getStringSet("mistakes", emptySet()) ?: emptySet()).toMutableSet()
        if (q.qid.isNotEmpty()) mistakes.add(q.qid)
        prefs.edit().putInt("correct_streak", 0).putStringSet("mistakes", mistakes).apply()
    }
    private data class Achievement(val id: String, val title: Map<String, String>,
                                   val desc: Map<String, String>)
    private fun achievements() = listOf(
        Achievement("first_category",
            mapOf("ar" to "الخطوة الأولى", "fr" to "Premier pas", "en" to "First Step"),
            mapOf("ar" to "أكمل أول صنف", "fr" to "Terminer une première catégorie", "en" to "Complete your first category")),
        Achievement("streak_10",
            mapOf("ar" to "سلسلة نارية", "fr" to "Série de feu", "en" to "On Fire"),
            mapOf("ar" to "10 إجابات صحيحة متتالية", "fr" to "10 bonnes réponses d'affilée", "en" to "10 correct answers in a row")),
        Achievement("three_stars",
            mapOf("ar" to "ثلاث نجوم", "fr" to "Trois étoiles", "en" to "Three Stars"),
            mapOf("ar" to "احصل على 3 نجوم في صنف", "fr" to "Obtenir 3 étoiles dans une catégorie", "en" to "Earn 3 stars in a category")),
        Achievement("all_categories",
            mapOf("ar" to "الموسوعي", "fr" to "L'encyclopédiste", "en" to "The Encyclopedist"),
            mapOf("ar" to "أكمل كل الأصناف الثمانية", "fr" to "Terminer les huit catégories", "en" to "Complete all eight categories")),
        Achievement("daily_7",
            mapOf("ar" to "المثابر", "fr" to "Le persévérant", "en" to "The Persistent"),
            mapOf("ar" to "7 أيام متتالية من التحدي اليومي", "fr" to "7 jours de défi du jour d'affilée", "en" to "7 daily challenges in a row")),
        Achievement("correct_100",
            mapOf("ar" to "المئة الأولى", "fr" to "La première centaine", "en" to "First Hundred"),
            mapOf("ar" to "100 إجابة صحيحة في المجموع", "fr" to "100 bonnes réponses au total", "en" to "100 correct answers in total"))
    )
    private fun completedCategories(): Set<String> {
        val done = (prefs.getStringSet("completed_cats", emptySet()) ?: emptySet()).toMutableSet()
        // infer completions from before v1.0.9: a saved best score means finished
        for (cat in categories) if (prefs.contains("best_" + cat.id)) done.add(cat.id)
        return done
    }
    private fun achievementMet(id: String): Boolean = when (id) {
        "first_category" -> completedCategories().isNotEmpty()
        "streak_10" -> prefs.getInt("best_streak", 0) >= 10
        "three_stars" -> categories.any { prefs.getInt("stars_" + it.id, 0) >= 3 }
        "all_categories" -> completedCategories().size >= categories.size
        "daily_7" -> prefs.getInt("daily_streak", 0) >= 7
        "correct_100" -> prefs.getInt("total_correct", 0) >= 100
        else -> false
    }
    private fun checkAchievements() {
        val unlocked = (prefs.getStringSet("ach_unlocked", emptySet()) ?: emptySet()).toMutableSet()
        var changed = false
        for (ach in achievements()) {
            if (ach.id !in unlocked && achievementMet(ach.id)) {
                unlocked.add(ach.id); changed = true
                Toast.makeText(this,
                    s("شارة جديدة: ", "Nouveau badge : ", "New badge: ") + (ach.title[lang] ?: ach.id),
                    Toast.LENGTH_LONG).show()
            }
        }
        if (changed) prefs.edit().putStringSet("ach_unlocked", unlocked).apply()
    }

    // ---------- daily challenge & rapid mode ----------
    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private fun dayKey(offsetDays: Int): String {
        val cal = Calendar.getInstance(); cal.add(Calendar.DAY_OF_YEAR, offsetDays)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }
    private fun buildDailySession() {
        val seed = todayKey().replace("-", "").toLong()
        val all = categories.flatMap { it.questions }
        playQuestions = all.shuffled(Random(seed)).take(10)
        playTitle = mapOf("ar" to "التحدي اليومي", "fr" to "Défi du jour", "en" to "Daily Challenge")
        current = null
    }
    private fun startDaily() {
        mode = "daily"; rapidFinished = false
        index = 0; score = 0; correctCount = 0; wrongCount = 0
        fiftyUsed = false; extraUsed = false
        buildDailySession()
        playMusic(R.raw.music_general)
        showQuestion()
    }
    private fun buildRapidSession(seed: Long) {
        val all = categories.flatMap { it.questions }
        playQuestions = all.shuffled(Random(seed)).take(200)
        playTitle = mapOf("ar" to "التحدي السريع", "fr" to "Défi rapide", "en" to "Rapid Challenge")
        current = null
    }
    private fun startRapid() {
        mode = "rapid"; rapidFinished = false
        rapidSeed = System.currentTimeMillis()
        rapidRemainingMs = 60_000L
        index = 0; score = 0; correctCount = 0; wrongCount = 0
        fiftyUsed = true; extraUsed = true
        buildRapidSession(rapidSeed)
        playMusic(R.raw.music_technology)
        showQuestion()
    }
    private fun showDailyResult() {
        screen = "daily_result"; inQuiz = false
        content.removeAllViews(); refreshChrome()
        content.addView(label(s("التحدي اليومي", "Défi du jour", "Daily Challenge"), 28f, goldText, bold = true))
        content.addView(spacer(14))
        val c = card()
        c.addView(label(
            s("نتيجة اليوم: ", "Score du jour : ", "Today's score: ") +
            prefs.getInt("daily_score", 0), 22f, textColor, bold = true))
        c.addView(spacer(6))
        c.addView(label(
            s("إجابات صحيحة: ", "Correctes : ", "Correct: ") +
            prefs.getInt("daily_correct", 0) + "/10", 17f, mutedColor))
        c.addView(spacer(6))
        c.addView(label(
            s("السلسلة: ", "Série : ", "Streak: ") + prefs.getInt("daily_streak", 0) +
            s(" يوم", " jour(s)", " day(s)"), 17f, goldText, bold = true))
        c.addView(spacer(6))
        c.addView(label(
            s("عد غدًا لتحدٍّ جديد!", "Revenez demain pour un nouveau défi !", "Come back tomorrow for a new challenge!"),
            15f, mutedColor))
        content.addView(c)
        content.addView(spacer(18))
        val back = withIcon(goldButton(s("العودة إلى الرئيسية", "Retour à l'accueil", "Back to home")), R.drawable.ic_back, NAVY)
        back.setOnClickListener { showHome() }
        content.addView(back)
    }

    // ---------- achievements & mistakes screens ----------
    private fun showAchievements() {
        screen = "achievements"; inQuiz = false
        timer?.cancel(); cancelAdvance()
        checkAchievements()
        content.removeAllViews(); refreshChrome()
        content.addView(label(s("الإنجازات والشارات", "Succès et badges", "Achievements & Badges"), 27f, goldText, bold = true))
        content.addView(spacer(14))
        val unlocked = prefs.getStringSet("ach_unlocked", emptySet()) ?: emptySet()
        for (ach in achievements()) {
            val has = ach.id in unlocked
            val c = card()
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                clipChildren = false; clipToPadding = false
            }
            val badge = FrameLayout(this).apply {
                background = gradientBg(
                    if (has) intArrayOf(0xFFFFE29A.toInt(), GOLD, 0xFFE8A93D.toInt())
                    else intArrayOf(SURFACE2, SURFACE, NAVY), 28, GOLD, 1)
                applyShadow(this, 28)
            }
            val icon = ImageView(this).apply {
                setImageDrawable(getDrawable(R.drawable.ic_trophy)?.apply {
                    setTint(if (has) NAVY else MUTED)
                })
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val p = dp(12); setPadding(p, p, p, p)
                contentDescription = ach.title[lang] ?: ach.id
            }
            badge.addView(icon, FrameLayout.LayoutParams(-1, -1))
            row.addView(badge, LinearLayout.LayoutParams(dp(56), dp(56)))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(label((ach.title[lang] ?: ach.id) + if (has) "  ✓" else "",
                19f, if (has) goldText else mutedColor, bold = true,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            texts.addView(label(ach.desc[lang] ?: "", 14f, mutedColor,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply {
                setMargins(dp(12), 0, dp(12), 0)
            })
            c.addView(row)
            content.addView(c)
            content.addView(spacer(10))
        }
        val back = withIcon(goldButton(s("عودة", "Retour", "Back")), R.drawable.ic_back, NAVY)
        back.setOnClickListener { showHome() }
        content.addView(back)
    }

    private fun showMistakes() {
        screen = "mistakes"; inQuiz = false
        timer?.cancel(); cancelAdvance()
        content.removeAllViews(); refreshChrome()
        content.addView(label(s("مراجعة الأخطاء", "Révision des erreurs", "Review Mistakes"), 27f, goldText, bold = true))
        content.addView(spacer(8))
        content.addView(label(
            s("تختفي الأسئلة من هنا عندما تجيب عنها إجابة صحيحة في اللعب.",
              "Les questions disparaissent d'ici quand vous y répondez correctement en jouant.",
              "Questions disappear from here once you answer them correctly while playing."),
            14f, mutedColor))
        content.addView(spacer(14))
        val ids = prefs.getStringSet("mistakes", emptySet()) ?: emptySet()
        val byId = categories.flatMap { it.questions }.associateBy { it.qid }
        val items = ids.mapNotNull { byId[it] }
        if (items.isEmpty()) {
            content.addView(label(
                s("لا أخطاء مسجلة. أحسنت!", "Aucune erreur enregistrée. Bravo !", "No mistakes recorded. Well done!"),
                18f, textColor, bold = true))
            content.addView(spacer(14))
        }
        for (q in items) {
            val c = card()
            c.addView(label(q.text[lang] ?: "", 17f, textColor, bold = true,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            c.addView(spacer(6))
            c.addView(label(
                s("الإجابة الصحيحة: ", "Bonne réponse : ", "Correct answer: ") +
                (q.options[q.answer][lang] ?: ""), 16f, GREEN, bold = true,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            c.addView(spacer(4))
            c.addView(label(q.explanation[lang] ?: "", 14f, mutedColor,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            content.addView(c)
            content.addView(spacer(10))
        }
        val back = withIcon(goldButton(s("عودة", "Retour", "Back")), R.drawable.ic_back, NAVY)
        back.setOnClickListener { showHome() }
        content.addView(back)
    }

    // ---------- share result as image ----------
    private fun shareResultImage(title: String, stars: Int) {
        try {
            val w = 1080; val h = 1350
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
                intArrayOf(0xFF16294E.toInt(), NAVY, 0xFF081226.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.shader = RadialGradient(w.toFloat(), 0f, w * 0.9f,
                Color.argb(70, 246, 196, 83), Color.argb(0, 246, 196, 83), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            paint.shader = null
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 6f; paint.color = GOLD
            canvas.drawRoundRect(36f, 36f, w - 36f, h - 36f, 48f, 48f, paint)
            paint.style = Paint.Style.FILL
            val logo = BitmapFactory.decodeResource(resources, R.drawable.logo)
            if (logo != null) canvas.drawBitmap(logo, null,
                android.graphics.RectF(w / 2f - 170f, 90f, w / 2f + 170f, 430f), paint)
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.color = GOLD; paint.textSize = 92f
            canvas.drawText("Zeno Quiz", w / 2f, 545f, paint)
            paint.color = WHITE; paint.textSize = 58f
            canvas.drawText(title, w / 2f, 645f, paint)
            paint.color = GOLD; paint.textSize = 110f
            canvas.drawText(starsText(stars), w / 2f, 775f, paint)
            paint.color = WHITE; paint.textSize = 120f
            canvas.drawText(score.toString(), w / 2f, 930f, paint)
            paint.textSize = 46f; paint.color = MUTED
            canvas.drawText(
                s("إجابات صحيحة: ", "Correctes : ", "Correct: ") + correctCount +
                s("   إجابات خاطئة: ", "   Fausses : ", "   Wrong: ") + wrongCount,
                w / 2f, 1010f, paint)
            paint.textSize = 44f; paint.color = GOLD
            canvas.drawText(
                s("هل تستطيع تحدّيّ؟", "Tu peux me battre ?", "Can you beat me?"), w / 2f, 1120f, paint)
            paint.textSize = 36f; paint.color = MUTED
            paint.typeface = Typeface.DEFAULT
            canvas.drawText(credit(), w / 2f, 1265f, paint)
            val file = File(cacheDir, "zeno-result.png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val uri = Uri.parse("content://com.zeno.quiz.share/result.png")
            val msg = s(
                "حصلت على $score نقطة في Zeno Quiz — $title (${starsText(stars)})! هل تستطيع تحدّيّ؟",
                "J'ai obtenu $score points sur Zeno Quiz — $title (${starsText(stars)}) ! Tu peux me battre ?",
                "I scored $score points on Zeno Quiz — $title (${starsText(stars)})! Can you beat me?")
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, msg)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent,
                s("شارك النتيجة", "Partager le résultat", "Share result")))
        } catch (_: Exception) {
            Toast.makeText(this,
                s("تعذّرت مشاركة الصورة", "Partage de l'image impossible", "Could not share the image"),
                Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- result ----------
    private fun showResult() {
        if (screen == "result") return
        inQuiz = false
        timer?.cancel()
        cancelAdvance()
        val cat = current
        val stars = when (mode) {
            "daily" -> when { correctCount >= 9 -> 3; correctCount >= 7 -> 2; else -> 1 }
            "rapid" -> when { correctCount >= 15 -> 3; correctCount >= 10 -> 2; else -> 1 }
            else -> when { correctCount >= 80 -> 3; correctCount >= 55 -> 2; else -> 1 }
        }
        if (mode == "category" && cat != null) {
            val prevBest = prefs.getInt("best_${cat.id}", Int.MIN_VALUE)
            val prevStars = prefs.getInt("stars_${cat.id}", 0)
            val done = completedCategories().toMutableSet(); done.add(cat.id)
            prefs.edit()
                .putInt("best_${cat.id}", maxOf(prevBest, score))
                .putInt("stars_${cat.id}", maxOf(prevStars, stars))
                .putStringSet("completed_cats", done)
                .apply()
            clearProgress(cat.id)
            addXp(50)
        } else if (mode == "daily") {
            if (prefs.getString("daily_last_date", "") != todayKey()) {
                val streak = if (prefs.getString("daily_last_date", "") == dayKey(-1))
                    prefs.getInt("daily_streak", 0) + 1 else 1
                prefs.edit()
                    .putString("daily_last_date", todayKey())
                    .putInt("daily_streak", streak)
                    .putInt("daily_score", score)
                    .putInt("daily_correct", correctCount)
                    .apply()
                addXp(30)
            }
        } else if (mode == "rapid") {
            val prevBest = prefs.getInt("best_rapid", Int.MIN_VALUE)
            if (score > prevBest) prefs.edit().putInt("best_rapid", score).apply()
        }
        checkAchievements()

        screen = "result"
        content.removeAllViews()
        refreshChrome()
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(110)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        content.addView(logo)
        content.addView(spacer(10))
        content.addView(label(playTitle[lang] ?: "", 24f, goldText, bold = true))
        content.addView(label(starsText(stars), 44f, goldText))
        content.addView(spacer(12))
        val c = card()
        c.addView(label(s("النقاط: ", "Score : ", "Score: ") + score, 24f, textColor, bold = true))
        c.addView(spacer(8))
        c.addView(label(
            s("إجابات صحيحة: ", "Correctes : ", "Correct: ") + correctCount +
            s("    إجابات خاطئة: ", "    Fausses : ", "    Wrong: ") + wrongCount, 17f, mutedColor))
        content.addView(c)
        content.addView(spacer(18))

        val share = withIcon(goldButton(s("شارك النتيجة بصورة", "Partager en image", "Share result image")), R.drawable.ic_share, NAVY)
        share.setOnClickListener { shareResultImage(playTitle[lang] ?: "", stars) }
        content.addView(share)
        content.addView(spacer(10))
        if (mode != "daily") {
            val again = withIcon(ghostButton(s("العب مجددًا", "Rejouer", "Play again")), R.drawable.ic_restart, goldText)
            again.setOnClickListener {
                if (mode == "rapid") startRapid()
                else cat?.let { startCategory(it, resume = false) }
            }
            content.addView(again)
        }
        content.addView(spacer(10))
        val home = withIcon(ghostButton(
            if (mode == "category") s("العودة إلى الأصناف", "Retour aux catégories", "Back to categories")
            else s("العودة إلى الرئيسية", "Retour à l'accueil", "Back to home")), R.drawable.ic_back, goldText)
        home.setOnClickListener { showHome() }
        content.addView(home)

        // 3 stars: golden stars rain over the result screen briefly
        stopCelebration()
        if (stars == 3) {
            val celebration = StarsCelebrationView()
            celebrationView = celebration
            frameRoot.addView(celebration, FrameLayout.LayoutParams(-1, -1))
        }
    }

    // ---------- auto update ----------
    private fun checkForUpdate(silent: Boolean) {
        thread {
            try {
                val conn = URL(UPDATE_URL).openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "ZenoQuiz")
                conn.connectTimeout = 10_000; conn.readTimeout = 10_000
                if (conn.responseCode != 200) throw Exception("HTTP ${conn.responseCode}")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val obj = JSONObject(body)
                val tag = obj.getString("tag_name").removePrefix("v")
                var apkUrl: String? = null
                val assets: JSONArray = obj.getJSONArray("assets")
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.getString("name").endsWith(".apk")) {
                        apkUrl = a.getString("browser_download_url"); break
                    }
                }
                runOnUiThread {
                    if (screen != "home" && silent) return@runOnUiThread
                    if (apkUrl != null && isNewer(tag, versionName())) {
                        showUpdateDialog(tag, apkUrl)
                    } else if (!silent) {
                        Toast.makeText(this,
                            s("لديك أحدث نسخة", "Vous avez la dernière version", "You have the latest version"),
                            Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                if (!silent) runOnUiThread {
                    Toast.makeText(this,
                        s("تعذّر التحقق من التحديث، تحقق من اتصال الإنترنت",
                          "Impossible de vérifier la mise à jour, vérifiez la connexion",
                          "Could not check for updates, check your connection"),
                        Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }; val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun showUpdateDialog(tag: String, apkUrl: String) {
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle(s("تحديث جديد", "Nouvelle mise à jour", "New update"))
            .setMessage(s("الإصدار $tag متوفر. هل تريد تنزيله وتثبيته الآن؟",
                "La version $tag est disponible. La télécharger et l'installer maintenant ?",
                "Version $tag is available. Download and install it now?"))
            .setPositiveButton(s("نزّل وثبّت", "Télécharger", "Download")) { _, _ -> downloadUpdate(apkUrl, tag) }
            .setNegativeButton(s("لاحقًا", "Plus tard", "Later"), null)
            .show()
    }

    private fun downloadUpdate(apkUrl: String, tag: String) {
        try {
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val req = DownloadManager.Request(Uri.parse(apkUrl))
                .setTitle("Zeno Quiz $tag")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS,
                    "ZenoQuiz-v$tag.apk")
                .setMimeType("application/vnd.android.package-archive")
            downloadId = dm.enqueue(req)
            Toast.makeText(this,
                s("جارٍ تنزيل التحديث…", "Téléchargement de la mise à jour…", "Downloading update…"),
                Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this,
                s("تعذّر بدء التنزيل", "Impossible de démarrer le téléchargement",
                  "Could not start the download"), Toast.LENGTH_LONG).show()
        }
    }

    private fun installDownloaded(id: Long) {
        val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val uri = dm.getUriForDownloadedFile(id) ?: return
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this,
                s("اسمح بتثبيت التطبيقات من Zeno Quiz ثم حاول مجددًا",
                  "Autorisez l'installation depuis Zeno Quiz puis réessayez",
                  "Allow installing apps from Zeno Quiz, then try again"),
                Toast.LENGTH_LONG).show()
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")))
            } catch (_: Exception) {}
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try { startActivity(intent) } catch (_: Exception) {}
    }
}
