
package com.halilpehlivan.gunlukmaclar

import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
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
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.pow

class MainActivity : AppCompatActivity() {

    // Yeni API anahtarını yalnızca kendi dosyana yaz.
    private val API_KEY = "5f9c5dd2626df66c298bb3300de0e287"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var container: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var refreshButton: Button
    private lateinit var standingsButton: Button

    private fun comparisonLine(
        comparison: JSONObject?,
        key: String,
        title: String
    ): String {
        val item = comparison?.optJSONObject(key)
            ?: return "$title: Veri yok"

        val home = item.optString("home", "—")
        val away = item.optString("away", "—")

        return "$title: Ev sahibi $home • Deplasman $away"
    }

    private data class PredictionData(
        val home: Double?,
        val draw: Double?,
        val away: Double?,
        val advice: String,
        val comparison: String,
        val homeLast5: String,
        val awayLast5: String
    )

    private data class OddsData(
        val bookmaker: String,
        val home: Double?,
        val draw: Double?,
        val away: Double?
    )

    private data class MatchData(
        val item: JSONObject,
        val prediction: PredictionData?,
        val odds: OddsData?,
        val ownPrediction: String
    )

    private data class TeamForm(
        val played: Int,
        val goalsFor: Double,
        val goalsAgainst: Double,
        val form: String
    )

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
            openTffStandings()
        }

        loadMatches()
    }

    private fun isTargetCompetition(
        league: JSONObject,
        home: String,
        away: String
    ): Boolean {

        val name = league.optString("name", "").lowercase(Locale.ROOT)
        val country = league.optString("country", "").lowercase(Locale.ROOT)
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

        if (country == "england" && name == "premier league") {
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

    private fun apiRequest(url: String): JSONObject? {
        return try {
            val request = Request.Builder()
                .url(url)
                .addHeader("x-apisports-key", API_KEY)
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: return null

                if (!response.isSuccessful) return null

                val json = JSONObject(body)
                val errors = json.optJSONObject("errors")

                if (errors != null && errors.length() > 0) {
                    return null
                }

                json
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun loadMatches() {

        if (API_KEY.isBlank() ||
            API_KEY == "YENI_API_ANAHTARINI_BURAYA_YAZ") {
            statusText.text = "API anahtarını ekle."
            return
        }

        val date = SimpleDateFormat(
            "yyyy-MM-dd",
            Locale.US
        ).apply {
            timeZone = TimeZone.getTimeZone("Europe/Istanbul")
        }.format(Date())

        statusText.text = "Maçlar ve analizler getiriliyor..."
        progress.visibility = View.VISIBLE
        refreshButton.isEnabled = false
        standingsButton.isEnabled = false

        scope.launch {
            try {
                val data = withContext(Dispatchers.IO) {

                    val url =
                        "https://v3.football.api-sports.io/fixtures" +
                        "?date=$date&timezone=Europe/Istanbul"

                    val fixtureJson = apiRequest(url)
                        ?: error("Maç verisi alınamadı. API bağlantısını kontrol et.")

                    enrichMatches(fixtureJson)
                }

                render(data, date)

            } catch (e: Exception) {
                statusText.text = "Hata: ${e.message}"
            } finally {
                progress.visibility = View.GONE
                refreshButton.isEnabled = true
                standingsButton.isEnabled = true
            }
        }
    }

    private fun enrichMatches(root: JSONObject): List<MatchData> {

        val errors = root.optJSONObject("errors")
        if (errors != null && errors.length() > 0) {
            error("API hatası: $errors")
        }

        val matches = root.optJSONArray("response")
            ?: return emptyList()

        val result = mutableListOf<MatchData>()
        var analyzedCount = 0

        for (i in 0 until matches.length()) {

            val item = matches.optJSONObject(i) ?: continue
            val league = item.optJSONObject("league") ?: continue
            val teams = item.optJSONObject("teams") ?: continue

            val home = teams.optJSONObject("home")
                ?.optString("name", "") ?: ""

            val away = teams.optJSONObject("away")
                ?.optString("name", "") ?: ""

            if (!isTargetCompetition(league, home, away)) {
                continue
            }

            val fixture = item.optJSONObject("fixture") ?: continue
            val fixtureId = fixture.optInt("id", 0)

            val matchStatus = fixture.optJSONObject("status")
                ?.optString("short", "") ?: ""

            var prediction: PredictionData? = null
            var odds: OddsData? = null
            var ownPrediction = "KAZANACAĞIZ MODELİ: Analiz sırası gelmedi"

            if ((matchStatus == "NS" || matchStatus == "TBD") &&
                fixtureId > 0 &&
                analyzedCount < 2) {

                analyzedCount++

                val predictionJson = apiRequest(
                    "https://v3.football.api-sports.io/predictions?fixture=$fixtureId"
                )

                prediction = parsePrediction(predictionJson)

                val oddsJson = apiRequest(
                    "https://v3.football.api-sports.io/odds?fixture=$fixtureId"
                )

                odds = parseOdds(oddsJson, home, away)

                val homeId = teams.optJSONObject("home")?.optInt("id", 0) ?: 0
                val awayId = teams.optJSONObject("away")?.optInt("id", 0) ?: 0

                val homeForm = if (homeId > 0) fetchTeamForm(homeId) else null
                val awayForm = if (awayId > 0) fetchTeamForm(awayId) else null

                ownPrediction = calculateOwnPrediction(homeForm, awayForm)
            }

            result.add(
                MatchData(
                    item = item,
                    prediction = prediction,
                    odds = odds,
                    ownPrediction = ownPrediction
                )
            )
        }

        return result
    }

    private fun parsePercent(value: String): Double? {
        return value
            .replace("%", "")
            .replace(",", ".")
            .trim()
            .toDoubleOrNull()
    }

    private fun parsePrediction(json: JSONObject?): PredictionData? {

        val response = json?.optJSONArray("response")
            ?: return null

        if (response.length() == 0) return null

        val first = response.optJSONObject(0) ?: return null

        val predictions = first.optJSONObject("predictions")
            ?: return null

        val percent = predictions.optJSONObject("percent")
            ?: return null

        val comparison = first.optJSONObject("comparison")
        val teams = first.optJSONObject("teams")

        val homeLast5 = teams
            ?.optJSONObject("home")
            ?.optJSONObject("last_5")
            ?.optString("form", "Veri yok")
            ?: "Veri yok"

        val awayLast5 = teams
            ?.optJSONObject("away")
            ?.optJSONObject("last_5")
            ?.optString("form", "Veri yok")
            ?: "Veri yok"

        val comparisonText = listOf(
            comparisonLine(comparison, "form", "Form"),
            comparisonLine(comparison, "att", "Hücum"),
            comparisonLine(comparison, "def", "Savunma"),
            comparisonLine(comparison, "poisson_distribution", "Poisson"),
            comparisonLine(comparison, "h2h", "İkili rekabet"),
            comparisonLine(comparison, "goals", "Goller"),
            comparisonLine(comparison, "total", "Genel karşılaştırma")
        ).joinToString("\n")

        return PredictionData(
            home = parsePercent(percent.optString("home", "")),
            draw = parsePercent(percent.optString("draw", "")),
            away = parsePercent(percent.optString("away", "")),
            advice = predictions.optString("advice", ""),
            comparison = comparisonText,
            homeLast5 = homeLast5,
            awayLast5 = awayLast5
        )
    }

    private fun parseOdds(
        json: JSONObject?,
        home: String,
        away: String
    ): OddsData? {

        val response = json?.optJSONArray("response")
            ?: return null

        for (i in 0 until response.length()) {

            val fixtureData = response.optJSONObject(i) ?: continue
            val bookmakers = fixtureData.optJSONArray("bookmakers")
                ?: continue

            for (b in 0 until bookmakers.length()) {

                val bookmaker = bookmakers.optJSONObject(b) ?: continue
                val bookmakerName = bookmaker.optString("name", "Bilinmeyen")

                val bets = bookmaker.optJSONArray("bets") ?: continue

                for (j in 0 until bets.length()) {

                    val bet = bets.optJSONObject(j) ?: continue
                    val betName = bet.optString("name", "")
                        .lowercase(Locale.ROOT)

                    val isWinner =
                        betName.contains("match winner") ||
                        betName.contains("full time result") ||
                        betName == "1x2"

                    if (!isWinner) continue

                    val values = bet.optJSONArray("values") ?: continue

                    var homeOdd: Double? = null
                    var drawOdd: Double? = null
                    var awayOdd: Double? = null

                    for (k in 0 until values.length()) {

                        val value = values.optJSONObject(k) ?: continue
                        val label = value.optString("value", "")
                        val odd = value.optString("odd", "")
                            .replace(",", ".")
                            .toDoubleOrNull()

                        when {
                            label.equals("Home", true) ||
                            label.equals("1", true) ||
                            label.equals(home, true) -> homeOdd = odd

                            label.equals("Draw", true) ||
                            label.equals("X", true) -> drawOdd = odd

                            label.equals("Away", true) ||
                            label.equals("2", true) ||
                            label.equals(away, true) -> awayOdd = odd
                        }
                    }

                    if (homeOdd != null ||
                        drawOdd != null ||
                        awayOdd != null) {

                        return OddsData(
                            bookmaker = bookmakerName,
                            home = homeOdd,
                            draw = drawOdd,
                            away = awayOdd
                        )
                    }
                }
            }
        }

        return null
    }

    private fun round1(value: Double): String {
        return String.format(Locale.US, "%.1f", value)
    }

    private fun calculateValue(
        prediction: PredictionData?,
        odds: OddsData?
    ): String {

        if (prediction == null || odds == null) {
            return "DEĞER ANALİZİ: Yeterli veri yok"
        }

        val probabilities = listOf(
            prediction.home,
            prediction.draw,
            prediction.away
        )

        val prices = listOf(
            odds.home,
            odds.draw,
            odds.away
        )

        if (probabilities.any { it == null } ||
            prices.any { it == null || it <= 1.0 }) {
            return "DEĞER ANALİZİ: Eksik olasılık veya oran"
        }

        val p = probabilities.map { it!! / 100.0 }
        val o = prices.map { it!! }

        val rawMarket = o.map { 1.0 / it }
        val marketTotal = rawMarket.sum()

        if (marketTotal <= 0.0) {
            return "DEĞER ANALİZİ: Hesaplanamadı"
        }

        val fairMarket = rawMarket.map { it / marketTotal }

        val names = listOf(
            "Ev sahibi",
            "Beraberlik",
            "Deplasman"
        )

        val labels = listOf("1", "X", "2")

        val output = StringBuilder()
        output.append("DEĞER ANALİZİ\n")

        var hasValue = false

        for (i in 0..2) {

            val edge = (p[i] - fairMarket[i]) * 100.0
            val expectedReturn = (p[i] * o[i] - 1.0) * 100.0

            output.append(
                "${labels[i]} - ${names[i]}: " +
                "Piyasa ${round1(fairMarket[i] * 100)}%, " +
                "Tahmin ${round1(p[i] * 100)}%, " +
                "Fark ${if (edge >= 0) "+" else ""}${round1(edge)} puan\n"
            )

            output.append(
                "Beklenen getiri: " +
                "${if (expectedReturn >= 0) "+" else ""}" +
                "${round1(expectedReturn)}%\n"
            )

            if (edge > 0 && expectedReturn > 0) {
                output.append("DEĞER ADAYI: ${labels[i]}\n")
                hasValue = true
            }
        }

        if (!hasValue) {
            output.append("Pozitif değer adayı bulunamadı.")
        }

        return output.toString()
    }

    private fun fetchTeamForm(teamId: Int): TeamForm? {

        val url =
            "https://v3.football.api-sports.io/fixtures" +
            "?team=$teamId&last=5&timezone=Europe/Istanbul"

        val json = apiRequest(url) ?: return null
        val matches = json.optJSONArray("response") ?: return null

        var played = 0
        var scored = 0
        var conceded = 0
        val form = StringBuilder()

        for (i in 0 until matches.length()) {

            val item = matches.optJSONObject(i) ?: continue
            val fixture = item.optJSONObject("fixture") ?: continue

            val status = fixture.optJSONObject("status")
                ?.optString("short", "") ?: ""

            if (status !in listOf("FT", "AET", "PEN")) continue

            val teams = item.optJSONObject("teams") ?: continue
            val goals = item.optJSONObject("goals") ?: continue

            val home = teams.optJSONObject("home") ?: continue
            val away = teams.optJSONObject("away") ?: continue

            val homeId = home.optInt("id", 0)
            val awayId = away.optInt("id", 0)

            val homeGoals = goals.optInt("home", -1)
            val awayGoals = goals.optInt("away", -1)

            if (homeGoals < 0 || awayGoals < 0) continue

            val isHome = homeId == teamId
            val isAway = awayId == teamId

            if (!isHome && !isAway) continue

            val teamGoals = if (isHome) homeGoals else awayGoals
            val opponentGoals = if (isHome) awayGoals else homeGoals

            scored += teamGoals
            conceded += opponentGoals
            played++

            val result = when {
                teamGoals > opponentGoals -> "G"
                teamGoals == opponentGoals -> "B"
                else -> "M"
            }

            form.append(result)
        }

        if (played == 0) return null

        return TeamForm(
            played = played,
            goalsFor = scored.toDouble() / played,
            goalsAgainst = conceded.toDouble() / played,
            form = form.toString()
        )
    }

    private fun factorial(number: Int): Double {
        var result = 1.0

        for (i in 1..number) {
            result *= i
        }

        return result
    }

    private fun poisson(lambda: Double, goals: Int): Double {
        return exp(-lambda) *
            lambda.pow(goals.toDouble()) /
            factorial(goals)
    }

    private fun calculateOwnPrediction(
        home: TeamForm?,
        away: TeamForm?
    ): String {

        if (home == null || away == null) {
            return "KAZANACAĞIZ MODELİ\nSon maç verisi yetersiz."
        }

        if (home.played < 3 || away.played < 3) {
            return "KAZANACAĞIZ MODELİ\nYeterli geçmiş maç bulunamadı."
        }

        val homeExpected = (
            home.goalsFor + away.goalsAgainst
        ) / 2.0

        val awayExpected = (
            away.goalsFor + home.goalsAgainst
        ) / 2.0

        var homeWin = 0.0
        var draw = 0.0
        var awayWin = 0.0

        for (h in 0..8) {
            for (a in 0..8) {

                val probability =
                    poisson(homeExpected, h) *
                    poisson(awayExpected, a)

                when {
                    h > a -> homeWin += probability
                    h == a -> draw += probability
                    else -> awayWin += probability
                }
            }
        }

        val total = homeWin + draw + awayWin

        if (total <= 0.0) {
            return "KAZANACAĞIZ MODELİ\nHesaplama yapılamadı."
        }

        val homePercent = homeWin / total * 100
        val drawPercent = draw / total * 100
        val awayPercent = awayWin / total * 100

        return buildString {

            append("KAZANACAĞIZ - KENDİ TAHMİNİMİZ\n")

            append(
                "Ev sahibi: ${
                    String.format(Locale.US, "%.1f", homePercent)
                }%\n"
            )

            append(
                "Beraberlik: ${
                    String.format(Locale.US, "%.1f", drawPercent)
                }%\n"
            )

            append(
                "Deplasman: ${
                    String.format(Locale.US, "%.1f", awayPercent)
                }%\n\n"
            )

            append("BEKLENEN GOLLER\n")

            append(
                "Ev sahibi: ${
                    String.format(Locale.US, "%.2f", homeExpected)
                }\n"
            )

            append(
                "Deplasman: ${
                    String.format(Locale.US, "%.2f", awayExpected)
                }\n\n"
            )

            append("SON MAÇ FORMU\n")
            append("Ev sahibi: ${home.form} (${home.played} maç)\n")
            append("Deplasman: ${away.form} (${away.played} maç)\n")

            append("\nModel: Son maçların gol ortalamaları + Poisson")
        }
    }

    private fun render(matches: List<MatchData>, date: String) {

        container.removeAllViews()

        for (match in matches) {

            val item = match.item
            val league = item.optJSONObject("league") ?: continue
            val teams = item.optJSONObject("teams") ?: continue
            val fixture = item.optJSONObject("fixture") ?: continue

            val home = teams.optJSONObject("home")
                ?.optString("name", "") ?: ""

            val away = teams.optJSONObject("away")
                ?.optString("name", "") ?: ""

            val dateText = fixture.optString("date", "")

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

            val status = fixture.optJSONObject("status")
                ?.optString("long", "Bilinmiyor")
                ?: "Bilinmiyor"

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

            val predictionText = match.prediction?.let { p ->
                buildString {
                    append("TAHMİN OLASILIKLARI\n")
                    append("Ev sahibi: ${p.home ?: "—"}%\n")
                    append("Beraberlik: ${p.draw ?: "—"}%\n")
                    append("Deplasman: ${p.away ?: "—"}%\n")
                    append("API önerisi: ${p.advice}\n\n")

                    append("SON 5 MAÇ FORMU\n")
                    append("Ev sahibi: ${p.homeLast5}\n")
                    append("Deplasman: ${p.awayLast5}\n\n")

                    append("TAKIM KARŞILAŞTIRMASI\n")
                    append(p.comparison)
                }
            } ?: "Tahmin verisi bulunamadı."

            val oddsText = match.odds?.let {
                "MAÇ ÖNCESİ ORANLAR\n" +
                "${it.bookmaker}\n" +
                "1: ${it.home ?: "—"}   " +
                "X: ${it.draw ?: "—"}   " +
                "2: ${it.away ?: "—"}"
            } ?: "MAÇ ÖNCESİ ORANLAR\nBu maç için oran bulunamadı."

            val ownPredictionText = match.ownPrediction

            val valueText = calculateValue(
                match.prediction,
                match.odds
            )

            val card = TextView(this).apply {
                text =
                    "${league.optString("country", "")} • " +
                    "${league.optString("name", "")}\n\n" +
                    "$time • $status\n\n" +
                    "$home\n" +
                    "$score\n" +
                    "$away\n\n" +
                    "-------------------------\n" +
                    "$predictionText\n\n" +
                    "$ownPredictionText\n\n" +
                    "$oddsText\n\n" +
                    "-------------------------\n" +
                    valueText

                textSize = 15f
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
        }

        statusText.text =
            "$date • ${matches.size} hedef lig maçı bulundu."

        if (matches.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Seçtiğimiz liglerde bugün maç bulunamadı."
                textSize = 16f
                setTextColor(android.graphics.Color.WHITE)
                setPadding(12, 24, 12, 24)
            }

            container.addView(empty)
        }
    }

    private fun openTffStandings() {

        val webView = WebView(this)

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = WebViewClient()

        webView.loadUrl("https://www.tff.org/?pageID=86")

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("TFF - Puan Durumları")
            .setView(webView)
            .setPositiveButton("Kapat", null)
            .create()

        dialog.setOnDismissListener {
            webView.stopLoading()
            webView.destroy()
        }

        dialog.show()

        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.95).toInt(),
            (resources.displayMetrics.heightPixels * 0.85).toInt()
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
