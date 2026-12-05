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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var container: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var refreshButton: Button

    private val allowed = listOf(
        "champions league",
        "europa league",
        "conference league",
        "premier league",
        "süper lig",
        "super lig",
        "1. lig",
        "2. lig",
        "3. lig"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        container = findViewById(R.id.matchesContainer)
        statusText = findViewById(R.id.statusText)
        progress = findViewById(R.id.progress)
        refreshButton = findViewById(R.id.refreshButton)

        refreshButton.setOnClickListener { loadMatches() }

        loadMatches()
    }

    private fun loadMatches() {
        val date = SimpleDateFormat(
            "yyyy-MM-dd", Locale.US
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
                        .header("User-Agent", "Kazanacagiz-Android")
                        .build()

                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("HTTP ${response.code}")
                        }
                        response.body?.string() ?: error("Boş cevap")
                    }
                }

                render(result)
                statusText.text = "Veriler güncellendi • $date"

            } catch (e: Exception) {
                statusText.text = "Veri alınamadı: ${e.message}"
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

            val competition =
                match.optString("competition", "")

            val normalized =
                competition.lowercase(Locale("tr", "TR"))

            if (allowed.none { normalized.contains(it) }) {
                continue
            }

            val home = match.optString("home", "Ev sahibi")
            val away = match.optString("away", "Deplasman")

            val status = match.optString("status_text", "Bilinmiyor")

            val timeText = match.optString("time", "")
            val time = try {
                val input = SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US
                )
                val output = SimpleDateFormat(
                    "HH:mm", Locale.getDefault()
                )
                output.format(input.parse(timeText) ?: Date())
            } catch (e: Exception) {
                "--:--"
            }

            val homeScore = if (match.isNull("home_score")) {
                ""
            } else {
                match.optString("home_score", "")
            }

            val awayScore = if (match.isNull("away_score")) {
                ""
            } else {
                match.optString("away_score", "")
            }

            val score = if (homeScore.isNotEmpty() &&
                awayScore.isNotEmpty()) {
                "$homeScore - $awayScore"
            } else {
                "vs"
            }

            val card = TextView(this).apply {
                text = "$competition\n\n$time • $status\n$home\n$score\n$away"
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
            params.setMargins(0, 0, 0, 14)

            container.addView(card, params)
            count++
        }

        if (count == 0) {
            val empty = TextView(this).apply {
                text = "Seçilen liglerde bugün maç bulunamadı."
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
