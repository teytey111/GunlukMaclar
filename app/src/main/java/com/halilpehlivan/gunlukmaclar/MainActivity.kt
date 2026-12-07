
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

    // Yeni API anahtarını buraya kendin yapıştır.
    private val API_KEY = "f8eb96256075b3f64ec0bdc4a46d755b"

    private val client = OkHttpClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var container: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var refreshButton: Button
    private lateinit var standingsButton: Button

    private data class LeagueOption(
        val id: Int,
        val season: Int,
        val title: String
    )

    private val availableLeagues =
        linkedMapOf<Int, LeagueOption>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        container = findViewById(R.id.matchesContainer)
        statusText = findViewById(R.id.statusText)
        progress = findViewById(R.id.progress)
        refreshButton = findViewById(R.id.refreshButton)
        standingsButton = findViewById(R.id.standingsButton)

        refreshButton.setOnClickListener {
            loadMatches()
        }

        standingsButton.setOnClickListener {
            showLeaguePicker()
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

        val excluded = listOf(
            "women", "woman", "ladies",
            "u17", "u18", "u19", "u20", "u21",
            "youth", "junior"
        )

        if (excluded.any {
                name.contains(it) || teams.contains(it)
            }) return false

        if (name.contains("champions league") ||
            name.contains("europa league") ||
            name.contains("conference league")) {
            return true
        }

        if (country == "england" &&
            name == "premier league") {
            return true
        }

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

        if (API_KEY == "YENI_API_ANAHTARINI_BURAYA_YAPISTIR" ||
            API_KEY.isBlank()) {
            statusText.text =
                "Önce yeni API anahtarını ekle."
            return
        }

        val date = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.US
        ).format(Date())

        statusText.text = "Maçlar getiriliyor..."
        progress.visibility = View.VISIBLE
        refreshButton.isEnabled = false
        standingsButton.isEnabled = false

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
                standingsButton.isEnabled = true
            }
        }
    }

    private fun render(json: String, date: String) {

        container.removeAllViews()
        availableLeagues.clear()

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

            val leagueId = league.optInt("id", 0)
            val season = league.optInt("season", 0)

            if (leagueId > 0 && season > 0) {
                availableLeagues[leagueId] = LeagueOption(
                    leagueId,
                    season,
                    "${league.optString("country")} • " +
                        league.optString("name")
                )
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
                homeScore != null &&
                homeScore != JSONObject.NULL &&
                awayScore != null &&
                awayScore != JSONObject.NULL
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

    private fun showLeaguePicker() {

        val leagues = availableLeagues.values.toList()

        if (leagues.isEmpty()) {
            statusText.text =
                "Önce maç listesini yenile. Bugün hedef liglerde maç yoksa lig seçimi oluşmayabilir."
            return
        }

        val names = leagues.map { it.title }.toTypedArray()

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Puan durumunu görmek istediğin lig")
            .setItems(names) { _, which ->
                loadStandings(leagues[which])
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun loadStandings(league: LeagueOption) {

        statusText.text =
            "${league.title} puan durumu getiriliyor..."

        progress.visibility = View.VISIBLE
        standingsButton.isEnabled = false
        refreshButton.isEnabled = false

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {

                    val url =
                        "https://v3.football.api-sports.io/standings" +
                        "?league=${league.id}&season=${league.season}"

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

                renderStandings(result, league)

            } catch (e: Exception) {
                statusText.text =
                    "Puan durumu alınamadı: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                standingsButton.isEnabled = true
                refreshButton.isEnabled = true
            }
        }
    }

    private fun renderStandings(
        json: String,
        selectedLeague: LeagueOption
    ) {

        container.removeAllViews()

        val root = JSONObject(json)

        val errors = root.optJSONObject("errors")
        if (errors != null && errors.length() > 0) {
            statusText.text = "API hatası: $errors"
            return
        }

        val response = root.optJSONArray("response")

        if (response == null || response.length() == 0) {
            statusText.text =
                "Bu lig için puan durumu verisi bulunamadı."
            return
        }

        val leagueData = response.optJSONObject(0)
            ?.optJSONObject("league")

        val groups = leagueData?.optJSONArray("standings")

        if (groups == null || groups.length() == 0) {
            statusText.text =
                "Bu organizasyonda puan tablosu bulunmuyor."
            return
        }

        val heading = TextView(this).apply {
            text = selectedLeague.title
            textSize = 20f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(12, 16, 12, 16)
        }

        container.addView(heading)

        for (g in 0 until groups.length()) {

            val table = groups.optJSONArray(g) ?: continue

            for (i in 0 until table.length()) {

                val item = table.optJSONObject(i) ?: continue

                val rank = item.optInt("rank")

                val team = item.optJSONObject("team")
                    ?.optString("name", "Bilinmeyen takım")
                    ?: "Bilinmeyen takım"

                val points = item.optInt("points")

                val all = item.optJSONObject("all")

                val played = all?.optInt("played", 0) ?: 0
                val wins = all?.optInt("win", 0) ?: 0
                val draws = all?.optInt("draw", 0) ?: 0
                val loses = all?.optInt("lose", 0) ?: 0

                val goals = all?.optJSONObject("goals")

                val goalsFor = goals?.optInt("for", 0) ?: 0
                val goalsAgainst =
                    goals?.optInt("against", 0) ?: 0

                val goalDiff = item.optInt("goalsDiff")

                val row = TextView(this).apply {
                    text =
                        "$rank. $team\n" +
                        "Puan: $points | O: $played | G: $wins | " +
                        "B: $draws | M: $loses\n" +
                        "A: $goalsFor | Y: $goalsAgainst | AV: $goalDiff"

                    textSize = 14f
                    setTextColor(android.graphics.Color.WHITE)
                    setPadding(16, 14, 16, 14)
                    setBackgroundColor(
                        android.graphics.Color.rgb(30, 42, 62)
                    )
                }

                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )

                params.setMargins(0, 0, 0, 8)
                container.addView(row, params)
            }
        }

        statusText.text =
            "${selectedLeague.title} • Puan durumu"
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
