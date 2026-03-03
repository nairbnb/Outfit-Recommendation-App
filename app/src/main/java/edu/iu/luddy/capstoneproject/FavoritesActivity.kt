package edu.iu.luddy.capstoneproject

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.snackbar.Snackbar

class FavoritesActivity : AppCompatActivity() {

    private lateinit var favoritesRecyclerView: RecyclerView
    private lateinit var emptyText: TextView
    private lateinit var backButton: Button
    private lateinit var addButton: Button

    private val favoritesList = mutableListOf<String>()

    private val prefs by lazy {
        getSharedPreferences("weather_prefs", MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_favorites)

        favoritesRecyclerView = findViewById(R.id.recycler_favorites_full)
        emptyText = findViewById(R.id.text_empty_favorites_full)
        backButton = findViewById(R.id.button_back)
        addButton = findViewById(R.id.button_add_favorite_full)

        val csv = prefs.getString("favorites_csv", "") ?: ""
        if (csv.isNotBlank()) {
            favoritesList.addAll(csv.split("|").filter { it.isNotBlank() })
        }

        val adapter = FavoritesFullAdapter(
            favoritesList,
            onItemClick = { city ->
                val data = Intent()
                data.putExtra("selected_city", city)
                setResult(Activity.RESULT_OK, data)
                finish()
            },
            onItemLongClick = { city, position ->
                favoritesList.removeAt(position)
                favoritesRecyclerView.adapter?.notifyItemRemoved(position)
                saveFavorites()
                updateEmpty()
                Snackbar.make(
                    findViewById(android.R.id.content),
                    "Removed $city from favorites",
                    Snackbar.LENGTH_SHORT
                ).show()
                true
            }
        )

        favoritesRecyclerView.layoutManager = LinearLayoutManager(this)
        favoritesRecyclerView.adapter = adapter

        updateEmpty()

        backButton.setOnClickListener { finish() }

        addButton.setOnClickListener {
            showAddFavoriteDialog(adapter)
        }
    }

    private fun updateEmpty() {
        if (favoritesList.isEmpty()) {
            emptyText.visibility = View.VISIBLE
            favoritesRecyclerView.visibility = View.GONE
        } else {
            emptyText.visibility = View.GONE
            favoritesRecyclerView.visibility = View.VISIBLE
        }
    }

    private fun saveFavorites() {
        val csv = favoritesList.joinToString("|")
        prefs.edit().putString("favorites_csv", csv).apply()
    }

    private fun showAddFavoriteDialog(adapter: FavoritesFullAdapter) {
        val input = EditText(this)
        input.hint = "City name"

        AlertDialog.Builder(this)
            .setTitle("Add Favorite City")
            .setMessage("Enter a city to save to favorites.")
            .setView(input)
            .setPositiveButton("Add") { dialog, _ ->
                val city = input.text.toString().trim()
                if (city.isNotEmpty()) {
                    if (!favoritesList.contains(city)) {
                        favoritesList.add(city)
                        adapter.notifyItemInserted(favoritesList.size - 1)
                        saveFavorites()
                        updateEmpty()
                        Snackbar.make(
                            findViewById(android.R.id.content),
                            "Added $city to favorites",
                            Snackbar.LENGTH_SHORT
                        ).show()
                    } else {
                        Snackbar.make(
                            findViewById(android.R.id.content),
                            "$city is already in favorites",
                            Snackbar.LENGTH_SHORT
                        ).show()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
    }

    inner class FavoritesFullAdapter(
        private val items: List<String>,
        private val onItemClick: (String) -> Unit,
        private val onItemLongClick: (String, Int) -> Boolean
    ) : RecyclerView.Adapter<FavoritesFullAdapter.FavViewHolder>() {

        inner class FavViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(android.R.id.text1)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FavViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(android.R.layout.simple_list_item_1, parent, false)
            return FavViewHolder(view)
        }

        override fun onBindViewHolder(holder: FavViewHolder, position: Int) {
            val city = items[position]
            holder.name.text = city

            holder.itemView.setOnClickListener {
                onItemClick(city)
            }

            holder.itemView.setOnLongClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onItemLongClick(city, pos)
                }
                true
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
