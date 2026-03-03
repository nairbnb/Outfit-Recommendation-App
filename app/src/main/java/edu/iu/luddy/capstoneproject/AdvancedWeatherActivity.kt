package edu.iu.luddy.capstoneproject

import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import kotlin.math.roundToInt

class AdvancedWeatherActivity : AppCompatActivity() {

    private val API_KEY by lazy { getString(R.string.openweather_api_key) }

    private lateinit var cityTitle: TextView
    private lateinit var tempText: TextView
    private lateinit var descText: TextView
    private lateinit var feelsLikeText: TextView
    private lateinit var humidityText: TextView
    private lateinit var hourlyRecycler: RecyclerView
    private lateinit var weeklyRecycler: RecyclerView
    private lateinit var backButton: Button

    private var cityName: String = ""
    private var units: String = "metric"   // "metric" or "imperial"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_advanced_weather)

        cityTitle = findViewById(R.id.text_city_title)
        tempText = findViewById(R.id.text_current_temp_adv)
        descText = findViewById(R.id.text_description_adv)
        feelsLikeText = findViewById(R.id.text_feels_like_adv)
        humidityText = findViewById(R.id.text_humidity_adv)
        hourlyRecycler = findViewById(R.id.recycler_hourly_adv)
        weeklyRecycler = findViewById(R.id.recycler_weekly_adv)
        backButton = findViewById(R.id.button_back_adv)

        backButton.setOnClickListener { finish() }

        cityName = intent.getStringExtra("city") ?: ""
        units = intent.getStringExtra("units") ?: "metric"

        if (cityName.isBlank()) {
            Toast.makeText(this, "No city provided", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        cityTitle.text = cityName

        loadCurrentWeather()
        loadForecast()
    }

    // ---------- Current weather ----------
    private fun loadCurrentWeather() {
        Thread {
            try {
                val encoded = URLEncoder.encode(cityName, "UTF-8")
                val urlStr =
                    "https://api.openweathermap.org/data/2.5/weather?q=$encoded&units=$units&appid=$API_KEY"
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"

                val response = conn.inputStream.bufferedReader()
                    .use(BufferedReader::readText)
                conn.disconnect()

                val json = JSONObject(response)
                val main = json.getJSONObject("main")
                val temp = main.getDouble("temp").roundToInt()
                val feels = main.optDouble("feels_like", temp.toDouble()).roundToInt()
                val humidity = main.optInt("humidity", -1)

                val weatherArr = json.getJSONArray("weather")
                val w = weatherArr.getJSONObject(0)
                val description = w.optString("description", w.getString("main"))

                runOnUiThread {
                    val unitSymbol = if (units == "metric") "°C" else "°F"
                    tempText.text = "$temp$unitSymbol"
                    descText.text = description.replaceFirstChar { it.uppercase() }
                    feelsLikeText.text = "Feels like $feels$unitSymbol"
                    humidityText.text =
                        if (humidity >= 0) "Humidity $humidity%" else "Humidity --%"
                }

            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Failed to load current weather.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // ---------- Forecast (3-hour steps, next 24 hours) ----------
    private fun loadForecast() {
        Thread {
            try {
                val encoded = URLEncoder.encode(cityName, "UTF-8")
                val urlStr =
                    "https://api.openweathermap.org/data/2.5/forecast?q=$encoded&units=$units&appid=$API_KEY"
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.requestMethod = "GET"

                val response = conn.inputStream.bufferedReader()
                    .use(BufferedReader::readText)
                conn.disconnect()

                val json = JSONObject(response)
                val list = json.getJSONArray("list")

                // ---- Hourly: only entries within the next 24 hours, using real forecast times ----
                val hourlyItems = mutableListOf<HourlyItem>()

                // Base = current hour, rounded down
                val nowCal = Calendar.getInstance()
                nowCal.set(Calendar.MINUTE, 0)
                nowCal.set(Calendar.SECOND, 0)
                nowCal.set(Calendar.MILLISECOND, 0)
                val nowMillis = nowCal.timeInMillis
                val endMillis = nowMillis + 24L * 60L * 60L * 1000L // 24h ahead

                for (i in 0 until list.length()) {
                    val obj = list.getJSONObject(i)
                    val dtSeconds = obj.getLong("dt")
                    val dtMillis = dtSeconds * 1000L

                    // Only keep forecasts between now and +24h
                    if (dtMillis < nowMillis) continue
                    if (dtMillis > endMillis) break

                    val temp = obj.getJSONObject("main")
                        .getDouble("temp").roundToInt()
                    val status = obj.getJSONArray("weather")
                        .getJSONObject(0)
                        .getString("main")

                    val label = formatHourLabel(dtMillis)   // real forecast time → "3 PM", "6 PM", etc.

                    hourlyItems.add(HourlyItem(label, temp, status))
                }

                // Fallback: if nothing matched (edge case), just take the first few entries
                if (hourlyItems.isEmpty()) {
                    val maxFallback = minOf(8, list.length())  // ~24h of 3-hour steps
                    for (i in 0 until maxFallback) {
                        val obj = list.getJSONObject(i)
                        val dtSeconds = obj.getLong("dt")
                        val dtMillis = dtSeconds * 1000L
                        val temp = obj.getJSONObject("main")
                            .getDouble("temp").roundToInt()
                        val status = obj.getJSONArray("weather")
                            .getJSONObject(0)
                            .getString("main")
                        val label = formatHourLabel(dtMillis)
                        hourlyItems.add(HourlyItem(label, temp, status))
                    }
                }

                // ---- Daily: simple high/low per day (same as before) ----
                val dailyMap = linkedMapOf<String, Pair<Int, Int>>()  // day -> (min,max)
                for (i in 0 until list.length()) {
                    val obj = list.getJSONObject(i)
                    val dtTxt = obj.getString("dt_txt")
                    val day = dtTxt.substring(5, 10) // "MM-DD"
                    val temp = obj.getJSONObject("main")
                        .getDouble("temp").roundToInt()

                    val existing = dailyMap[day]
                    if (existing == null) {
                        dailyMap[day] = temp to temp
                    } else {
                        dailyMap[day] = minOf(existing.first, temp) to maxOf(existing.second, temp)
                    }
                }
                val dailyItems = dailyMap.entries.map { (day, minMax) ->
                    DailyItem(day, minMax.second, minMax.first)  // high, low
                }

                runOnUiThread {
                    val unitSymbol = if (units == "metric") "°C" else "°F"

                    hourlyRecycler.layoutManager =
                        LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
                    hourlyRecycler.adapter = HourlyAdapter(hourlyItems, unitSymbol)

                    weeklyRecycler.layoutManager =
                        LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
                    weeklyRecycler.adapter = DailyAdapter(dailyItems, unitSymbol)
                }

            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Failed to load forecast.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // ---------- Hour label from millis (2 PM, 3 PM, ...) ----------
    private fun formatHourLabel(millis: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = millis
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val amPm = if (hour24 >= 12) "PM" else "AM"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        return "$hour12 $amPm"
    }

    // ---------- Data classes ----------
    data class HourlyItem(
        val timeLabel: String,
        val temp: Int,
        val status: String
    )

    data class DailyItem(
        val dayLabel: String,
        val high: Int,
        val low: Int
    )

    // ---------- Adapters ----------
    inner class HourlyAdapter(
        private val items: List<HourlyItem>,
        private val unitSymbol: String
    ) : RecyclerView.Adapter<HourlyAdapter.HourlyViewHolder>() {

        inner class HourlyViewHolder(view: android.view.View) : RecyclerView.ViewHolder(view) {
            val time: TextView = view.findViewById(R.id.text_time)
            val icon: TextView = view.findViewById(R.id.image_weather_icon)
            val temp: TextView = view.findViewById(R.id.text_temperature)
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): HourlyViewHolder {
            val view = layoutInflater.inflate(R.layout.item_hourly_forecast, parent, false)
            return HourlyViewHolder(view)
        }

        override fun onBindViewHolder(holder: HourlyViewHolder, position: Int) {
            val item = items[position]
            holder.time.text = item.timeLabel      // e.g., "3 PM", "6 PM", ...
            holder.temp.text = "${item.temp}$unitSymbol"
            holder.icon.text = getWeatherEmoji(item.status)
        }

        override fun getItemCount(): Int = items.size
    }

    inner class DailyAdapter(
        private val items: List<DailyItem>,
        private val unitSymbol: String
    ) : RecyclerView.Adapter<DailyAdapter.DailyViewHolder>() {

        inner class DailyViewHolder(view: android.view.View) : RecyclerView.ViewHolder(view) {
            val day: TextView = view.findViewById(R.id.text_day)
            val high: TextView = view.findViewById(R.id.text_high_temp)
            val low: TextView = view.findViewById(R.id.text_low_temp)
        }

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): DailyViewHolder {
            val view = layoutInflater.inflate(R.layout.item_weekly_forecast, parent, false)
            return DailyViewHolder(view)
        }

        override fun onBindViewHolder(holder: DailyViewHolder, position: Int) {
            val item = items[position]
            holder.day.text = item.dayLabel
            holder.high.text = "${item.high}$unitSymbol"
            holder.low.text = "${item.low}$unitSymbol"
        }

        override fun getItemCount(): Int = items.size
    }

    private fun getWeatherEmoji(weatherStatus: String): String {
        return when {
            weatherStatus.contains("Clear", ignoreCase = true) -> "☀️"
            weatherStatus.contains("Clouds", ignoreCase = true) -> "☁️"
            weatherStatus.contains("Rain", ignoreCase = true) -> "🌧️"
            weatherStatus.contains("Snow", ignoreCase = true) -> "❄️"
            weatherStatus.contains("Mist", ignoreCase = true) -> "⛅"
            else -> "❓"
        }
    }
}
