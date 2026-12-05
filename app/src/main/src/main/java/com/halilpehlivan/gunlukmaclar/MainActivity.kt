package com.halilpehlivan.gunlukmaclar

import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

        if (name.contains("women") ||
            name.contains("kadın") ||
            name.contains("kadin")) {
            return false
        }

        // UEFA organizasyonları
        if (name.contains("champions league") ||
            name.contains("europa league") ||
            name.contains("conference league")) {
            return true
        }

        // İngiltere Premier Lig
        if (country == "england" &&
            name == "premier league") {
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

    private fun loadMatches() {

        val date = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.US
        ).format(Date())

        statusText.text = "Maçlar getiriliyor..."
        progress.visibility = View.VISIBLE
        refreshButton.isEnabled = false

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
                            error("HTTP ${response.code}")
                        }

                        response.body?.string()
                            ?: error("Boş cevap")
                    }
                }

                render(result)

                statusText.text = "Veriler güncellendi • $date"

            } catch (e: Exception) {

                statusText.text =
                    "Veri alınamadı: ${e.message}"

            } finally {

                progress.visibility = View.GONE
                refreshButton.isEnabled = true
            }
        }
    }

    private fun render(json: String) {

        container.removeAllViews()

        val matches = JSONObject(json).optJSONArray("matches")

        if (matches == null) {
            statusText.text = "Maç listesi bulunamadı."
            return
        }

        var count = 0

        for (i in 0 until matches.length()) {

            val match = matches.getJSONObject(i)

            if (!isTargetCompetition(match)) {
                continue
            }

            val competition =
                match.optString("competition", "")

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

                val output = SimpleDateFormat(
                    "HH:mm",
                    Locale.getDefault()
                )

                output.format(input.parse(timeText) ?: Date())

            } catch (e: Exception) {
                "--:--"
            }

            val status =
                match.optString("status_text", "Bilinmiyor")

            val homeScore =
                if (match.isNull("home_score")) ""
                else match.optString("home_score")

            val awayScore =
                if (match.isNull("away_score")) ""
                else match.optString("away_score")

            val score =
                if (homeScore.isNotEmpty() &&
                    awayScore.isNotEmpty()) {
                    "$homeScore - $awayScore"
                } else {
                    "vs"
                }

            val card = TextView(this).apply {

                text =
                    "$competition\n\n" +
                    "$time • $status\n" +
                    "$home\n" +
                    "$score\n" +
                    "$away"

                textSize = 16f
                setTextColor(android.graphics.Color.WHITE)
                setPadding(20, 20, 20, 20)

                setBackgroundColor(
                    android.graphics.Color.rgb(30, 42, 62)
                )
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )

            params.setMargins(0, 0, 0, 12)

            container.addView(card, params)

            count++
        }

        if (count == 0) {

            val empty = TextView(this).apply {
                text = "Hedef liglerde bugün maç bulunamadı."
                textSize = 16f
                setTextColor(android.graphics.Color.WHITE)
                setPadding(12, 24, 12, 24)
            }

            container.addView(empty)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
