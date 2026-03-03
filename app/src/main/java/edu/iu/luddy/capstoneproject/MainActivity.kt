package edu.iu.luddy.capstoneproject

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.*
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.LinkedList
import kotlin.math.roundToInt

// Default temperature before first API call (in °C)
private const val DEFAULT_TEMP_C = 12
const val RECOMMENDED_WARMTH_MIN = 16
const val RECOMMENDED_WARMTH_MAX = 20

data class ClothingItem(
    val name: String,
    val category: String,
    val warmth: Int,
    var isChecked: Boolean = true
)

class MainActivity : AppCompatActivity() {

    // API key from strings.xml
    private val API_KEY by lazy { getString(R.string.openweather_api_key) }

    // Wardrobe UI
    private lateinit var wardrobeRecyclerView: RecyclerView
    private lateinit var emptyWardrobeText: TextView
    private lateinit var addButton: Button
    private lateinit var doneButton: Button
    private lateinit var warmthInfoText: TextView

    // Search & buttons
    private lateinit var cityEditText: EditText
    private lateinit var unitsSpinner: Spinner
    private lateinit var searchButton: Button
    private lateinit var openFavoritesButton: Button
    private lateinit var advancedButton: Button

    // Wardrobe data
    private val wardrobeList = LinkedList<ClothingItem>()
    private lateinit var wardrobeAdapter: WardrobeAdapter

    // State
    private var isEditing = false
    private var currentTempC: Int = DEFAULT_TEMP_C
    private var lastUnitsIndex: Int = 0

    // User temperature preference adjustment (radio buttons)
    // -2 = runs warm, 0 = normal, +2 = runs cold
    private var userTempAdjustment: Int = 0

    // SharedPreferences
    private val prefs by lazy {
        getSharedPreferences("weather_prefs", MODE_PRIVATE)
    }

    // Favorites result launcher
    private val favoritesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val city = result.data?.getStringExtra("selected_city")
            if (!city.isNullOrBlank()) {
                cityEditText.setText(city)
                fetchWeather(city)
                Snackbar.make(
                    findViewById(android.R.id.content),
                    "Loaded $city from Favorites",
                    Snackbar.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Toolbar / app bar
        val toolbar = findViewById<Toolbar>(R.id.main_toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.title = "Clothing Weather Reccomendations"

        // --- Find views ---
        wardrobeRecyclerView = findViewById(R.id.recycler_wardrobe)
        emptyWardrobeText = findViewById(R.id.text_empty_wardrobe)
        addButton = findViewById(R.id.button_add_item)
        doneButton = findViewById(R.id.button_done_editing)
        warmthInfoText = findViewById(R.id.text_warmth_info)

        cityEditText = findViewById(R.id.edit_city)
        unitsSpinner = findViewById(R.id.spinner_units)
        searchButton = findViewById(R.id.button_search)
        openFavoritesButton = findViewById(R.id.button_open_favorites)
        advancedButton = findViewById(R.id.button_advanced_weather)

        // RadioGroup for temperature preference
        val radioGroup = findViewById<RadioGroup>(R.id.radio_temp_preference)

        // Restore last settings
        val lastCity = prefs.getString("last_city", "") ?: ""
        lastUnitsIndex = prefs.getInt("units_index", 0)

        cityEditText.setText(lastCity)
        setupUnitsSpinner()
        unitsSpinner.setSelection(lastUnitsIndex)

        // Favorites list
        openFavoritesButton.setOnClickListener {
            val intent = Intent(this, FavoritesActivity::class.java)
            favoritesLauncher.launch(intent)
        }

        // Advanced weather details – use city currently shown on the card
        advancedButton.setOnClickListener {
            val locationView = findViewById<TextView>(R.id.text_location)
            val displayedCity = locationView.text.toString().trim()

            if (displayedCity.isEmpty() || displayedCity == "City") {
                Toast.makeText(
                    this,
                    "Get weather for a city first (search or choose a favorite).",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }

            val units = if (unitsSpinner.selectedItemPosition == 0) "metric" else "imperial"
            val intent = Intent(this, AdvancedWeatherActivity::class.java).apply {
                putExtra("city", displayedCity)
                putExtra("units", units)
            }
            startActivity(intent)
        }

        // Search button
        searchButton.setOnClickListener {
            val city = cityEditText.text.toString().trim()
            if (city.isEmpty()) {
                cityEditText.error = "Please enter a city"
                return@setOnClickListener
            }

            lastUnitsIndex = unitsSpinner.selectedItemPosition
            prefs.edit()
                .putString("last_city", city)
                .putInt("units_index", lastUnitsIndex)
                .apply()

            fetchWeather(city)
        }

        // RadioGroup: temperature preference
        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            userTempAdjustment = when (checkedId) {
                R.id.radio_cold -> 2      // wants warmer outfits
                R.id.radio_normal -> 0    // default
                R.id.radio_warm -> -2     // wants lighter outfits
                else -> 0
            }
            updateOutfitRecommendation()
        }

        // Dummy wardrobe data
        wardrobeList.apply {
            add(ClothingItem("Padded Jacket", "Outerwear", 10))
            add(ClothingItem("Coat", "Outerwear", 8))
            add(ClothingItem("Jacket", "Outerwear", 6, isChecked = false))
            add(ClothingItem("Suit Jacket", "Outerwear", 3, isChecked = false))
            add(ClothingItem("Hoodie", "Tops", 5))
            add(ClothingItem("Sweater", "Tops", 6))
            add(ClothingItem("Long Sleeve", "Tops", 3, isChecked = false))
            add(ClothingItem("T-Shirt", "Tops", 1, isChecked = false))
            add(ClothingItem("Jeans", "Bottoms", 3))
            add(ClothingItem("Slacks", "Bottoms", 2, isChecked = false))
            add(ClothingItem("Scarf", "Accessories", 2, isChecked = false))
            add(ClothingItem("Beanie", "Accessories", 1))
        }

        wardrobeAdapter = WardrobeAdapter(
            wardrobeList,
            onItemClick = { item -> handleItemClick(item) },
            onItemLongClick = { item -> handleItemLongClick(item) },
            onDeleteItem = { item -> deleteItem(item) }
        )

        wardrobeRecyclerView.layoutManager = GridLayoutManager(this, 2)
        wardrobeRecyclerView.adapter = wardrobeAdapter

        updateWardrobeUI()
        updateOutfitRecommendation()

        addButton.setOnClickListener { showAddItemDialog() }
        doneButton.setOnClickListener { toggleEditMode(false) }

        // Initial placeholder card
        updateCurrentWeather(DEFAULT_TEMP_C, "Clouds")

        if (lastCity.isNotEmpty()) {
            fetchWeather(lastCity)
        }
    }

    private fun setupUnitsSpinner() {
        ArrayAdapter.createFromResource(
            this,
            R.array.units_array,
            android.R.layout.simple_spinner_item
        ).also { adapter ->
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            unitsSpinner.adapter = adapter
        }
    }

    // -------- Weather fetch --------
    private fun fetchWeather(city: String) {
        val encodedCity = URLEncoder.encode(city, "UTF-8")
        val unitsParam = if (lastUnitsIndex == 0) "metric" else "imperial"
        val urlString =
            "https://api.openweathermap.org/data/2.5/weather?q=$encodedCity&units=$unitsParam&appid=$API_KEY"

        Thread {
            try {
                val url = URL(urlString)
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.doInput = true

                val responseCode = conn.responseCode
                val stream = if (responseCode in 200..299) conn.inputStream else conn.errorStream

                val reader = BufferedReader(InputStreamReader(stream))
                val sb = StringBuilder()
                var line: String? = reader.readLine()
                while (line != null) {
                    sb.append(line)
                    line = reader.readLine()
                }
                reader.close()
                conn.disconnect()

                val json = JSONObject(sb.toString())

                if (responseCode !in 200..299) {
                    val msgFromServer = json.optString("message", "Unknown error")
                    runOnUiThread {
                        Toast.makeText(
                            this,
                            "Error $responseCode: $msgFromServer",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@Thread
                }

                val main = json.getJSONObject("main")
                val temp = main.getDouble("temp")
                val feelsLike = main.optDouble("feels_like", temp)
                val humidity = main.optInt("humidity", -1)

                val weatherArray = json.getJSONArray("weather")
                val weatherObj = weatherArray.getJSONObject(0)
                val status = weatherObj.getString("main")
                val description = weatherObj.optString("description", status)

                val cityName = json.optString("name", city)

                val unitsParamForCalc = if (lastUnitsIndex == 0) "metric" else "imperial"

                val tempC = if (unitsParamForCalc == "metric") {
                    temp.roundToInt()
                } else {
                    ((temp - 32.0) * 5.0 / 9.0).roundToInt()
                }

                val feelsLikeC = if (unitsParamForCalc == "metric") {
                    feelsLike.roundToInt()
                } else {
                    ((feelsLike - 32.0) * 5.0 / 9.0).roundToInt()
                }

                runOnUiThread {
                    currentTempC = tempC
                    updateCurrentWeather(
                        currentTempC,
                        status,
                        feelsLikeC,
                        if (humidity >= 0) humidity else null,
                        description,
                        cityName
                    )
                    updateOutfitRecommendation()
                }

            } catch (e: Exception) {
                e.printStackTrace()
                runOnUiThread {
                    Toast.makeText(
                        this,
                        "Failed to load weather. Check your connection or try again.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // -------- Wardrobe + outfit logic --------
    private fun updateWardrobeUI() {
        if (wardrobeList.isEmpty()) {
            emptyWardrobeText.visibility = View.VISIBLE
            wardrobeRecyclerView.visibility = View.GONE
        } else {
            emptyWardrobeText.visibility = View.GONE
            wardrobeRecyclerView.visibility = View.VISIBLE
        }
    }

    private fun toggleEditMode(isEditing: Boolean) {
        this.isEditing = isEditing
        if (isEditing) {
            addButton.visibility = View.GONE
            doneButton.visibility = View.VISIBLE
        } else {
            addButton.visibility = View.VISIBLE
            doneButton.visibility = View.GONE
        }
        wardrobeAdapter.isEditing = isEditing
        wardrobeAdapter.notifyDataSetChanged()
    }

    private fun showAddItemDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_item, null)
        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        val itemNameEt = dialogView.findViewById<EditText>(R.id.edit_item_name)
        val categorySpinner = dialogView.findViewById<Spinner>(R.id.spinner_category)
        val warmthBar = dialogView.findViewById<SeekBar>(R.id.seekbar_warmth)
        val warmthValueTv = dialogView.findViewById<TextView>(R.id.text_warmth_value)
        val addButtonDialog = dialogView.findViewById<Button>(R.id.button_add_item_dialog)

        ArrayAdapter.createFromResource(
            this,
            R.array.category_array,
            android.R.layout.simple_spinner_item
        ).also { adapter ->
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            categorySpinner.adapter = adapter
        }

        warmthBar.max = 9
        warmthBar.progress = 4
        warmthValueTv.text = "Warmth: 5"

        warmthBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                warmthValueTv.text = "Warmth: ${progress + 1}"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        addButtonDialog.setOnClickListener {
            val name = itemNameEt.text.toString().trim()
            val category = categorySpinner.selectedItem.toString()
            val warmth = warmthBar.progress + 1

            if (name.isNotEmpty()) {
                val newItem = ClothingItem(name, category, warmth, isChecked = true)
                wardrobeList.add(newItem)
                wardrobeAdapter.notifyItemInserted(wardrobeList.size - 1)
                updateWardrobeUI()
                updateOutfitRecommendation()
                dialog.dismiss()
            } else {
                itemNameEt.error = "Please enter an item name"
            }
        }

        dialogView.findViewById<ImageView>(R.id.image_close_dialog).setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun handleItemClick(item: ClothingItem) {
        if (!isEditing) {
            item.isChecked = !item.isChecked
            val position = wardrobeList.indexOf(item)
            if (position != -1) {
                wardrobeAdapter.notifyItemChanged(position)
            }
            updateOutfitRecommendation()
        }
    }

    private fun handleItemLongClick(item: ClothingItem): Boolean {
        if (!isEditing) {
            toggleEditMode(true)
        }
        return true
    }

    private fun deleteItem(item: ClothingItem) {
        val position = wardrobeList.indexOf(item)
        if (position != -1) {
            wardrobeList.removeAt(position)
            wardrobeAdapter.notifyItemRemoved(position)
            updateWardrobeUI()
            updateOutfitRecommendation()
        }
    }

    private fun updateOutfitRecommendation() {
        val requiredWarmth = getRequiredWarmth(currentTempC)
        val recommendations = mutableMapOf<String, ClothingItem?>(
            "Outerwear" to null, "Tops" to null, "Bottoms" to null, "Accessories" to null
        )
        var currentWarmth = 0

        val sortedItems = wardrobeList
            .filter { it.isChecked }
            .groupBy { it.category }
            .mapValues { (_, items) ->
                if (requiredWarmth <= 3) items.sortedBy { it.warmth }
                else items.sortedByDescending { it.warmth }
            }

        sortedItems["Tops"]?.firstOrNull()?.let {
            recommendations["Tops"] = it
            currentWarmth += it.warmth
        }
        sortedItems["Bottoms"]?.firstOrNull()?.let {
            recommendations["Bottoms"] = it
            currentWarmth += it.warmth
        }

        if (currentWarmth < requiredWarmth) {
            sortedItems["Outerwear"]?.firstOrNull { currentWarmth + it.warmth <= RECOMMENDED_WARMTH_MAX }?.let {
                recommendations["Outerwear"] = it
                currentWarmth += it.warmth
            }
        }

        if (currentWarmth < requiredWarmth) {
            sortedItems["Accessories"]?.firstOrNull { currentWarmth + it.warmth <= RECOMMENDED_WARMTH_MAX }?.let {
                recommendations["Accessories"] = it
                currentWarmth += it.warmth
            }
        }

        warmthInfoText.text = "Total Warmth: $currentWarmth / Recommended: $requiredWarmth"

        updateOutfitCard(findViewById(R.id.include_tops), "Tops", recommendations["Tops"])
        updateOutfitCard(findViewById(R.id.include_bottoms), "Bottoms", recommendations["Bottoms"])
        updateOutfitCard(findViewById(R.id.include_outerwear), "Outerwear", recommendations["Outerwear"])
        updateOutfitCard(findViewById(R.id.include_accessories), "Accessories", recommendations["Accessories"])
    }

    private fun getRequiredWarmth(tempC: Int): Int {
        val base = when (tempC) {
            in Int.MIN_VALUE..-1 -> 25
            in 0..4 -> 20
            in 5..8 -> 16
            in 9..11 -> 13
            in 12..16 -> 10
            in 17..19 -> 7
            in 20..22 -> 5
            in 23..27 -> 3
            else -> 2
        }
        // Apply user preference and clamp to a reasonable range
        return (base + userTempAdjustment).coerceIn(0, 30)
    }

    private fun updateOutfitCard(view: View, category: String, item: ClothingItem?) {
        view.findViewById<TextView>(R.id.text_category).text = category

        val emojiTextView = view.findViewById<TextView>(R.id.image_category_icon)
        emojiTextView.text = when (category) {
            "Outerwear" -> "🧥"
            "Tops" -> "👕"
            "Bottoms" -> "👖"
            "Accessories" -> "🧣"
            else -> "❓"
        }

        if (item != null) {
            view.findViewById<TextView>(R.id.text_item_name_recommendation).text = item.name
            view.findViewById<TextView>(R.id.text_item_warmth_recommendation).text = "+${item.warmth}"
        } else {
            view.findViewById<TextView>(R.id.text_item_name_recommendation).text = "No item"
            view.findViewById<TextView>(R.id.text_item_warmth_recommendation).text = "+0"
        }
    }

    inner class WardrobeAdapter(
        private val items: LinkedList<ClothingItem>,
        private val onItemClick: (ClothingItem) -> Unit,
        private val onItemLongClick: (ClothingItem) -> Boolean,
        private val onDeleteItem: (ClothingItem) -> Unit
    ) : RecyclerView.Adapter<WardrobeAdapter.WardrobeViewHolder>() {

        var isEditing: Boolean = false

        inner class WardrobeViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val card: CardView = view.findViewById(R.id.card_wardrobe_item)
            val name: TextView = view.findViewById(R.id.text_item_name)
            val warmth: TextView = view.findViewById(R.id.text_item_warmth)
            val checkmark: ImageView = view.findViewById(R.id.image_checkmark)
            val deleteButton: ImageView = view.findViewById(R.id.image_delete_button)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): WardrobeViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_wardrobe_item, parent, false)
            return WardrobeViewHolder(view)
        }

        override fun onBindViewHolder(holder: WardrobeViewHolder, position: Int) {
            val item = items[position]
            holder.name.text = item.name
            holder.warmth.text = "Warmth ${item.warmth}"

            if (item.isChecked) {
                holder.card.setCardBackgroundColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.light_blue_50
                    )
                )
                holder.checkmark.visibility = if (isEditing) View.GONE else View.VISIBLE
            } else {
                holder.card.setCardBackgroundColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        android.R.color.white
                    )
                )
                holder.checkmark.visibility = View.GONE
            }

            if (isEditing) {
                holder.deleteButton.visibility = View.VISIBLE
                holder.checkmark.visibility = View.GONE
            } else {
                holder.deleteButton.visibility = View.GONE
                if (item.isChecked) holder.checkmark.visibility = View.VISIBLE
            }

            holder.card.setOnClickListener { onItemClick(item) }
            holder.card.setOnLongClickListener { onItemLongClick(item) }
            holder.deleteButton.setOnClickListener { onDeleteItem(item) }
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

    private fun updateCurrentWeather(
        currentTempC: Int,
        weatherStatus: String,
        feelsLikeC: Int? = null,
        humidity: Int? = null,
        description: String? = null,
        cityName: String? = null
    ) {
        val displayTemp = if (lastUnitsIndex == 0) {
            currentTempC
        } else {
            (currentTempC * 9.0 / 5.0 + 32.0).roundToInt()
        }
        val unitSymbol = if (lastUnitsIndex == 0) "°C" else "°F"
        findViewById<TextView>(R.id.text_current_temperature).text =
            "$displayTemp$unitSymbol"

        val statusText = when (currentTempC) {
            in Int.MIN_VALUE..5 -> "Cold"
            in 6..15 -> "Cool"
            in 16..25 -> "Warm"
            else -> "Hot"
        }
        findViewById<TextView>(R.id.text_current_status).text = statusText

        findViewById<TextView>(R.id.image_current_weather).text =
            getWeatherEmoji(weatherStatus)

        val feelsTextView = findViewById<TextView>(R.id.text_feels_like)
        if (feelsLikeC != null) {
            val feelsDisplay = if (lastUnitsIndex == 0) {
                feelsLikeC
            } else {
                (feelsLikeC * 9.0 / 5.0 + 32.0).roundToInt()
            }
            feelsTextView.text = "Feels like $feelsDisplay$unitSymbol"
        } else {
            feelsTextView.text = "Feels like --"
        }

        val humidityTextView = findViewById<TextView>(R.id.text_humidity)
        if (humidity != null) {
            humidityTextView.text = "Humidity ${humidity}%"
        } else {
            humidityTextView.text = "Humidity --%"
        }

        val descView = findViewById<TextView>(R.id.text_weather_description)
        if (!description.isNullOrBlank()) {
            val prettyDesc = description.replaceFirstChar { it.uppercase() }
            descView.text = prettyDesc
        } else {
            descView.text = weatherStatus
        }

        val locationView = findViewById<TextView>(R.id.text_location)
        locationView.text = if (!cityName.isNullOrBlank()) cityName else "City"
    }

    override fun onPause() {
        super.onPause()
        prefs.edit()
            .putString("last_city", cityEditText.text.toString())
            .putInt("units_index", unitsSpinner.selectedItemPosition)
            .apply()
    }

    override fun onResume() {
        super.onResume()
        val lastCity = prefs.getString("last_city", "") ?: ""
        lastUnitsIndex = prefs.getInt("units_index", 0)
        cityEditText.setText(lastCity)
        unitsSpinner.setSelection(lastUnitsIndex)
    }

    // -------- Options menu: About This App --------
    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_about -> {
                startActivity(Intent(this, AboutActivity::class.java))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
