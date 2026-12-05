package com.halilpehlivan.gunlukmaclar

import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : AppCompatActivity() {

    private val client = OkHttpClient()
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var container: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var refreshButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        container = findViewById(R.id.matchesContainer)
        statusText = findViewById(R.id.statusText)
        progress = findViewById(R.id.progress)
        refreshButton = findViewById(R.id.refreshButton)

        refreshButton.setOnClickListener {
            loadMatches()
        }

        loadMatches()
    }

    private fun isTargetCompetition(match: JSONObject): Boolean {

    val name = match.optString("competition", "")
        .lowercase(Locale("tr", "TR"))

    val country = match.optString("country_slug", "")
        .lowercase(Locale.US)

    val home = match.optString("home", "")
        .lowercase(Locale.US)

    val away = match.optString("away", "")
        .lowercase(Locale.US)

    // Kadın takımlarını ele
    val womenPattern = Regex("""\b(women|woman|ladies)\b|\(w\)""")

    if (womenPattern.containsMatchIn(name) ||
        womenPattern.containsMatchIn(home) ||
        womenPattern.containsMatchIn(away)) {
        return false
    }

    // UEFA organizasyonları
    if (name.contains("champions league") ||
        name.contains("europa league") ||
        name.contains("conference league")) {
        return true
    }

    // İngiltere Premier Lig
    if (country == "england" && name == "premier league") {
        return true
    }

    // Türkiye ligleri
    if (country == "turkey" || country == "turkiye") {
        return name.contains("süper lig") ||
            name.contains("super lig") ||
            name.contains("1. lig") ||
            name.contains("2. lig") ||
            name.contains("3. lig")
    }

    return false
    }

        if (womenWords.any { allText.contains(it) }) {
            return false
        }

        // W ibaresini tek başına da kontrol et
        val hasW = Regex("""(^|[\s_-])w($|[\s_-])""")
            .containsMatchIn(allText)

        if (hasW) return false

        // Genç takım ve altyapı maçlarını ele
        val youthPattern = Regex(
            """\bu\s?(\d{2})\b|\byouth\b|\bjunior\b|\breserve\b|\bb team\b"""
        )

        if (youthPattern.containsMatchIn(allText)) {
            return false
        }

        // UEFA turnuvaları
        if (
            competition.contains("champions league") ||
            competition.contains("europa league") ||
            competition.contains("conference league")
        ) {
            return true
        }

        // İngiltere Premier Lig
        if (
            country == "england" &&
            competition == "premier league"
        ) {
            return true
        }

        // Türkiye ligleri
        val isTurkey =
            country == "turkey" ||
            country == "turkiye" ||
            countryName == "turkey" ||
            countryName == "türkiye"

        if (isTurkey) {
            return competition.contains("süper lig") ||
                competition.contains("super lig") ||
                competition.contains("1. lig") ||
                competition.contains("2. lig") ||
                competition.contains("3. lig")
        }

        return false
    }

    private fun loadMatches() {

        val date = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.US
        ).format(Date())

        statusText.text = "Maçlar getiriliyor..."
        progress.visibility = ProgressBar.VISIBLE
        refreshButton.isEnabled = false
        container.removeAllViews()

        scope.launch {
            try {

                val result = withContext(Dispatchers.IO) {

                    val url =
                        "https://sportscore.com/api/v1/fixtures/?sport=football&date=$date"

                    val request = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0")
                        .build()

                    client.newCall(request).execute().use { response ->

                        if (!response.isSuccessful) {
                            error("Sunucu hatası: HTTP ${response.code}")
                        }

                        response.body?.string()
                            ?: error("Sunucudan boş cevap geldi")
                    }
                }

                render(result, date)

            } catch (e: Exception) {

                statusText.text =
                    "Veri alınamadı: ${e.message}"

            } finally {

                progress.visibility = ProgressBar.GONE
                refreshButton.isEnabled = true
            }
        }
    }

    private fun render(json: String, date: String) {

        container.removeAllViews()

        val matches = JSONObject(json).optJSONArray("matches")

        if (matches == null) {
            statusText.text = "Maç listesi bulunamadı."
            return
        }

        var count = 0

        for (i in 0 until matches.length()) {

            val match = matches.optJSONObject(i) ?: continue

            if (!isTargetCompetition(match)) {
                continue
            }

            val competition =
                match.optString("competition", "Lig bilgisi yok")

            val home =
                match.optString("home", "Ev sahibi")

            val away =
                match.optString("away", "Deplasman")

            val timeText = match.optString("time", "")

            val time = try {
                val input = SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ssXXX",
                    Locale.US
                )

                input.timeZone = TimeZone.getTimeZone("UTC")

                val output = SimpleDateFormat(
                    "HH:mm",
                    Locale.getDefault()
                )

                output.timeZone = TimeZone.getDefault()

                output.format(input.parse(timeText) ?: Date())

            } catch (e: Exception) {
                "--:--"
            }

            val status =
                match.optString("status_text", "Bilinmiyor")

            val homeScore =
                match.optString("home_score", "")

            val awayScore =
                match.optString("away_score", "")

            val score = if (
                homeScore.isNotEmpty() &&
                awayScore.isNotEmpty()
            ) {
                "$homeScore - $awayScore"
            } else {
                "VS"
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(24, 20, 24, 20)
                setBackgroundColor(Color.rgb(30, 42, 62))
            }

            val leagueText = TextView(this).apply {
                text = competition.uppercase(Locale.getDefault())
                textSize = 13f
                setTextColor(Color.rgb(100, 200, 255))
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val timeView = TextView(this).apply {
                text = "$time  •  $status"
                textSize = 13f
                setTextColor(Color.LTGRAY)
                setPadding(0, 8, 0, 12)
            }

            val homeView = TextView(this).apply {
                text = home
                textSize = 17f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val scoreView = TextView(this).apply {
                text = score
                textSize = 22f
                setTextColor(Color.rgb(100, 230, 150))
                gravity = Gravity.CENTER
                setPadding(0, 8, 0, 8)
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            val awayView = TextView(this).apply {
                text = away
                textSize = 17f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setTypeface(null, android.graphics.Typeface.BOLD)
            }

            card.addView(leagueText)
            card.addView(timeView)
            card.addView(homeView)
            card.addView(scoreView)
            card.addView(awayView)

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            params.setMargins(0, 0, 0, 14)

            container.addView(card, params)

            count++
        }

        statusText.text =
            "Güncellendi • $date • $count maç bulundu"

        if (count == 0) {

            val empty = TextView(this).apply {
                text = "Hedef liglerde bugün maç bulunamadı."
                textSize = 16f
                setTextColor(Color.WHITE)
                setPadding(12, 24, 12, 24)
                gravity = Gravity.CENTER
            }

            container.addView(empty)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
