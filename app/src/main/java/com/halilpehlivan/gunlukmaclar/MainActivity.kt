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
import java.util.TimeZone

class MainActivity : AppCompatActivity() {

    // API-Football panelinden aldığın anahtarı buraya yaz.
    private val API_KEY = "2588eae4a257b30664ccafab065ce010"

    private val client = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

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

    private fun isTargetCompetition(
        league: JSONObject,
        home: String,
        away: String
    ): Boolean {

        val name = league.optString("name", "")
            .lowercase(Locale.ROOT)

        val country = league.optString("country", "")
            .lowercase(Locale.ROOT)

        val teams = "$home $away".lowercase(Locale.ROOT)

        // Kadın ve genç takımları dışarıda tut.
        val excluded = listOf(
            "women", "woman", "ladies",
            "u17", "u18", "u19", "u20", "u21",
            "youth", "junior"
        )

        if (excluded.any {
                name.contains(it) || teams.contains(it)
            }) return false

        // UEFA kupaları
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
        if (country == "turkey") {
            return name.contains("süper lig") ||
                name.contains("super lig") ||
                name.contains("1. lig") ||
                name.contains("2. lig") ||
                name.contains("3. lig")
        }

        return false
    }

    private fun loadMatches() {

        if (API_KEY == "BURAYA_API_ANAHTARINI_YAPISTIR") {
            statusText.text = "Önce API anahtarını MainActivity.kt içine ekle."
            return
        }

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
                        "https://v3.football.api-sports.io/fixtures?date=$date"

                    val request = Request.Builder()
                        .url(url)
                        .addHeader("x-apisports-key", API_KEY)
                        .build()

                    client.newCall(request).execute().use { response ->

                        val body = response.body?.string()
                            ?: error("Sunucudan boş cevap geldi.")

                        if (!response.isSuccessful) {
                            error("HTTP ${response.code}: $body")
                        }

                        body
                    }
                }

                render(result, date)

            } catch (e: Exception) {
                statusText.text =
                    "Veri alınamadı: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                refreshButton.isEnabled = true
            }
        }
    }

    private fun render(json: String, date: String) {

        container.removeAllViews()

        val root = JSONObject(json)

        val errors = root.optJSONObject("errors")
        if (errors != null && errors.length() > 0) {
            statusText.text = "API hatası: $errors"
            return
        }

        val matches = root.optJSONArray("response")

        if (matches == null) {
            statusText.text = "Maç listesi alınamadı."
            return
        }

        var count = 0

        for (i in 0 until matches.length()) {

            val item = matches.optJSONObject(i) ?: continue

            val league = item.optJSONObject("league")
                ?: continue

            val teams = item.optJSONObject("teams")
                ?: continue

            val home = teams.optJSONObject("home")
                ?.optString("name", "") ?: ""

            val away = teams.optJSONObject("away")
                ?.optString("name", "") ?: ""

            if (!isTargetCompetition(league, home, away)) {
                continue
            }

            val fixture = item.optJSONObject("fixture")
                ?: continue

            val dateText = fixture.optString("date", "")
            val status = fixture.optJSONObject("status")
                ?.optString("long", "Bilinmiyor")
                ?: "Bilinmiyor"

            val time = try {
                val input = SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ssXXX",
                    Locale.US
                )

                val output = SimpleDateFormat(
                    "HH:mm",
                    Locale.getDefault()
                )

                output.timeZone = TimeZone.getDefault()
                output.format(input.parse(dateText) ?: Date())

            } catch (e: Exception) {
                "--:--"
            }

            val goals = item.optJSONObject("goals")
            val homeScore = goals?.opt("home")
            val awayScore = goals?.opt("away")

            val score = if (
                homeScore != null && homeScore != JSONObject.NULL &&
                awayScore != null && awayScore != JSONObject.NULL
            ) {
                "$homeScore - $awayScore"
            } else {
                "vs"
            }

            val leagueName = league.optString("name", "")
            val country = league.optString("country", "")

            val card = TextView(this).apply {
                text =
                    "$country • $leagueName\n\n" +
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

        statusText.text =
            "$date • $count hedef lig maçı bulundu."

        if (count == 0) {
            val empty = TextView(this).apply {
                text = "Seçtiğimiz liglerde bugün maç bulunamadı."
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
