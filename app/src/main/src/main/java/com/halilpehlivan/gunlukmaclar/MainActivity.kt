package com.halilpehlivan.gunlukmaclar

import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

        refreshButton.setOnClickListener {
            loadMatches()
        }

        loadMatches()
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
                        "https://www.sofascore.com/api/v1/sport/football/scheduled-events/$date"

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

                statusText.text =
                    "Güncellendi • $date"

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

        val events =
            JSONObject(json).optJSONArray("events")
                ?: return

        var count = 0

        for (i in 0 until events.length()) {

            val e = events.getJSONObject(i)

            val tournament =
                e.optJSONObject("tournament")
                    ?.optString("name", "")
                    ?: ""

            val tournamentLower =
                tournament.lowercase(Locale("tr", "TR"))

            if (allowed.none {
                    tournamentLower.contains(it)
                }) {
                continue
            }

            val home =
                e.optJSONObject("homeTeam")
                    ?.optString("name", "Ev sahibi")
                    ?: "Ev sahibi"

            val away =
                e.optJSONObject("awayTeam")
                    ?.optString("name", "Deplasman")
                    ?: "Deplasman"

            val timestamp =
                e.optLong("startTimestamp", 0)

            val time =
                if (timestamp > 0) {
                    SimpleDateFormat(
                        "HH:mm",
                        Locale.getDefault()
                    ).format(
                        Date(timestamp * 1000)
                    )
                } else {
                    "--:--"
                }

            val status =
                e.optJSONObject("status")
                    ?.optString("type", "")
                    ?: ""

            val matchStatus = when (status) {

                "finished" ->
                    "Bitti"

                "inprogress" ->
                    "CANLI"

                "canceled",
                "postponed" ->
                    "İptal/Ertelendi"

                else ->
                    "Başlamadı"
            }

            val homeScore =
                e.optJSONObject("homeScore")
                    ?.optInt("current")

            val awayScore =
                e.optJSONObject("awayScore")
                    ?.optInt("current")

            val score =
                if (homeScore != null &&
                    awayScore != null
                ) {
                    "$homeScore - $awayScore"
                } else {
                    ""
                }

            val card =
                TextView(this).apply {

                    text =
                        "$time • $matchStatus\n" +
                        "$home - $away\n" +
                        "$tournament" +
                        if (score.isNotEmpty()) {
                            "\nSkor: $score"
                        } else {
                            ""
                        }

                    textSize = 16f

                    setPadding(
                        18,
                        18,
                        18,
                        18
                    )

                    setBackgroundResource(
                        android.R.drawable
                            .dialog_holo_light_frame
                    )
                }

            val params =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )

            params.setMargins(
                0,
                0,
                0,
                12
            )

            container.addView(
                card,
                params
            )

            count++
        }

        if (count == 0) {

            val empty =
                TextView(this).apply {

                    text =
                        "Bugün seçilen liglerde maç bulunamadı."

                    textSize = 16f

                    setPadding(
                        8,
                        24,
                        8,
                        24
                    )
                }

            container.addView(empty)
        }
    }

    override fun onDestroy() {

        scope.cancel()

        super.onDestroy()
    }
}
