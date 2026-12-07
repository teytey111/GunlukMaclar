package com.halilpehlivan.gunlukmaclar

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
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

    // Yeni API anahtarını yalnızca bu satıra kendi telefonunda ekle.
    private val API_KEY = "5423305dcd20d82aa2f81fe4a65636c7"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private lateinit var container: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var refreshButton: Button
    private lateinit var standingsButton: Button
    private lateinit var searchInput: EditText
    private lateinit var searchButton: Button

    private var allMatches = listOf<JSONObject>()
    private var currentDate = ""

    private val analysisCache = mutableMapOf<Int, String>()
    private val quickPredictionCache = mutableMapOf<Int, String>()
    private val quickPredictionLoading = mutableSetOf<Int>()
    private val playerCache = mutableMapOf<String, String>()
    private val formCache = mutableMapOf<Int, TeamForm?>()

    private val leagues = listOf(
        39 to "İngiltere Premier Lig",
        2 to "UEFA Şampiyonlar Ligi",
        3 to "UEFA Avrupa Ligi",
        848 to "UEFA Konferans Ligi",
        203 to "Türkiye Süper Lig",
        204 to "Türkiye 1. Lig",
        205 to "Türkiye 2. Lig",
        206 to "Türkiye 3. Lig"
    )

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
        searchInput = findViewById(R.id.searchInput)
        searchButton = findViewById(R.id.searchButton)

        searchButton.setOnClickListener {
            filterMatches(searchInput.text.toString().trim())
        }

        searchInput.setOnEditorActionListener { _, _, _ ->
            filterMatches(searchInput.text.toString().trim())
            true
        }

        refreshButton.setOnClickListener { loadMatches() }
        standingsButton.setOnClickListener { openStandings() }

        loadMatches()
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
                if (errors != null && errors.length() > 0) return null
                json
            }
        } catch (_: Exception) {
            null
        }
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
            "women", "woman", "ladies", "u17", "u18", "u19",
            "u20", "u21", "youth", "junior"
        )
        if (excluded.any { name.contains(it) || teams.contains(it) }) return false

        if (name.contains("champions league") ||
            name.contains("europa league") ||
            name.contains("conference league")) return true

        if (country == "england" && name == "premier league") return true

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
        if (API_KEY.isBlank() || API_KEY == "BURAYA_YENI_API_KEY") {
            statusText.text = "API anahtarını MainActivity.kt içindeki satıra ekle."
            return
        }

        currentDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Europe/Istanbul")
        }.format(Date())

        statusText.text = "Maçlar getiriliyor..."
        progress.visibility = View.VISIBLE
        refreshButton.isEnabled = false
        standingsButton.isEnabled = false
        searchButton.isEnabled = false

        scope.launch {
            try {
                val matches = withContext(Dispatchers.IO) {
                    val url = "https://v3.football.api-sports.io/fixtures" +
                        "?date=$currentDate&timezone=Europe/Istanbul"
                    val json = apiRequest(url)
                        ?: error("Maç verisi alınamadı. API anahtarını ve kotanı kontrol et.")

                    val response = json.optJSONArray("response")
                        ?: return@withContext emptyList<JSONObject>()
                    val result = mutableListOf<JSONObject>()

                    for (i in 0 until response.length()) {
                        val item = response.optJSONObject(i) ?: continue
                        val league = item.optJSONObject("league") ?: continue
                        val teams = item.optJSONObject("teams") ?: continue
                        val home = teams.optJSONObject("home")?.optString("name", "") ?: ""
                        val away = teams.optJSONObject("away")?.optString("name", "") ?: ""
                        if (isTargetCompetition(league, home, away)) result.add(item)
                    }
                    result
                }

                allMatches = matches
                analysisCache.clear()
                quickPredictionCache.clear()
                quickPredictionLoading.clear()
                filterMatches(searchInput.text.toString().trim())

                // Ana ekranda otomatik tahmin için ilk 10 maçla sınırlı tutulur.
                loadQuickPredictions(matches.take(10))
            } catch (e: Exception) {
                statusText.text = "Hata: ${e.message ?: "Bilinmeyen hata"}"
            } finally {
                progress.visibility = View.GONE
                refreshButton.isEnabled = true
                standingsButton.isEnabled = true
                searchButton.isEnabled = true
            }
        }
    }

    private fun filterMatches(query: String) {
        val filtered = if (query.isBlank()) {
            allMatches
        } else {
            allMatches.filter { item ->
                val teams = item.optJSONObject("teams")
                val home = teams?.optJSONObject("home")?.optString("name", "") ?: ""
                val away = teams?.optJSONObject("away")?.optString("name", "") ?: ""
                val league = item.optJSONObject("league")
                val leagueName = league?.optString("name", "") ?: ""
                val country = league?.optString("country", "") ?: ""
                "$home $away $leagueName $country".contains(query, ignoreCase = true)
            }
        }

        renderMatches(filtered)
        statusText.text =
            "$currentDate • ${filtered.size} maç gösteriliyor / ${allMatches.size} maç bulundu."
    }

    private fun renderMatches(matches: List<JSONObject>) {
        container.removeAllViews()

        if (matches.isEmpty()) {
            val emptyText = TextView(this).apply {
                text = "Aramanıza uygun maç bulunamadı."
                textSize = 16f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(16, 30, 16, 30)
            }
            container.addView(emptyText)
            return
        }

        for (item in matches) {
            val league = item.optJSONObject("league") ?: continue
            val teams = item.optJSONObject("teams") ?: continue
            val fixture = item.optJSONObject("fixture") ?: continue
            val fixtureId = fixture.optInt("id", 0)

            val home = teams.optJSONObject("home")?.optString("name", "") ?: ""
            val away = teams.optJSONObject("away")?.optString("name", "") ?: ""
            val dateText = fixture.optString("date", "")

            val time = try {
                val input = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
                val output = SimpleDateFormat("HH:mm", Locale.getDefault())
                output.timeZone = TimeZone.getTimeZone("Europe/Istanbul")
                output.format(input.parse(dateText) ?: Date())
            } catch (_: Exception) {
                "--:--"
            }

            val status = fixture.optJSONObject("status")?.optString("long", "Bilinmiyor")
                ?: "Bilinmiyor"
            val goals = item.optJSONObject("goals")
            val homeScore = goals?.opt("home")
            val awayScore = goals?.opt("away")
            val score = if (homeScore != null && homeScore != JSONObject.NULL &&
                awayScore != null && awayScore != JSONObject.NULL
            ) "$homeScore - $awayScore" else "vs"

            val predictionText = quickPredictionCache[fixtureId] ?: "Tahmin hazırlanıyor..."

            val card = TextView(this).apply {
                text = "${league.optString("country", "")} • ${league.optString("name", "")}\n\n" +
                    "$home\n$score\n$away\n\n" +
                    "$time • $status\n\n" +
                    "TAHMİN\n$predictionText\n\n" +
                    "Detaylı analiz için dokun  ›"
                textSize = 16f
                setTextColor(Color.WHITE)
                setPadding(22, 22, 22, 22)
                setBackgroundColor(Color.rgb(30, 42, 62))
                setOnClickListener { showMatchAnalysis(item) }
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(8, 0, 8, 12)
            container.addView(card, params)
        }
    }

    private fun loadQuickPredictions(matches: List<JSONObject>) {
        for (item in matches) {
            val fixtureId = item.optJSONObject("fixture")?.optInt("id", 0) ?: 0
            if (fixtureId <= 0 || quickPredictionCache.containsKey(fixtureId)) continue
            if (!quickPredictionLoading.add(fixtureId)) continue

            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        createQuickPrediction(fixtureId)
                    }
                    quickPredictionCache[fixtureId] = result
                    if (!isFinishing && !isDestroyed) {
                        filterMatches(searchInput.text.toString().trim())
                    }
                } finally {
                    quickPredictionLoading.remove(fixtureId)
                }
            }
        }
    }

    private fun createQuickPrediction(fixtureId: Int): String {
        val json = apiRequest(
            "https://v3.football.api-sports.io/predictions?fixture=$fixtureId"
        ) ?: return "Tahmin verisi bulunamadı."

        val response = json.optJSONArray("response") ?: return "Tahmin verisi bulunamadı."
        if (response.length() == 0) return "Bu maç için tahmin bulunamadı."

        val first = response.optJSONObject(0) ?: return "Tahmin verisi bulunamadı."
        val predictions = first.optJSONObject("predictions")
            ?: return "Tahmin verisi bulunamadı."
        val percent = predictions.optJSONObject("percent")
            ?: return "Olasılık verisi bulunamadı."

        val home = parsePercent(percent.optString("home", ""))
        val draw = parsePercent(percent.optString("draw", ""))
        val away = parsePercent(percent.optString("away", ""))

        val winner = listOf(
            "Ev sahibi" to home,
            "Beraberlik" to draw,
            "Deplasman" to away
        ).filter { it.second != null }.maxByOrNull { it.second!! }
            ?: return "Olasılık hesaplanamadı."

        val expected = predictions.optJSONObject("goals")
        val homeGoals = expected?.optString("home", "")?.replace(",", ".")?.toDoubleOrNull()
        val awayGoals = expected?.optString("away", "")?.replace(",", ".")?.toDoubleOrNull()

        val scoreText = if (homeGoals != null && awayGoals != null) {
            val best = mostLikelyScore(homeGoals, awayGoals)
            "\nEn olası skor: ${best.first}-${best.second} (%${format(best.third)})"
        } else {
            "\nSkor tahmini bulunamadı."
        }

        return "${winner.first} %${format(winner.second!!)}$scoreText"
    }

    private fun mostLikelyScore(homeExpected: Double, awayExpected: Double): Triple<Int, Int, Double> {
        var bestHome = 0
        var bestAway = 0
        var bestProbability = 0.0

        for (h in 0..8) {
            for (a in 0..8) {
                val probability = poisson(homeExpected, h) * poisson(awayExpected, a)
                if (probability > bestProbability) {
                    bestProbability = probability
                    bestHome = h
                    bestAway = a
                }
            }
        }
        return Triple(bestHome, bestAway, bestProbability * 100.0)
    }

    private fun showMatchAnalysis(item: JSONObject) {
        val fixture = item.optJSONObject("fixture") ?: return
        val fixtureId = fixture.optInt("id", 0)
        if (fixtureId <= 0) return

        val teams = item.optJSONObject("teams") ?: return
        val home = teams.optJSONObject("home")?.optString("name", "") ?: ""
        val away = teams.optJSONObject("away")?.optString("name", "") ?: ""

        val dialogText = TextView(this).apply {
            text = "Analiz hazırlanıyor..."
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            setBackgroundColor(Color.BLACK)
            setTextIsSelectable(true)
        }

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(dialogText)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("$home - $away")
            .setView(scrollView)
            .setPositiveButton("KAPAT", null)
            .create()

        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.black)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)
            ?.setTextColor(Color.WHITE)

        analysisCache[fixtureId]?.let {
            dialogText.text = it
            return
        }

        scope.launch {
            try {
                val analysis = withContext(Dispatchers.IO) { analyzeMatch(item) }
                analysisCache[fixtureId] = analysis
                if (!isFinishing && !isDestroyed && dialog.isShowing) {
                    dialogText.text = analysis
                }
            } catch (e: Exception) {
                if (!isFinishing && !isDestroyed && dialog.isShowing) {
                    dialogText.text = "Analiz alınamadı:\n${e.message}"
                }
            }
        }
    }

    private fun analyzeMatch(item: JSONObject): String {
        val fixture = item.optJSONObject("fixture") ?: return "Maç bilgisi yok."
        val teams = item.optJSONObject("teams") ?: return "Takım bilgisi yok."
        val fixtureId = fixture.optInt("id", 0)
        val home = teams.optJSONObject("home") ?: return "Ev sahibi bulunamadı."
        val away = teams.optJSONObject("away") ?: return "Deplasman bulunamadı."

        val homeName = home.optString("name", "")
        val awayName = away.optString("name", "")
        val homeId = home.optInt("id", 0)
        val awayId = away.optInt("id", 0)

        val predictionJson = apiRequest(
            "https://v3.football.api-sports.io/predictions?fixture=$fixtureId"
        )
        val oddsJson = apiRequest(
            "https://v3.football.api-sports.io/odds?fixture=$fixtureId"
        )

        val homeForm = fetchTeamForm(homeId)
        val awayForm = fetchTeamForm(awayId)
        val prediction = parsePrediction(predictionJson)
        val odds = parseOdds(oddsJson, homeName, awayName)
        val ownPrediction = calculateOwnPrediction(homeForm, awayForm)
        val value = calculateValue(prediction, odds)

        val league = item.optJSONObject("league")
        val leagueId = league?.optInt("id", 0) ?: 0
        val season = league?.optInt("season", currentSeason()) ?: currentSeason()

        val homePlayers = fetchPlayerStats(homeId, leagueId, season)
        val awayPlayers = fetchPlayerStats(awayId, leagueId, season)

        return buildString {
            append("${league?.optString("name", "")}\n\n")
            append("KISA TAHMİN\n")
            append(quickPredictionCache[fixtureId] ?: "Tahmin verisi bulunamadı.")
            append("\n\nAPI TAHMİN OLASILIKLARI\n")

            if (prediction != null) {
                append("Ev sahibi: ${prediction.home ?: "—"}%\n")
                append("Beraberlik: ${prediction.draw ?: "—"}%\n")
                append("Deplasman: ${prediction.away ?: "—"}%\n")
                append("API önerisi: ${prediction.advice}\n\n")
                append("API SON 5 MAÇ FORMU\n")
                append("Ev sahibi: ${prediction.homeLast5}\n")
                append("Deplasman: ${prediction.awayLast5}\n\n")
                append("TAKIM KARŞILAŞTIRMASI\n${prediction.comparison}\n\n")
            } else {
                append("API tahmin verisi bulunamadı.\n\n")
            }

            append("$ownPrediction\n\nMAÇ ÖNCESİ ORANLAR\n")
            if (odds != null) {
                append("${odds.bookmaker}\n")
                append("1: ${odds.home ?: "—"}   X: ${odds.draw ?: "—"}   2: ${odds.away ?: "—"}\n\n")
            } else {
                append("Bu maç için oran bulunamadı.\n\n")
            }

            append(value)
            append("\n\nOYUNCU İSTATİSTİKLERİ\n")
            append("\nEV SAHİBİ OYUNCULAR\n$homePlayers")
            append("\n\nDEPLASMAN OYUNCULARI\n$awayPlayers")
            append(
                "\n\nOYUNCU VERİSİ HAKKINDA\n" +
                    "Gol, asist, şut ve kart rakamları oyuncuların sezon istatistikleridir; " +
                    "tek başına bu maçta gerçekleşme olasılığı anlamına gelmez.\n"
            )
            append(
                "\nKAFA GOLÜ\n" +
                    "API bu maç için güvenilir kafa golü olasılığı sağlamıyor. " +
                    "Bu nedenle kafa golü tahmini üretilmedi.\n"
            )
        }
    }

    private fun fetchPlayerStats(teamId: Int, leagueId: Int, season: Int): String {
        if (teamId <= 0 || leagueId <= 0 || season <= 0) {
            return "Takım veya sezon bilgisi bulunamadı."
        }

        val key = "$teamId-$leagueId-$season"
        playerCache[key]?.let { return it }

        val url = "https://v3.football.api-sports.io/players" +
            "?team=$teamId&league=$leagueId&season=$season"
        val json = apiRequest(url) ?: return "Oyuncu istatistikleri alınamadı."
        val response = json.optJSONArray("response") ?: return "Oyuncu verisi bulunamadı."
        if (response.length() == 0) return "Bu takım için oyuncu istatistiği bulunamadı."

        val players = mutableListOf<Pair<Int, String>>()
        for (i in 0 until response.length()) {
            val item = response.optJSONObject(i) ?: continue
            val player = item.optJSONObject("player") ?: continue
            val stats = item.optJSONArray("statistics")?.optJSONObject(0) ?: continue
            val games = stats.optJSONObject("games")
            val goals = stats.optJSONObject("goals")
            val shots = stats.optJSONObject("shots")
            val cards = stats.optJSONObject("cards")

            val appearances = games?.optInt("appearences", 0) ?: 0
            if (appearances <= 0) continue

            val goalCount = goals?.optInt("total", 0) ?: 0
            val assists = goals?.optInt("assists", 0) ?: 0
            val totalShots = shots?.optInt("total", 0) ?: 0
            val shotsOn = shots?.optInt("on", 0) ?: 0
            val yellow = cards?.optInt("yellow", 0) ?: 0
            val red = cards?.optInt("red", 0) ?: 0

            val text = "${player.optString("name", "Bilinmeyen")}\n" +
                "Gol: $goalCount | Asist: $assists\n" +
                "Şut: $totalShots | İsabetli şut: $shotsOn\n" +
                "Sarı kart: $yellow | Kırmızı kart: $red\n" +
                "Oynama: $appearances maç"
            players.add(goalCount to text)
        }

        if (players.isEmpty()) return "Yeterli oyuncu istatistiği bulunamadı."
        val result = players.sortedByDescending { it.first }
            .take(10).joinToString("\n\n") { it.second }
        playerCache[key] = result
        return result
    }

    private fun parsePercent(value: String): Double? =
        value.replace("%", "").replace(",", ".").trim().toDoubleOrNull()

    private fun comparisonLine(comparison: JSONObject?, key: String, title: String): String {
        val item = comparison?.optJSONObject(key) ?: return "$title: Veri yok"
        return "$title: Ev sahibi ${item.optString("home", "—")} • " +
            "Deplasman ${item.optString("away", "—")}"
    }

    private fun parsePrediction(json: JSONObject?): PredictionData? {
        val response = json?.optJSONArray("response") ?: return null
        if (response.length() == 0) return null
        val first = response.optJSONObject(0) ?: return null
        val predictions = first.optJSONObject("predictions") ?: return null
        val percent = predictions.optJSONObject("percent") ?: return null
        val comparison = first.optJSONObject("comparison")
        val teams = first.optJSONObject("teams")

        val homeLast5 = teams?.optJSONObject("home")
            ?.optJSONObject("last_5")?.optString("form", "Veri yok") ?: "Veri yok"
        val awayLast5 = teams?.optJSONObject("away")
            ?.optJSONObject("last_5")?.optString("form", "Veri yok") ?: "Veri yok"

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

    private fun parseOdds(json: JSONObject?, home: String, away: String): OddsData? {
        val response = json?.optJSONArray("response") ?: return null
        for (i in 0 until response.length()) {
            val fixtureData = response.optJSONObject(i) ?: continue
            val bookmakers = fixtureData.optJSONArray("bookmakers") ?: continue
            for (b in 0 until bookmakers.length()) {
                val bookmaker = bookmakers.optJSONObject(b) ?: continue
                val bets = bookmaker.optJSONArray("bets") ?: continue
                for (j in 0 until bets.length()) {
                    val bet = bets.optJSONObject(j) ?: continue
                    val name = bet.optString("name", "").lowercase(Locale.ROOT)
                    if (!(name.contains("match winner") ||
                        name.contains("full time result") || name == "1x2")) continue

                    val values = bet.optJSONArray("values") ?: continue
                    var homeOdd: Double? = null
                    var drawOdd: Double? = null
                    var awayOdd: Double? = null

                    for (k in 0 until values.length()) {
                        val value = values.optJSONObject(k) ?: continue
                        val label = value.optString("value", "")
                        val odd = value.optString("odd", "").replace(",", ".").toDoubleOrNull()
                        when {
                            label.equals("Home", true) || label == "1" ||
                                label.equals(home, true) -> homeOdd = odd
                            label.equals("Draw", true) || label.equals("X", true) -> drawOdd = odd
                            label.equals("Away", true) || label == "2" ||
                                label.equals(away, true) -> awayOdd = odd
                        }
                    }

                    if (homeOdd != null || drawOdd != null || awayOdd != null) {
                        return OddsData(
                            bookmaker = bookmaker.optString("name", "Bilinmeyen"),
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

    private fun fetchTeamForm(teamId: Int): TeamForm? {
        if (teamId <= 0) return null
        if (formCache.containsKey(teamId)) return formCache[teamId]

        val url = "https://v3.football.api-sports.io/fixtures" +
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
            val status = fixture.optJSONObject("status")?.optString("short", "") ?: ""
            if (status !in listOf("FT", "AET", "PEN")) continue

            val matchTeams = item.optJSONObject("teams") ?: continue
            val goals = item.optJSONObject("goals") ?: continue
            val home = matchTeams.optJSONObject("home") ?: continue
            val away = matchTeams.optJSONObject("away") ?: continue

            val homeGoals = goals.optInt("home", -1)
            val awayGoals = goals.optInt("away", -1)
            if (homeGoals < 0 || awayGoals < 0) continue

            val isHome = home.optInt("id", 0) == teamId
            val isAway = away.optInt("id", 0) == teamId
            if (!isHome && !isAway) continue

            val teamGoals = if (isHome) homeGoals else awayGoals
            val opponentGoals = if (isHome) awayGoals else homeGoals
            scored += teamGoals
            conceded += opponentGoals
            played++

            form.append(
                when {
                    teamGoals > opponentGoals -> "G"
                    teamGoals == opponentGoals -> "B"
                    else -> "M"
                }
            )
        }

        if (played == 0) {
            formCache[teamId] = null
            return null
        }

        val result = TeamForm(
            played = played,
            goalsFor = scored.toDouble() / played,
            goalsAgainst = conceded.toDouble() / played,
            form = form.toString()
        )
        formCache[teamId] = result
        return result
    }

    private fun factorial(number: Int): Double {
        var result = 1.0
        for (i in 1..number) result *= i
        return result
    }

    private fun poisson(lambda: Double, goals: Int): Double {
        val safeLambda = lambda.coerceAtLeast(0.01)
        return exp(-safeLambda) * safeLambda.pow(goals.toDouble()) / factorial(goals)
    }

    private fun calculateOwnPrediction(home: TeamForm?, away: TeamForm?): String {
        if (home == null || away == null || home.played < 3 || away.played < 3) {
            return "KENDİ MODELİMİZ\nSon maç verisi yetersiz."
        }

        val homeExpected = ((home.goalsFor + away.goalsAgainst) / 2.0).coerceAtLeast(0.1)
        val awayExpected = ((away.goalsFor + home.goalsAgainst) / 2.0).coerceAtLeast(0.1)

        var homeWin = 0.0
        var draw = 0.0
        var awayWin = 0.0

        for (h in 0..8) {
            for (a in 0..8) {
                val probability = poisson(homeExpected, h) * poisson(awayExpected, a)
                when {
                    h > a -> homeWin += probability
                    h == a -> draw += probability
                    else -> awayWin += probability
                }
            }
        }

        val total = homeWin + draw + awayWin
        if (total <= 0.0) return "KENDİ MODELİMİZ\nHesaplanamadı."

        val score = mostLikelyScore(homeExpected, awayExpected)
        return buildString {
            append("KENDİ MODELİMİZ - POISSON\n")
            append("Ev sahibi: ${format(homeWin / total * 100)}%\n")
            append("Beraberlik: ${format(draw / total * 100)}%\n")
            append("Deplasman: ${format(awayWin / total * 100)}%\n")
            append("Beklenen goller: ${format(homeExpected)} - ${format(awayExpected)}\n")
            append("En olası skor: ${score.first}-${score.second} (%${format(score.third)})\n\n")
            append("SON MAÇ FORMU\n")
            append("Ev sahibi: ${home.form} (${home.played} maç)\n")
            append("Deplasman: ${away.form} (${away.played} maç)\n\n")
            append("Model: Son maçların gol ortalamaları + Poisson")
        }
    }

    private fun format(value: Double): String =
        String.format(Locale.US, "%.1f", value)

    private fun calculateValue(prediction: PredictionData?, odds: OddsData?): String {
        if (prediction == null || odds == null) {
            return "DEĞER ANALİZİ\nYeterli tahmin veya oran verisi yok."
        }

        val probabilities = listOf(prediction.home, prediction.draw, prediction.away)
        val prices = listOf(odds.home, odds.draw, odds.away)

        if (probabilities.any { it == null } || prices.any { it == null || it <= 1.0 }) {
            return "DEĞER ANALİZİ\nEksik olasılık veya oran."
        }

        val p = probabilities.map { it!! / 100.0 }
        val o = prices.map { it!! }
        val rawMarket = o.map { 1.0 / it }
        val marketTotal = rawMarket.sum()
        if (marketTotal <= 0.0) return "Değer analizi yapılamadı."

        val fairMarket = rawMarket.map { it / marketTotal }
        val names = listOf("Ev sahibi", "Beraberlik", "Deplasman")
        val labels = listOf("1", "X", "2")

        return buildString {
            append("DEĞER ANALİZİ\n")
            var hasValue = false
            for (i in 0..2) {
                val edge = (p[i] - fairMarket[i]) * 100.0
                val expectedReturn = (p[i] * o[i] - 1.0) * 100.0
                append(
                    "${labels[i]} - ${names[i]}\n" +
                        "Piyasa: ${format(fairMarket[i] * 100)}%\n" +
                        "Tahmin: ${format(p[i] * 100)}%\n" +
                        "Fark: ${format(edge)} puan\n" +
                        "Model beklenen getirisi: ${format(expectedReturn)}%\n"
                )
                if (edge > 0 && expectedReturn > 0) {
                    append("DEĞER ADAYI: ${labels[i]}\n")
                    hasValue = true
                }
                append("\n")
            }
            if (!hasValue) append("Pozitif değer adayı bulunamadı.")
        }
    }

    private fun currentSeason(): Int {
        val calendar = java.util.Calendar.getInstance(
            TimeZone.getTimeZone("Europe/Istanbul"),
            Locale.US
        )
        val month = calendar.get(java.util.Calendar.MONTH) + 1
        val year = calendar.get(java.util.Calendar.YEAR)
        // Avrupa liglerinin çoğu sezonu yaz aylarında başlar.
        return if (month < 7) year - 1 else year
    }

    private fun openStandings() {
        val names = leagues.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Lig seç")
            .setItems(names) { _, which ->
                loadStandings(leagues[which].first, leagues[which].second)
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun loadStandings(leagueId: Int, leagueName: String) {
        if (API_KEY.isBlank() || API_KEY == "BURAYA_YENI_API_KEY") {
            statusText.text = "Önce API anahtarını ekle."
            return
        }

        progress.visibility = View.VISIBLE
        standingsButton.isEnabled = false
        statusText.text = "$leagueName puan durumu getiriliyor..."

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val season = currentSeason()
                    val url = "https://v3.football.api-sports.io/standings" +
                        "?league=$leagueId&season=$season"
                    val json = apiRequest(url)
                        ?: error("Puan durumu alınamadı. API yanıtını kontrol et.")

                    val response = json.optJSONArray("response")
                        ?: return@withContext "Puan durumu bulunamadı."
                    if (response.length() == 0) {
                        return@withContext "Bu lig için puan durumu bulunamadı."
                    }

                    val league = response.optJSONObject(0)?.optJSONObject("league")
                        ?: return@withContext "Lig bilgisi bulunamadı."
                    val standings = league.optJSONArray("standings")
                        ?: return@withContext "Puan tablosu bulunamadı."
                    if (standings.length() == 0) {
                        return@withContext "Henüz puan tablosu oluşmamış."
                    }

                    val table = standings.optJSONArray(0)
                        ?: return@withContext "Puan tablosu boş."

                    buildString {
                        append("$leagueName\n\n")
                        append("Sıra  Takım                       O   G   B   M   AV   P\n")
                        append("------------------------------------------------------\n")
                        for (i in 0 until table.length()) {
                            val row = table.optJSONObject(i) ?: continue
                            val team = row.optJSONObject("team")
                            val all = row.optJSONObject("all")
                            val goals = row.optJSONObject("goals")
                            val rank = row.optInt("rank", i + 1)
                            val name = team?.optString("name", "—") ?: "—"
                            val played = all?.optInt("played", 0) ?: 0
                            val win = all?.optInt("win", 0) ?: 0
                            val draw = all?.optInt("draw", 0) ?: 0
                            val lose = all?.optInt("lose", 0) ?: 0
                            val goalFor = goals?.optInt("for", 0) ?: 0
                            val goalAgainst = goals?.optInt("against", 0) ?: 0
                            val points = row.optInt("points", 0)
                            val difference = goalFor - goalAgainst

                            append(
                                String.format(
                                    Locale.getDefault(),
                                    "%2d. %-25s %2d %2d %2d %2d %+3d %3d\n",
                                    rank, name.take(25), played, win, draw, lose,
                                    difference, points
                                )
                            )
                        }
                    }
                }
                showStandingsDialog(leagueName, result)
            } catch (e: Exception) {
                statusText.text = "Puan durumu hatası: ${e.message}"
                showStandingsDialog(leagueName, "Puan durumu alınamadı.\n${e.message}")
            } finally {
                progress.visibility = View.GONE
                standingsButton.isEnabled = true
            }
        }
    }

    private fun showStandingsDialog(title: String, content: String) {
        val text = TextView(this).apply {
            this.text = content
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(18, 18, 18, 18)
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(text)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton("KAPAT", null)
            .create()

        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.black)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(Color.WHITE)
        dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)
            ?.setTextColor(Color.WHITE)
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
