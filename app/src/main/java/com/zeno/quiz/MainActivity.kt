package com.zeno.quiz

import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Environment
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    // ---------- data ----------
    data class Q(val text: Map<String, String>, val options: List<Map<String, String>>,
                 val answer: Int, val explanation: Map<String, String>)
    data class Category(val id: String, val names: Map<String, String>, val musicRes: Int,
                        val questions: List<Q>)

    private lateinit var prefs: SharedPreferences
    private var lang = "ar"
    private var soundOn = true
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
    private var nextButton: Button? = null
    private var fiftyButton: Button? = null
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
        const val DEVELOPER = "mouhamed belhaj Hammouda"
        const val UPDATE_URL = "https://api.github.com/repos/mokni3009-prog/ZenoQuiz/releases/latest"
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
        loadQuestions()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(NAVY)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(18); setPadding(p, p, p, p)
        }
        scroll.addView(content, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        creditView = TextView(this).apply {
            text = credit(); setTextColor(MUTED); textSize = 13f
            gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        root.addView(creditView, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(downloadReceiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        }
        showHome()
        checkForUpdate(silent = true)
    }

    override fun onPause() {
        super.onPause()
        timer?.cancel()
        music?.pause()
    }

    override fun onResume() {
        super.onResume()
        if (inQuiz && !answered && current != null) startTimer(remainingMs)
        if (soundOn && music != null) try { music?.start() } catch (_: Exception) {}
    }

    override fun onDestroy() {
        timer?.cancel()
        music?.release(); tone?.release()
        try { unregisterReceiver(downloadReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    // ---------- questions ----------
    private fun loadQuestions() {
        categories.clear()
        val defs = listOf(
            Triple("general", mapOf("ar" to "ثقافة عامة", "fr" to "Culture générale", "en" to "General Knowledge"), R.raw.music_general),
            Triple("football", mapOf("ar" to "كورة", "fr" to "Football", "en" to "Football"), R.raw.music_football),
            Triple("history", mapOf("ar" to "تاريخ وجغرافيا", "fr" to "Histoire et géographie", "en" to "History & Geography"), R.raw.music_history),
            Triple("science", mapOf("ar" to "علوم", "fr" to "Sciences", "en" to "Science"), R.raw.music_science),
            Triple("tunisia", mapOf("ar" to "تونس والعالم العربي", "fr" to "Tunisie et monde arabe", "en" to "Tunisia & Arab World"), R.raw.music_tunisia)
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
                    o.getInt("answer"), loc(o.getJSONObject("explanation"))))
            }
            categories.add(Category(id, names, music, qs))
        }
    }

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply {
            setColor(SURFACE); cornerRadius = dp(18).toFloat()
            setStroke(dp(1), 0xFF33497A.toInt())
        }
        val p = dp(16); setPadding(p, p, p, p)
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
        background = GradientDrawable().apply { setColor(GOLD); cornerRadius = dp(14).toFloat() }
        setPadding(dp(16), dp(12), dp(16), dp(12))
        isAllCaps = false
    }
    private fun ghostButton(text: String): Button = Button(this).apply {
        this.text = text; textSize = 15f; setTextColor(GOLD)
        background = GradientDrawable().apply {
            setColor(SURFACE2); cornerRadius = dp(14).toFloat(); setStroke(dp(1), GOLD)
        }
        setPadding(dp(12), dp(10), dp(12), dp(10))
        isAllCaps = false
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

    // ---------- home ----------
    private fun showHome() {
        inQuiz = false
        timer?.cancel()
        current = null
        content.removeAllViews()
        creditView.text = credit()
        content.layoutDirection = if (lang == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        content.addView(logo)
        content.addView(spacer(10))
        content.addView(label("Zeno Quiz", 34f, GOLD, bold = true))
        content.addView(label(
            s("100 سؤال • 5 أصناف • تحدّى روحك", "100 questions • 5 catégories • À vous de jouer",
              "100 questions • 5 categories • Challenge yourself"), 15f, MUTED))
        content.addView(spacer(16))

        // language + sound row
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        for ((code, name) in listOf("ar" to "العربية", "fr" to "Français", "en" to "English")) {
            val b = if (lang == code) goldButton(name) else ghostButton(name)
            b.textSize = 14f
            b.setOnClickListener {
                lang = code; prefs.edit().putString("lang", code).apply(); showHome()
            }
            row.addView(b, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        content.addView(row)
        content.addView(spacer(10))
        val soundBtn = ghostButton(
            if (soundOn) s("🔊 الصوت: محلول", "🔊 Son : activé", "🔊 Sound: on")
            else s("🔇 الصوت: مسكّر", "🔇 Son : coupé", "🔇 Sound: off"))
        soundBtn.setOnClickListener {
            soundOn = !soundOn
            prefs.edit().putBoolean("sound", soundOn).apply()
            if (soundOn) playMusic(R.raw.music_general) else stopMusic()
            showHome()
        }
        content.addView(soundBtn)
        content.addView(spacer(18))

        for (cat in categories) {
            val best = prefs.getInt("best_${cat.id}", Int.MIN_VALUE)
            val stars = prefs.getInt("stars_${cat.id}", 0)
            val progress = prefs.getInt("progress_${cat.id}", 0)
            val c = card()
            c.addView(label(cat.names[lang] ?: cat.id, 21f, WHITE, bold = true,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            val info = StringBuilder()
            info.append(s("20 سؤال", "20 questions", "20 questions"))
            if (best != Int.MIN_VALUE) {
                info.append("  •  ").append(s("أحسن نتيجة: ", "Meilleur score : ", "Best score: ")).append(best)
                info.append("  ").append(starsText(stars))
            }
            if (progress in 1 until 20) {
                info.append("\n").append(s("تقدم محفوظ: السؤال ", "Progression sauvée : question ",
                    "Saved progress: question ")).append(progress + 1).append("/20")
            }
            c.addView(label(info.toString(), 14f, MUTED,
                gravity = if (lang == "ar") Gravity.RIGHT else Gravity.LEFT))
            c.addView(spacer(10))
            val play = goldButton(
                if (progress in 1 until 20) s("▶ كمّل", "▶ Continuer", "▶ Continue")
                else s("▶ العب", "▶ Jouer", "▶ Play"))
            play.setOnClickListener { startCategory(cat, resume = progress in 1 until 20) }
            c.addView(play)
            if (progress in 1 until 20) {
                c.addView(spacer(8))
                val restart = ghostButton(s("↺ ابدا من الأول", "↺ Recommencer", "↺ Start over"))
                restart.setOnClickListener { startCategory(cat, resume = false) }
                c.addView(restart)
            }
            content.addView(c)
            content.addView(spacer(12))
        }

        val updateBtn = ghostButton(s("⟳ تحقق من التحديثات", "⟳ Vérifier les mises à jour", "⟳ Check for updates"))
        updateBtn.setOnClickListener { checkForUpdate(silent = false) }
        content.addView(updateBtn)
        content.addView(spacer(8))
        content.addView(label(
            s("النسخة ", "Version ", "Version ") + versionName(), 13f, MUTED))
        playMusic(R.raw.music_general)
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0.0"
    } catch (_: Exception) { "1.0.0" }

    // ---------- quiz ----------
    private fun startCategory(cat: Category, resume: Boolean) {
        current = cat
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
    private fun clearProgress(id: String) {
        prefs.edit().remove("progress_$id").remove("pscore_$id").remove("pcorrect_$id")
            .remove("pwrong_$id").remove("pfifty_$id").remove("pextra_$id").apply()
    }

    private fun showQuestion() {
        val cat = current ?: return
        if (index >= cat.questions.size) { showResult(); return }
        inQuiz = true
        answered = false
        remainingMs = 30_000L
        val q = cat.questions[index]
        shuffled = (0..3).shuffled()
        content.removeAllViews()
        creditView.text = credit()
        content.layoutDirection = if (lang == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR

        // header: category, question number, score, sound
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(label(cat.names[lang] ?: cat.id, 16f, GOLD, bold = true),
            LinearLayout.LayoutParams(0, -2, 1f))
        val soundBtn = ghostButton(if (soundOn) "🔊" else "🔇")
        soundBtn.textSize = 16f
        soundBtn.setOnClickListener {
            soundOn = !soundOn
            prefs.edit().putBoolean("sound", soundOn).apply()
            if (soundOn) playMusic(cat.musicRes) else stopMusic()
            soundBtn.text = if (soundOn) "🔊" else "🔇"
        }
        header.addView(soundBtn)
        content.addView(header)
        content.addView(spacer(8))

        val meta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        meta.addView(label(
            s("السؤال ", "Question ", "Question ") + (index + 1) + "/20", 15f, MUTED),
            LinearLayout.LayoutParams(0, -2, 1f))
        scoreView = label(s("النقاط: ", "Score : ", "Score: ") + score, 16f, GOLD, bold = true)
        meta.addView(scoreView)
        content.addView(meta)
        content.addView(spacer(8))

        timerView = label("30", 26f, WHITE, bold = true)
        content.addView(timerView)
        timerBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 30_000; progress = 30_000
            progressDrawable?.setTint(GOLD)
        }
        content.addView(timerBar, LinearLayout.LayoutParams(-1, dp(10)))
        content.addView(spacer(16))

        val qCard = card()
        qCard.addView(label(q.text[lang] ?: "", 21f, WHITE, bold = true))
        content.addView(qCard)
        content.addView(spacer(16))

        optionButtons.clear()
        for (pos in 0..3) {
            val optIndex = shuffled[pos]
            val b = Button(this).apply {
                text = q.options[optIndex][lang] ?: ""
                textSize = 17f; setTextColor(WHITE); isAllCaps = false
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(SURFACE2); cornerRadius = dp(14).toFloat(); setStroke(dp(1), 0xFF33497A.toInt())
                }
                setPadding(dp(14), dp(14), dp(14), dp(14))
                setOnClickListener { answer(pos) }
            }
            optionButtons.add(b)
            content.addView(b, LinearLayout.LayoutParams(-1, -2))
            content.addView(spacer(10))
        }

        // lifelines
        val life = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fiftyButton = ghostButton(s("✂ حذف إجابتين", "✂ 50/50", "✂ 50/50"))
        fiftyButton!!.isEnabled = !fiftyUsed
        fiftyButton!!.alpha = if (fiftyUsed) 0.4f else 1f
        fiftyButton!!.setOnClickListener { useFifty() }
        life.addView(fiftyButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(0, 0, dp(6), 0) })
        extraButton = ghostButton(s("⏱ +15 ثانية", "⏱ +15 s", "⏱ +15s"))
        extraButton!!.isEnabled = !extraUsed
        extraButton!!.alpha = if (extraUsed) 0.4f else 1f
        extraButton!!.setOnClickListener { useExtra() }
        life.addView(extraButton, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(6), 0, 0, 0) })
        content.addView(life)
        content.addView(spacer(14))

        explanationView = label("", 15f, MUTED).apply { visibility = View.GONE }
        content.addView(explanationView)
        content.addView(spacer(10))
        nextButton = goldButton(
            if (index == 19) s("شوف النتيجة", "Voir le résultat", "See result")
            else s("السؤال اللي بعدو ←", "Question suivante →", "Next question →"))
        nextButton!!.visibility = View.GONE
        nextButton!!.setOnClickListener {
            index++
            saveProgress()
            showQuestion()
        }
        content.addView(nextButton)
        content.addView(spacer(10))
        val quit = ghostButton(s("ارجع للأصناف", "Retour aux catégories", "Back to categories"))
        quit.setOnClickListener { saveProgress(); showHome() }
        content.addView(quit)

        startTimer(remainingMs)
    }

    private fun startTimer(ms: Long) {
        timer?.cancel()
        remainingMs = ms
        timer = object : CountDownTimer(ms, 100) {
            override fun onTick(millisUntilFinished: Long) {
                remainingMs = millisUntilFinished
                val sec = (millisUntilFinished + 999) / 1000
                timerView?.text = sec.toString()
                timerView?.setTextColor(if (sec <= 5) RED else WHITE)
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
        val cat = current ?: return
        val q = cat.questions[index]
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
        timer?.cancel()
        val cat = current ?: return
        val q = cat.questions[index]
        val correctPos = shuffled.indexOf(q.answer)
        val isCorrect = pos == correctPos
        if (isCorrect) { score += 1; correctCount++ } else { score -= 1; wrongCount++ }
        scoreView?.text = s("النقاط: ", "Score : ", "Score: ") + score
        playTone(if (isCorrect) R.raw.tone_correct else R.raw.tone_wrong)

        for (i in 0..3) {
            val b = optionButtons[i]
            b.isEnabled = false
            val color = when {
                i == correctPos -> GREEN
                i == pos -> RED
                else -> SURFACE2
            }
            b.background = GradientDrawable().apply {
                setColor(color); cornerRadius = dp(14).toFloat()
                if (i == correctPos || i == pos) setStroke(dp(2), WHITE)
            }
            if (i != correctPos && i != pos) b.alpha = 0.55f
        }
        val head = when {
            pos == -1 -> s("⏰ وفى الوقت! ", "⏰ Temps écoulé ! ", "⏰ Time's up! ")
            isCorrect -> s("✅ صحيح! ", "✅ Correct ! ", "✅ Correct! ")
            else -> s("❌ غالط. ", "❌ Faux. ", "❌ Wrong. ")
        }
        explanationView?.text = head + (q.explanation[lang] ?: "")
        explanationView?.visibility = View.VISIBLE
        nextButton?.visibility = View.VISIBLE
        fiftyButton?.isEnabled = false
        extraButton?.isEnabled = false
        // progress points at next question once answered
        prefs.edit().putInt("progress_${cat.id}", index + 1)
            .putInt("pscore_${cat.id}", score)
            .putInt("pcorrect_${cat.id}", correctCount)
            .putInt("pwrong_${cat.id}", wrongCount)
            .putBoolean("pfifty_${cat.id}", fiftyUsed)
            .putBoolean("pextra_${cat.id}", extraUsed)
            .apply()
    }

    // ---------- result ----------
    private fun showResult() {
        val cat = current ?: return
        inQuiz = false
        timer?.cancel()
        val stars = when {
            correctCount >= 16 -> 3
            correctCount >= 11 -> 2
            else -> 1
        }
        val prevBest = prefs.getInt("best_${cat.id}", Int.MIN_VALUE)
        val prevStars = prefs.getInt("stars_${cat.id}", 0)
        prefs.edit()
            .putInt("best_${cat.id}", maxOf(prevBest, score))
            .putInt("stars_${cat.id}", maxOf(prevStars, stars))
            .apply()
        clearProgress(cat.id)

        content.removeAllViews()
        creditView.text = credit()
        content.layoutDirection = if (lang == "ar") View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.logo)
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(110)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        content.addView(logo)
        content.addView(spacer(10))
        content.addView(label(cat.names[lang] ?: cat.id, 24f, GOLD, bold = true))
        content.addView(label(starsText(stars), 44f, GOLD))
        content.addView(spacer(12))
        val c = card()
        c.addView(label(s("النقاط: ", "Score : ", "Score: ") + score, 24f, WHITE, bold = true))
        c.addView(spacer(8))
        c.addView(label(
            s("✅ صحيح: ", "✅ Correctes : ", "✅ Correct: ") + correctCount +
            s("    ❌ غالط: ", "    ❌ Fausses : ", "    ❌ Wrong: ") + wrongCount, 17f, MUTED))
        content.addView(c)
        content.addView(spacer(18))

        val share = goldButton(s("↗ شارك النتيجة", "↗ Partager le résultat", "↗ Share result"))
        share.setOnClickListener {
            val msg = s(
                "جبت $score نقطة في Zeno Quiz — صنف ${cat.names[lang]} (${starsText(stars)})! تنجم تتحداني؟",
                "J'ai obtenu $score points sur Zeno Quiz — ${cat.names[lang]} (${starsText(stars)}) ! Tu peux me battre ?",
                "I scored $score points on Zeno Quiz — ${cat.names[lang]} (${starsText(stars)})! Can you beat me?")
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, msg)
            }
            startActivity(Intent.createChooser(intent,
                s("شارك النتيجة", "Partager le résultat", "Share result")))
        }
        content.addView(share)
        content.addView(spacer(10))
        val again = ghostButton(s("↺ عاود العب", "↺ Rejouer", "↺ Play again"))
        again.setOnClickListener { startCategory(cat, resume = false) }
        content.addView(again)
        content.addView(spacer(10))
        val home = ghostButton(s("ارجع للأصناف", "Retour aux catégories", "Back to categories"))
        home.setOnClickListener { showHome() }
        content.addView(home)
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
                    if (apkUrl != null && isNewer(tag, versionName())) {
                        showUpdateDialog(tag, apkUrl)
                    } else if (!silent) {
                        Toast.makeText(this,
                            s("عندك آخر نسخة", "Vous avez la dernière version", "You have the latest version"),
                            Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (_: Exception) {
                if (!silent) runOnUiThread {
                    Toast.makeText(this,
                        s("ما نجمناش نتحققوا من التحديث، شوف الأنترنات",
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
            .setMessage(s("النسخة $tag متوفرة. تحب تنزلها وتثبتها توة؟",
                "La version $tag est disponible. La télécharger et l'installer maintenant ?",
                "Version $tag is available. Download and install it now?"))
            .setPositiveButton(s("نزّل وثبّت", "Télécharger", "Download")) { _, _ -> downloadUpdate(apkUrl, tag) }
            .setNegativeButton(s("بعد", "Plus tard", "Later"), null)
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
                s("قاعد ينزل التحديث…", "Téléchargement de la mise à jour…", "Downloading update…"),
                Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this,
                s("ما نجمناش نبداو التنزيل", "Impossible de démarrer le téléchargement",
                  "Could not start the download"), Toast.LENGTH_LONG).show()
        }
    }

    private fun installDownloaded(id: Long) {
        val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
        val uri = dm.getUriForDownloadedFile(id) ?: return
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            Toast.makeText(this,
                s("اسمح بتثبيت التطبيقات من Zeno Quiz وبعدها عاود",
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
